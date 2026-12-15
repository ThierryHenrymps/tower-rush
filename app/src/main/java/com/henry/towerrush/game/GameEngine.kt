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

    var state: GameState = GameState.START
    var score: Int = 0
    var screenWidth: Float = 0f
    var screenHeight: Float = 0f
    var wizardSummonCount: Int = 0
    var activeDebuffMessage: String? = null
    var hasRevivedThisGame: Boolean = false

    // Medidas escalam com a tela (1080 px de largura = referência, limitada pela altura para
    // telas largas não gerarem blocos gigantes) e com o zoom da câmera.
    private var unit = 1f
    private var speedUnit = 1f
    private var blockHeight = 64f
    private var defaultWidth = 300f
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
        stackCount = 0
        moveSpeed = INITIAL_MOVE_SPEED * speedUnit
        placementCount = 0
        lastPlacedBlock = null
        wizardSummonCount = 0
        activeDebuffMessage = null
        hasRevivedThisGame = false
        pendingShrinkCurse = false
        wizard.skinColor = prefs.wizardColor
        powerUpManager.reset()
        wizard.onNewGame() // o mago continua presente: só cancela eventos pendentes
        tower.clear()

        val theme = storeManager.getCurrentTheme()
        val isAquatic = theme.id == "aquatic"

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
        val isAquatic = theme.id == "aquatic"
        val color = theme.colors[stackCount % theme.colors.size]

        movingBlock = Block(
            x = 0f,
            y = top.y - blockHeight,
            width = nextWidth,
            height = blockHeight,
            color = color,
            isAquatic = isAquatic
        )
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

        val diff = current.x - top.x
        val tolerance = 8f * unit // Margem para encaixe perfeito
        val oldX = current.x
        val oldWidth = current.width
        lastWasPerfect = false
        lastCutWidth = 0f

        val coinMultiplier = if (powerUpManager.hasDoubleCoins) 2 else 1
        val scoreIncrement = if (powerUpManager.scoreMultiplierTicks > 0) 2 else 1

        if (powerUpManager.isAutoPerfectActive) {
            powerUpManager.isAutoPerfectActive = false
            current.x = top.x
            tower.addBlock(current)
            prefs.coins += 2 * coinMultiplier
            lastWasPerfect = true
        } else if (abs(diff) <= tolerance) {
            // Encaixe Perfeito
            current.x = top.x
            tower.addBlock(current)
            prefs.coins += 2 * coinMultiplier
            lastWasPerfect = true
        } else if (diff > 0 && diff < top.width) {
            // Corta lado direito
            val newWidth = top.width - diff
            current.width = newWidth
            tower.addBlock(current)
            prefs.coins += 1 * coinMultiplier
            lastCutX = current.x + newWidth
            lastCutWidth = (oldWidth - newWidth).coerceAtLeast(0f)
        } else if (diff < 0 && abs(diff) < current.width) {
            // Corta lado esquerdo
            val newWidth = current.width - abs(diff)
            lastCutX = oldX
            lastCutWidth = abs(diff)
            current.x = top.x
            current.width = newWidth
            tower.addBlock(current)
            prefs.coins += 1 * coinMultiplier
        } else {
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


    // TEMP-DEBUG-BEGIN
    fun debugSummon() {
        if (state != GameState.PLAYING) return
        movingBlock = null; wizardSummonCount++; wizard.summon(); activeDebuffMessage = null
        state = GameState.WIZARD_SELECTION
    }
    fun debugCurse(refWidth: Float) {
        if (state != GameState.PLAYING) return
        val top = tower.getTopBlock() ?: return
        top.width = refWidth * unit
        android.util.Log.d("TRDBG", "CURSE before: top=${top.width / unit} moving=${movingBlock?.width?.div(unit)}")
        movingBlock = null; wizardSummonCount = 1; wizard.summon()
        activeDebuffMessage = "⚠️ Maldição do Mago: Bloco Encolhido!"; pendingShrinkCurse = true
        android.util.Log.d("TRDBG", "CURSE applied: top=${top.width / unit}")
        state = GameState.WIZARD_SELECTION
    }
    fun debugDims() = android.util.Log.d("TRDBG", "DIMS top=${tower.getTopBlock()?.width?.div(unit)} next=${movingBlock?.width?.div(unit)} towerTopIdx=${tower.stackedBlocks.size}")
    // TEMP-DEBUG-END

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
