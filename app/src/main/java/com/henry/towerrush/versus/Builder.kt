package com.henry.towerrush.versus

import android.os.SystemClock
import com.henry.towerrush.entities.Block
import com.henry.towerrush.entities.Tower
import com.henry.towerrush.game.PlacementRules
import com.henry.towerrush.powerups.CurseRules
import com.henry.towerrush.powerups.PowerUpManager
import com.henry.towerrush.ui.EffectsRenderer
import kotlin.random.Random

/** Medidas do mundo, iguais às do modo clássico (mesma física, mesmos blocos). */
class WorldMetrics(
    val unit: Float,
    val speedUnit: Float,
    val blockHeight: Float,
    val defaultWidth: Float,
    /** x do bloco base (mesma referência do [com.henry.towerrush.entities.IsoProjection]). */
    val baseX: Float,
    val baseY: Float
) {
    /** Faixa de movimento do bloco: um pouco mais estreita que a tela, para as duas torres caberem. */
    val left: Float get() = baseX - defaultWidth * RANGE_EXTRA
    val right: Float get() = baseX + defaultWidth * (1f + RANGE_EXTRA)

    companion object {
        const val RANGE_EXTRA = 0.34f
    }
}

/**
 * Um participante do modo 1v1 (jogador ou bot): torre, bloco em movimento, chances,
 * poderes e maldições ativas. Cada [Builder] tem estado próprio — nada é compartilhado
 * entre as duas torres. A regra de encaixe é a mesma do modo clássico ([PlacementRules]).
 */
class Builder(val isPlayer: Boolean) {
    enum class Outcome { PERFECT, CUT, SAVED, MISS }

    val tower = Tower()
    val powerUps = PowerUpManager()
    val effects = EffectsRenderer()

    var moving: Block? = null
        private set
    var hearts = VersusRules.HEARTS
        private set
    /** Blocos encaixados (sem contar a base). */
    var height = 0
        private set
    var perfects = 0
        private set
    var perfectStreak = 0
        private set
    /** Aparições do mago deste participante (1ª = poder, 2ª = maldição...). */
    var appearances = 0

    /** Construção pausada enquanto o próprio mago apresenta cartas. */
    var paused = false
    /**
     * Perdeu uma chance e o mago está caindo / invocando uma nova nuvem: nenhum bloco novo
     * entra até ele voltar (ver [beginRecovery] e [endRecovery]). Não muda corações nem regras.
     */
    var recovering = false; private set

    // ------------------------------------------------------------ maldições recebidas
    var shrinkLeft = 0; private set
    var turboT = 0f; private set
    var wobbleT = 0f; private set
    var fogT = 0f; private set
    private var wobbleNext = 0f

    val activeCurses: Set<VersusCurse>
        get() = buildSet {
            if (shrinkLeft > 0) add(VersusCurse.SHRINK)
            if (turboT > 0f) add(VersusCurse.TURBO)
            if (wobbleT > 0f) add(VersusCurse.WOBBLE)
            if (fogT > 0f) add(VersusCurse.FOG)
        }

    // ------------------------------------------------------------ feedback visual
    var heartLostAtMs = 0L; private set
    var curseHitAtMs = 0L; private set
    var lastCurse: VersusCurse? = null; private set
    var lastOutcome: Outcome? = null; private set
    /** Fração do bloco perdida no último corte (0..1) — "quase caiu". */
    var lastCutRatio = 0f; private set
    var lastPlaced: Block? = null; private set
    /** Contador de eventos de encaixe/erro (o motor compara para disparar reações). */
    var events = 0; private set

    private lateinit var m: WorldMetrics
    private var palette: List<Int> = listOf(0)
    private var aquatic = false
    /** Construção com água (mago Maré): os blocos nascem como molde de água (só desenho). */
    var waterBuild = false
    private var speed = 0f
    var movingRight = true; private set
    private var respawnT = 0f

    val currentSpeed: Float
        get() {
            var s = speed
            if (powerUps.isFrozen) s *= 0.4f
            if (turboT > 0f) s *= VersusRules.TURBO_FACTOR
            return s
        }
    val baseSpeed: Float get() = INITIAL_SPEED * m.speedUnit
    val speedRatio: Float get() = currentSpeed / baseSpeed
    val widthRatio: Float get() = ((tower.getTopBlock()?.width ?: m.defaultWidth) / m.defaultWidth).coerceIn(0f, 1f)
    val isOut: Boolean get() = hearts <= 0

