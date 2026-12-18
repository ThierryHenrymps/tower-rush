package com.henry.towerrush.versus

import android.os.SystemClock
import com.henry.towerrush.entities.Block
import com.henry.towerrush.entities.Tower
import com.henry.towerrush.game.PlacementRules
import com.henry.towerrush.powerups.CurseRules
import com.henry.towerrush.powerups.PowerUpManager
import com.henry.towerrush.ui.EffectsRenderer
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin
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
    /** Tempo restante (s) de cada maldição por tempo, indexado por [VersusCurse.ordinal]. */
    private val timers = FloatArray(CURSES.size)
    /** Relógio da partida (s) deste participante: só anda com a partida rolando. */
    var clock = 0f; private set
    /** Quando cada maldição acabou (relógio [clock]): base da recarga nas ofertas. */
    private val endedAt = FloatArray(CURSES.size) { -1000f }
    private var wobbleNext = 0f

    val turboT: Float get() = timers[VersusCurse.TURBO.ordinal]
    val wobbleT: Float get() = timers[VersusCurse.WOBBLE.ordinal]
    val fogT: Float get() = timers[VersusCurse.FOG.ordinal]

    /** Vento Forte: -1 sopra para a esquerda, 1 para a direita. */
    var windDir = 1f; private set
    /** Tempestade: rajada atual (tempo restante, direção) e quando caiu o último raio. */
    var gustT = 0f; private set
    var gustDir = 1f; private set
    private var gustNext = 0f
    var lightningAtMs = 0L; private set
    /** Pequeno Feiticeiro: largura "cheia" do bloco em movimento e fase da pulsação. */
    private var tinyBaseW = 0f
    private var tinyPhase = 0f
    /** Controles Invertidos: o bloco atual já foi virado pelo toque? */
    private var invertUsed = false
    var flipAtMs = 0L; private set
    /** O próximo toque só vai virar o bloco (Controles Invertidos ativos e ainda não usados). */
    val invertArmed: Boolean get() = timers[VersusCurse.INVERT.ordinal] > 0f && !invertUsed && moving != null
    /** Escorregadio/vento/sombra: de onde o último bloco saiu ao ser empurrado (rastro na tela). */
    var slipFromX = 0f; private set
    var slipAtMs = 0L; private set
    var slipBlock: Block? = null; private set

    /** Avisos para sons e efeitos (o motor repassa para a View). */
    var onCurseEnded: ((VersusCurse) -> Unit)? = null
    var onFlip: (() -> Unit)? = null

    val activeCurses: Set<VersusCurse>
        get() = buildSet {
            if (shrinkLeft > 0) add(VersusCurse.SHRINK)
            for (c in CURSES) if (timers[c.ordinal] > 0f) add(c)
        }

    fun hasCurse(c: VersusCurse): Boolean =
        if (c == VersusCurse.SHRINK) shrinkLeft > 0 else timers[c.ordinal] > 0f

    /** Maldição que acabou há pouco contra este participante (fica fora das ofertas). */
    fun onCooldown(c: VersusCurse): Boolean = clock - endedAt[c.ordinal] < VersusRules.CURSE_COOLDOWN

    val hasStrongCurse: Boolean get() = activeCurses.any { it.tier == CurseTier.STRONG }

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

    /**
     * Velocidade do bloco NESTE quadro, com todas as maldições de movimento (é o que se vê na
     * tela; o bot também usa este valor). O produto das maldições fica entre
     * [VersusRules.CURSE_SPEED_MIN] e [VersusRules.CURSE_SPEED_MAX]: acumular efeitos nunca
     * deixa o bloco parado nem rápido demais para reagir.
     */
    val instantSpeed: Float
        get() {
            var k = 1f
            if (turboT > 0f) k *= VersusRules.TURBO_FACTOR
            val b = moving
            val heavy = timers[VersusCurse.HEAVY.ordinal]
            if (b != null && heavy > 0f) {
                // pêndulo pesado: lento nas pontas, "despenca" pelo meio (sobre a torre)
                val center = (m.left + m.right) / 2f
                val half = ((m.right - m.left - b.width) / 2f).coerceAtLeast(1f)
                val p = ((b.x + b.width / 2f - center) / half).coerceIn(-1f, 1f)
                val e = envelope(heavy, VersusRules.HEAVY_SECONDS)
                k *= 1f + (HEAVY_EDGE + HEAVY_PEAK * (1f - p * p) - 1f) * e
            }
            val dir = if (movingRight) 1f else -1f
            val wind = timers[VersusCurse.WIND.ordinal]
            if (wind > 0f) k *= 1f + WIND_PUSH * windDir * dir * envelope(wind, VersusRules.WIND_SECONDS)
            if (gustT > 0f) k *= 1f + GUST_PUSH * gustDir * dir * sin(PI.toFloat() * (1f - gustT / GUST_TIME))
            k = k.coerceIn(VersusRules.CURSE_SPEED_MIN, VersusRules.CURSE_SPEED_MAX)
            var s = speed * k
            if (powerUps.isFrozen) s *= 0.4f
            return s
        }

    /** Entrada/saída suave (0..1) de uma maldição por tempo, para nada mudar de golpe. */
    private fun envelope(left: Float, total: Float): Float =
        min(1f, min(left / 0.5f, (total - left) / 0.35f + 0.05f)).coerceIn(0f, 1f)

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
        shrinkLeft = 0
        timers.fill(0f)
        endedAt.fill(-1000f)
        clock = 0f
        gustT = 0f; gustNext = 0f; lightningAtMs = 0L
        tinyBaseW = 0f; tinyPhase = 0f
        invertUsed = false; flipAtMs = 0L
        slipAtMs = 0L; slipBlock = null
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
            if (shrinkLeft == 0) curseEnded(VersusCurse.SHRINK)
        }
        tinyBaseW = w
        invertUsed = false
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
        clock += dt
        for (c in CURSES) {
            val t = timers[c.ordinal]
            if (t <= 0f) continue
            val nt = t - dt
            if (nt <= 0f) { timers[c.ordinal] = 0f; curseEnded(c) } else timers[c.ordinal] = nt
        }
        if (wobbleT > 0f) {
            wobbleNext -= dt
            if (wobbleNext <= 0f) {
                movingRight = !movingRight
                wobbleNext = 0.45f + Random.nextFloat() * 0.85f
            }
        }
        // tempestade: rajadas curtas em direção sorteada, cada uma com um raio
        if (gustT > 0f) gustT = (gustT - dt).coerceAtLeast(0f)
        if (timers[VersusCurse.STORM.ordinal] > 0f) {
            gustNext -= dt
            if (gustNext <= 0f && gustT <= 0f) {
                gustT = GUST_TIME
                gustDir = if (Random.nextBoolean()) 1f else -1f
                gustNext = 0.8f + Random.nextFloat() * 0.8f
                lightningAtMs = SystemClock.uptimeMillis()
            }
        }
        if (paused || isOut || recovering) return
        updateTiny(dt)
        val b = moving
        if (b == null) {
            if (respawnT > 0f) {
                respawnT -= dt
                if (respawnT <= 0f) spawn()
            }
            return
        }
        val s = instantSpeed
        if (movingRight) {
            b.x += s
            if (b.x + b.width >= m.right) { b.x = m.right - b.width; movingRight = false }
        } else {
            b.x -= s
            if (b.x <= m.left) { b.x = m.left; movingRight = true }
        }
    }

    /**
     * Tenta encaixar o bloco atual (toque do jogador ou decisão do bot). Retorna null quando o
     * toque não encaixa nada (pausado, sem bloco, ou o toque que só vira o bloco nos
     * Controles Invertidos).
     */
    fun place(): Outcome? {
        if (paused || isOut || recovering) return null
        val cur = moving ?: return null
        val top = tower.getTopBlock() ?: return null
        // Controles Invertidos: o 1º toque em cada bloco só faz ele virar
        if (timers[VersusCurse.INVERT.ordinal] > 0f && !invertUsed) {
            invertUsed = true
            movingRight = !movingRight
            flipAtMs = SystemClock.uptimeMillis()
            onFlip?.invoke()
            return null
        }
        // sombra: sem a folga que transforma um quase-acerto em encaixe perfeito
        val tolerance = if (timers[VersusCurse.SHADOW.ordinal] > 0f) 0f else 8f * m.unit
        lastCutRatio = 0f
        val oldW = cur.width

        val outcome: Outcome
        if (powerUps.isAutoPerfectActive) {
            powerUps.isAutoPerfectActive = false
            cur.x = top.x + (top.width - cur.width).coerceAtLeast(0f) / 2f
            outcome = Outcome.PERFECT
        } else {
            applyPlacementCurses(cur)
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

    /**
     * Maldições que agem no instante do toque, antes da regra de encaixe: escorregadio (o bloco
     * desliza na direção em que vinha, proporcional à velocidade: dá para compensar), vento
     * (empurrão leve e constante) e sombra (desvio pequeno).
     */
    private fun applyPlacementCurses(cur: Block) {
        val dir = if (movingRight) 1f else -1f
        val from = cur.x
        if (timers[VersusCurse.SLIPPERY.ordinal] > 0f) cur.x += dir * instantSpeed * SLIP_FRAMES
        if (timers[VersusCurse.WIND.ordinal] > 0f) cur.x += windDir * WIND_DRIFT * m.unit
        if (timers[VersusCurse.SHADOW.ordinal] > 0f) cur.x += (Random.nextFloat() * 2f - 1f) * SHADOW_JITTER * m.unit
        if (cur.x != from) {
            slipFromX = from
            slipAtMs = SystemClock.uptimeMillis()
            slipBlock = cur
        }
    }

    /** Pequeno Feiticeiro: a largura do bloco pulsa (centro fixo); fora da maldição volta ao normal. */
    private fun updateTiny(dt: Float) {
        val b = moving ?: return
        val t = timers[VersusCurse.TINY.ordinal]
        if (tinyBaseW <= 0f) tinyBaseW = b.width
        if (t <= 0f && b.width == tinyBaseW) return
        tinyPhase += dt * 2f * PI.toFloat() / TINY_PERIOD
        val amp = if (t > 0f) envelope(t, VersusRules.TINY_SECONDS) else 0f
        val nw = if (amp <= 0f) tinyBaseW else tinyBaseW * (1f - TINY_DEPTH * amp * (0.5f - 0.5f * cos(tinyPhase)))
        b.x += (b.width - nw) / 2f
        b.width = nw
        if (b.x < m.left) b.x = m.left
        if (b.x + b.width > m.right) b.x = m.right - b.width
    }

    private fun curseEnded(c: VersusCurse) {
        endedAt[c.ordinal] = clock
        onCurseEnded?.invoke(c)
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

    /**
     * Recebe uma maldição. Reaplicar uma que já está ativa só renova o tempo. Uma maldição forte
     * sobre quem já sofre outra forte dura menos ([VersusRules.STRONG_STACK_FACTOR]).
     */
    fun applyCurse(c: VersusCurse) {
        val stacked = c.tier == CurseTier.STRONG && activeCurses.any { it.tier == CurseTier.STRONG && it != c }
        lastCurse = c
        curseHitAtMs = SystemClock.uptimeMillis()
        if (c == VersusCurse.SHRINK) {
            shrinkLeft = if (stacked) VersusRules.SHRINK_BLOCKS - 1 else VersusRules.SHRINK_BLOCKS
        } else {
            timers[c.ordinal] = VersusRules.curseSeconds(c) * (if (stacked) VersusRules.STRONG_STACK_FACTOR else 1f)
        }
        when (c) {
            VersusCurse.WOBBLE -> wobbleNext = 0.3f
            VersusCurse.WIND -> windDir = if (Random.nextBoolean()) 1f else -1f
            VersusCurse.STORM -> { gustNext = 0.35f; gustT = 0f }
            VersusCurse.INVERT -> invertUsed = false
            VersusCurse.TINY -> { moving?.let { tinyBaseW = it.width }; tinyPhase = 0f }
            else -> {}
        }
        // o encolhimento vale já para o bloco que está entrando (sem mexer na torre)
        if (c == VersusCurse.SHRINK) {
            val b = moving
            val top = tower.getTopBlock()
            if (b != null && top != null) {
                val src = if (hasCurse(VersusCurse.TINY) && tinyBaseW > 0f) tinyBaseW else b.width
                val nw = CurseRules.shrunkWidth(src, MIN_CURSE_WIDTH * m.unit)
                if (!movingRight) b.x += b.width - nw
                b.width = nw
                tinyBaseW = nw
                shrinkLeft--
                if (shrinkLeft == 0) curseEnded(VersusCurse.SHRINK)
            }
        }
    }

    /** Fração restante (0..1) de cada maldição, para o indicador de duração do HUD. */
    fun curseFraction(c: VersusCurse): Float = when (c) {
        VersusCurse.SHRINK -> shrinkLeft / VersusRules.SHRINK_BLOCKS.toFloat()
        else -> timers[c.ordinal] / VersusRules.curseSeconds(c)
    }

    companion object {
        const val INITIAL_SPEED = 9.2f
        const val SPEED_STEP = 0.25f
        const val MAX_SPEED = 19f
        const val MIN_CURSE_WIDTH = 80f
        const val RESPAWN_DELAY = 0.55f

        private val CURSES = VersusCurse.values()
        /** Gravidade Pesada: multiplicador nas pontas e ganho extra no meio do trajeto. */
        const val HEAVY_EDGE = 0.7f
        const val HEAVY_PEAK = 0.85f
        /** Vento: ±32% de velocidade a favor/contra e empurrão de 5 unidades no encaixe. */
        const val WIND_PUSH = 0.32f
        const val WIND_DRIFT = 5f
        /** Tempestade: duração e força de cada rajada. */
        const val GUST_TIME = 0.45f
        const val GUST_PUSH = 0.8f
        /** Escorregadio: o bloco anda mais este número de quadros depois do toque. */
        const val SLIP_FRAMES = 3f
        /** Sombra: desvio máximo (unidades de referência; o bloco inicial tem 300). */
        const val SHADOW_JITTER = 6f
        /** Pequeno Feiticeiro: encolhe até 28% num ciclo de 1,5 s. */
        const val TINY_DEPTH = 0.28f
        const val TINY_PERIOD = 1.5f
    }
}
