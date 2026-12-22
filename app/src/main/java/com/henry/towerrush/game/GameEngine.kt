package com.henry.towerrush.game

import android.graphics.Color
import com.henry.towerrush.data.GamePreferences
import com.henry.towerrush.entities.Block
import com.henry.towerrush.entities.IsoProjection
import com.henry.towerrush.entities.Tower
import com.henry.towerrush.entities.Wizard
import com.henry.towerrush.powerups.CurseRules
import com.henry.towerrush.powerups.PowerUpManager
import com.henry.towerrush.powerups.PowerUpType
import com.henry.towerrush.store.StoreManager
import com.henry.towerrush.ui.GameState
import kotlin.math.abs
import kotlin.math.min

class GameEngine(
    val prefs: GamePreferences,
    val storeManager: StoreManager
) {
    val tower = Tower()
    val wizard = Wizard()
    val powerUpManager = PowerUpManager()

    /** Mago equipado (validado pelo CosmeticsManager; ver GameView). */
    var equippedWizard: () -> String = { prefs.wizardColor }

    var state: GameState = GameState.START
    var score: Int = 0
    var screenWidth: Float = 0f
    var screenHeight: Float = 0f
    var wizardSummonCount: Int = 0
    var activeDebuffMessage: String? = null
    var hasRevivedThisGame: Boolean = false
    /** Encaixes perfeitos da partida (Passe de Batalha). */
    var perfects: Int = 0
        private set
    /** Identifica a partida (muda a cada novo jogo): o Passe conta cada partida uma vez só. */
    var gameId: Int = 0
        private set
    var startedAtMs: Long = 0L
        private set
    /** Blocos empilhados nesta partida (o placar pode ter bônus de poderes). */
    val blocksPlaced: Int get() = stackCount

    // Medidas escalam com a tela (1080 px de largura = referência, limitada pela altura para
    // telas largas não gerarem blocos gigantes) e com o zoom da câmera.
    var unit = 1f; private set
    var speedUnit = 1f; private set
    var blockHeight = 64f; private set
    var defaultWidth = 300f; private set
    var movingBlock: Block? = null
    private var moveSpeed = 8f
    private var movingRight = true
    private var stackCount = 0

    /** Maldição "Bloco Encolhido" pendente: vale para o PRÓXIMO bloco gerado. */
    private var pendingShrinkCurse = false

    // Informações do último encaixe, usadas só pelos efeitos visuais.
    var placementCount: Int = 0
        private set
    var lastPlacedBlock: Block? = null
        private set
    var lastWasPerfect: Boolean = false
        private set
    var lastCutX: Float = 0f
        private set
    var lastCutWidth: Float = 0f
        private set

    /** O mago equipado constrói com água? Os blocos nascem como molde (só muda o desenho). */
    var waterBuild: () -> Boolean = { false }

    fun setup(w: Float, h: Float) {
        screenWidth = w
        screenHeight = h
        if (w > 0f) {
            unit = min(w / 1080f, h / 1900f) * ZOOM
            blockHeight = 88f * unit
            defaultWidth = 300f * unit
            speedUnit = (w / 1080f) * SPEED_SCALE
            IsoProjection.configure(w, blockHeight, defaultWidth)
        }
    }

    fun startNewGame() {
        score = 0
        perfects = 0
        gameId++
        startedAtMs = android.os.SystemClock.uptimeMillis()
        stackCount = 0
        moveSpeed = INITIAL_MOVE_SPEED * speedUnit
        placementCount = 0
        lastPlacedBlock = null
        wizardSummonCount = 0
        activeDebuffMessage = null
        hasRevivedThisGame = false
        pendingShrinkCurse = false
        wizard.skinColor = equippedWizard()
        powerUpManager.reset()
        wizard.onNewGame() // o mago continua presente: só cancela eventos pendentes
        tower.clear()

        val theme = storeManager.getCurrentTheme()
        val isAquatic = theme.id == "aquatic" || waterBuild()   // o Maré constrói com blocos de água viva

        // Bloco base inicial
        val baseBlock = Block(
            x = (screenWidth - defaultWidth) / 2f - blockHeight * 0.46f,
            y = screenHeight * 0.755f,
            width = defaultWidth,
            height = blockHeight,
            color = theme.colors[0],
            isAquatic = isAquatic
        )
        tower.addBlock(baseBlock)
        spawnNextBlock()
        state = GameState.PLAYING
    }

    private fun spawnNextBlock() {
        val top = tower.getTopBlock() ?: return
        var nextWidth = top.width

        if (powerUpManager.isMagicBlockActive) {
            nextWidth = (nextWidth * 1.3f).coerceAtMost(screenWidth)
            powerUpManager.isMagicBlockActive = false
        }
        if (pendingShrinkCurse) {
            nextWidth = CurseRules.shrunkWidth(nextWidth, MIN_CURSE_WIDTH * unit)
            pendingShrinkCurse = false
        }

        val theme = storeManager.getCurrentTheme()
        val isAquatic = theme.id == "aquatic" || waterBuild()   // o Maré constrói com blocos de água viva
        val color = theme.colors[stackCount % theme.colors.size]

        movingBlock = Block(
            x = 0f,
            y = top.y - blockHeight,
            width = nextWidth,
            height = blockHeight,
            color = color,
            isAquatic = isAquatic
        ).also { if (waterBuild()) it.beginWaterMold() }
    }

    fun update() {
        if (state != GameState.PLAYING) return

        powerUpManager.update()

        val block = movingBlock ?: return
        val currentSpeed = if (powerUpManager.isFrozen) moveSpeed * 0.4f else moveSpeed

        if (movingRight) {
            block.x += currentSpeed
            if (block.x + block.width >= screenWidth - block.height * 0.5f) movingRight = false
        } else {
            block.x -= currentSpeed
            if (block.x <= block.height * 0.46f) movingRight = true
        }
    }

    fun onScreenTapped(touchX: Float, touchY: Float) {
        when (state) {
            GameState.START -> startNewGame()
            GameState.PLAYING -> handleBlockPlacement()
            GameState.WIZARD_SELECTION -> { /* Tratado pelo GameView via coordenadas dos cards */ }
            GameState.GAME_OVER, GameState.NEW_RECORD -> state = GameState.START
            else -> {}
        }
    }

    private fun handleBlockPlacement() {
        val current = movingBlock ?: return
        val top = tower.getTopBlock() ?: return

        val tolerance = 8f * unit // Margem para encaixe perfeito
        lastWasPerfect = false
        lastCutWidth = 0f
        var placed = false

        val coinMultiplier = if (powerUpManager.hasDoubleCoins) 2 else 1
        val scoreIncrement = if (powerUpManager.scoreMultiplierTicks > 0) 2 else 1

        if (powerUpManager.isAutoPerfectActive) {
            powerUpManager.isAutoPerfectActive = false
            current.x = top.x
            tower.addBlock(current)
            prefs.coins += 2 * coinMultiplier
            lastWasPerfect = true
            perfects++
            placed = true
        } else {
            val r = PlacementRules.resolve(current.x, current.width, top.x, top.width, tolerance)
            if (r.kind != PlacementRules.Kind.MISS) {
                current.x = r.x
                current.width = r.width
                tower.addBlock(current)
                if (r.kind == PlacementRules.Kind.PERFECT) {
                    prefs.coins += 2 * coinMultiplier
                    lastWasPerfect = true
                    perfects++
                } else {
                    prefs.coins += 1 * coinMultiplier
                    lastCutX = r.cutX
                    lastCutWidth = r.cutWidth
                }
                placed = true
            }
        }
        if (!placed) {
            // Erro fatal
            if (powerUpManager.hasSecondChance) {
                powerUpManager.hasSecondChance = false
                current.x = top.x
                tower.addBlock(current)
            } else if (powerUpManager.extraShields > 0) {
                powerUpManager.extraShields--
                current.x = top.x
                tower.addBlock(current)
            } else {
                gameOver()
                return
            }
        }

        lastPlacedBlock = current
        placementCount++

        score += scoreIncrement
        stackCount++
        moveSpeed += 0.25f * speedUnit

        // Verificação de aparição do Mago a cada 10 blocos
        if (stackCount % 10 == 0) {
            // O bloco que acabou de encaixar já faz parte da torre: soltamos a referência para
            // que nenhuma maldição/efeito altere a geometria de um bloco empilhado.
            movingBlock = null
            wizardSummonCount++
            wizard.summon()
            if (wizardSummonCount % 2 == 0) {
                applyRandomDebuff()
            } else {
                activeDebuffMessage = null
            }
            state = GameState.WIZARD_SELECTION
            return
        }

        spawnNextBlock()
    }



    private fun applyRandomDebuff() {
        val debuffs = listOf(
            "⚠️ Maldição do Mago: Velocidade Turbinada!",
            "⚠️ Maldição do Mago: Bloco Encolhido!",
            "⚠️ Maldição do Mago: Direção Invertida!"
        )
        val choice = (0..2).random()
        activeDebuffMessage = debuffs[choice]
        when (choice) {
            0 -> moveSpeed *= 1.35f
            // aplicada em spawnNextBlock(), sobre o próximo bloco — nunca sobre o já empilhado
            1 -> pendingShrinkCurse = true
            2 -> movingRight = !movingRight
        }
    }

    /** [targetX]/[targetY]: ponto da tela (topo da torre) onde a energia do mago chega. */
    fun selectPowerUp(type: PowerUpType, targetX: Float, targetY: Float) {
        if (state != GameState.WIZARD_SELECTION) return
        wizard.castSpell(type, targetX, targetY) {
            powerUpManager.applyPowerUp(type) { bonus ->
                score += bonus
            }
            activeDebuffMessage = null
            spawnNextBlock()
            state = GameState.PLAYING
        }
    }

    fun reviveGame() {
        if (hasRevivedThisGame) return
        hasRevivedThisGame = true
        spawnNextBlock()
        state = GameState.PLAYING
    }

    private fun gameOver() {
        val currentScore = score
        val oldHigh = prefs.highScore
        if (currentScore > oldHigh) {
            prefs.highScore = currentScore
            state = GameState.NEW_RECORD
        } else {
            state = GameState.GAME_OVER
        }
    }

    private companion object {
        const val INITIAL_MOVE_SPEED = 9.2f
        const val ZOOM = 1.9f
        // blocos maiores => trajeto menor; a velocidade é reduzida para manter o mesmo ritmo
        const val SPEED_SCALE = 0.55f
        // piso do encolhimento da maldição (unidades de referência, como antes: 80)
        const val MIN_CURSE_WIDTH = 80f
    }
}