    fun reset(metrics: WorldMetrics, colors: List<Int>, isAquatic: Boolean) {
        m = metrics
        palette = colors
        aquatic = isAquatic
        tower.clear()
        effects.clear()
        powerUps.reset()
        hearts = VersusRules.HEARTS
        height = 0; perfects = 0; perfectStreak = 0; appearances = 0
        paused = false
        recovering = false
        shrinkLeft = 0; turboT = 0f; wobbleT = 0f; fogT = 0f
        heartLostAtMs = 0L; curseHitAtMs = 0L; lastCurse = null; lastOutcome = null
        lastCutRatio = 0f; lastPlaced = null; events = 0
        speed = INITIAL_SPEED * m.speedUnit
        respawnT = 0f
        tower.addBlock(Block(m.baseX, m.baseY, m.defaultWidth, m.blockHeight, colors[0], isAquatic = aquatic))
        moving = null
    }

    /** Bloco seguinte (alterna o lado de entrada para a disputa não ficar previsível). */
    fun spawn() {
        val top = tower.getTopBlock() ?: return
        var w = top.width
        if (shrinkLeft > 0) {
            w = CurseRules.shrunkWidth(w, MIN_CURSE_WIDTH * m.unit)
            shrinkLeft--
        }
        val fromLeft = height % 2 == 0
        movingRight = fromLeft
        moving = Block(
            x = if (fromLeft) m.left else m.right - w,
            y = top.y - m.blockHeight,
            width = w,
            height = m.blockHeight,
            color = palette[(height + 1) % palette.size],
            isAquatic = aquatic
        ).also { if (waterBuild) it.beginWaterMold() }
    }

    /** Atualização por quadro (~60 fps). [running] = partida em andamento. */
    fun update(dt: Float, running: Boolean) {
        effects.update()
        if (!running) return
        powerUps.update()
        if (turboT > 0f) turboT = (turboT - dt).coerceAtLeast(0f)
        if (fogT > 0f) fogT = (fogT - dt).coerceAtLeast(0f)
        if (wobbleT > 0f) {
            wobbleT = (wobbleT - dt).coerceAtLeast(0f)
            wobbleNext -= dt
            if (wobbleNext <= 0f) {
                movingRight = !movingRight
                wobbleNext = 0.45f + Random.nextFloat() * 0.85f
            }
        }
        if (paused || isOut || recovering) return
        val b = moving
        if (b == null) {
            if (respawnT > 0f) {
                respawnT -= dt
                if (respawnT <= 0f) spawn()
            }
            return
        }
        val s = currentSpeed
        if (movingRight) {
            b.x += s
            if (b.x + b.width >= m.right) { b.x = m.right - b.width; movingRight = false }
        } else {
            b.x -= s
            if (b.x <= m.left) { b.x = m.left; movingRight = true }
        }
    }

    /** Tenta encaixar o bloco atual (toque do jogador ou decisão do bot). */
    fun place(): Outcome? {
        if (paused || isOut || recovering) return null
        val cur = moving ?: return null
        val top = tower.getTopBlock() ?: return null
        val tolerance = 8f * m.unit
        lastCutRatio = 0f
        val oldW = cur.width

        val outcome: Outcome
        if (powerUps.isAutoPerfectActive) {
            powerUps.isAutoPerfectActive = false
            cur.x = top.x + (top.width - cur.width).coerceAtLeast(0f) / 2f
            outcome = Outcome.PERFECT
        } else {
            val r = PlacementRules.resolve(cur.x, cur.width, top.x, top.width, tolerance)
            outcome = when (r.kind) {
                PlacementRules.Kind.PERFECT -> { cur.x = r.x; cur.width = r.width; Outcome.PERFECT }
                PlacementRules.Kind.CUT -> {
                    cur.x = r.x; cur.width = r.width
                    effects.spawnDebris(r.cutX, r.cutWidth, cur)
                    lastCutRatio = (r.cutWidth / oldW).coerceIn(0f, 1f)
                    Outcome.CUT
                }
                PlacementRules.Kind.MISS -> when {
                    powerUps.hasSecondChance -> { powerUps.hasSecondChance = false; cur.x = top.x; Outcome.SAVED }
                    powerUps.extraShields > 0 -> { powerUps.extraShields--; cur.x = top.x; Outcome.SAVED }
                    else -> Outcome.MISS
                }
            }
        }

        lastOutcome = outcome
        events++
        if (outcome == Outcome.MISS) {
            // o bloco cai inteiro: perde uma chance, a torre continua igual
            effects.spawnDebris(cur.x, cur.width, cur)
            moving = null
            hearts--
            perfectStreak = 0
            heartLostAtMs = SystemClock.uptimeMillis()
            if (!isOut) respawnT = RESPAWN_DELAY
            return outcome
        }

        cur.landedAtMs = SystemClock.uptimeMillis()
        if (outcome == Outcome.SAVED && cur.width > top.width) cur.width = top.width
        tower.addBlock(cur)
        lastPlaced = cur
        moving = null
        height++
        if (outcome == Outcome.PERFECT) {
            perfects++; perfectStreak++
            // com água, o brilho do encaixe perfeito sai quando o bloco se materializa
            if (!cur.isWaterBuilding) effects.spawnPerfect(cur)
        } else {
            perfectStreak = 0
        }
        speed = (speed + SPEED_STEP * m.speedUnit).coerceAtMost(MAX_SPEED * m.speedUnit)
        return outcome
    }

    /** Depois de um encaixe: novo bloco, a menos que o mago vá aparecer. */
    fun continueAfterPlacement() {
        if (!isOut && !paused && !recovering && moving == null && respawnT <= 0f) spawn()
    }

    /** Início da sequência de queda do mago: segura o próximo bloco. */
    fun beginRecovery() {
        recovering = true
        respawnT = 0f
        moving = null
    }

    /** O mago voltou para a nuvem: a partida segue com um bloco novo (se ainda estiver rolando). */
    fun endRecovery(running: Boolean) {
        recovering = false
        if (running && !paused && !isOut && moving == null) spawn()
    }

    fun pauseForWizard() {
        paused = true
        moving = null
        respawnT = 0f
    }

    fun resume() {
        paused = false
        if (moving == null && !isOut && !recovering) spawn()
    }

    fun applyCurse(c: VersusCurse) {
        lastCurse = c
        curseHitAtMs = SystemClock.uptimeMillis()
        when (c) {
            VersusCurse.SHRINK -> shrinkLeft = VersusRules.SHRINK_BLOCKS
            VersusCurse.TURBO -> turboT = VersusRules.TURBO_SECONDS
            VersusCurse.WOBBLE -> { wobbleT = VersusRules.WOBBLE_SECONDS; wobbleNext = 0.3f }
            VersusCurse.FOG -> fogT = VersusRules.FOG_SECONDS
        }
        // o encolhimento vale já para o bloco que está entrando (sem mexer na torre)
        if (c == VersusCurse.SHRINK) {
            val b = moving
            val top = tower.getTopBlock()
            if (b != null && top != null) {
                val nw = CurseRules.shrunkWidth(b.width, MIN_CURSE_WIDTH * m.unit)
                if (!movingRight) b.x += b.width - nw
                b.width = nw
                shrinkLeft--
            }
        }
    }

    /** Remaining fraction (0..1) of each timed curse, for the HUD. */
    fun curseFraction(c: VersusCurse): Float = when (c) {
        VersusCurse.SHRINK -> shrinkLeft / VersusRules.SHRINK_BLOCKS.toFloat()
        VersusCurse.TURBO -> turboT / VersusRules.TURBO_SECONDS
        VersusCurse.WOBBLE -> wobbleT / VersusRules.WOBBLE_SECONDS
        VersusCurse.FOG -> fogT / VersusRules.FOG_SECONDS
    }


    companion object {
        const val INITIAL_SPEED = 9.2f
        const val SPEED_STEP = 0.25f
        const val MAX_SPEED = 19f
        const val MIN_CURSE_WIDTH = 80f
        const val RESPAWN_DELAY = 0.55f
    }
}
