package com.henry.towerrush.entities

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import com.henry.towerrush.media.WizardSfx
import com.henry.towerrush.powerups.PowerUpType
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.random.Random

/**
 * Mago mascote do Tower Rush: um único personagem que acompanha o jogador o tempo todo.
 *
 * - Fica na sua nuvem numa posição "casa" (definida pelo GameView conforme a tela/estado).
 * - Executa animações idle escolhidas aleatoriamente (flutuar, passear, deitar, sentar,
 *   olhar para o jogador, mexer no cajado, pequenas magias, risadas, acenos), com piscadas
 *   independentes e transições suaves (todos os parâmetros de pose são interpolados).
 * - Reage à partida (encaixe perfeito, corte, fim de jogo) e acompanha o bloco com o olhar.
 * - Nos power-ups: sobe com a nuvem até o palco, apresenta as cartas, reage à escolha,
 *   faz o gesto com o cajado, lança a energia até a torre e desce de volta para casa.
 *   Nunca gira/rodopia: só translação, flutuação e pequenas inclinações.
 *
 * Coordenadas locais: (0,0) = topo da nuvem sob os pés; a ponta do chapéu fica em ~-360.
 */
class Wizard {
    enum class Phase { HIDDEN, MASCOT, PRESENTING, CASTING, RETURNING }

    enum class Action {
        FLOAT, DRIFT, LIE_DOWN, SIT, LOOK_AT_PLAYER, LOOK_AROUND, STAFF_FIDDLE, MINI_MAGIC, LAUGH, ARM_WAVE,
        CELEBRATE, SURPRISED, SAD,
        /** Modo 1v1: bravo (sobrancelhas inclinadas, braços cruzados, aura intensa). */
        ANGRY,
        /** Modo 1v1: provocação (risada + gesto com o cajado). */
        TAUNT
    }

    var skinColor: String = "red" // "red", "blue", "purple"

    /** Recebe os eventos sonoros do personagem (o GameView decide se/como tocar). */
    var soundListener: ((WizardSfx) -> Unit)? = null
    var currentCards: List<PowerUpType> = emptyList()
        private set
    var phase: Phase = Phase.HIDDEN
        private set
    var action: Action = Action.FLOAT
        private set

    val isVisible: Boolean get() = phase != Phase.HIDDEN

    /** Opacidade das cartas de poder (aparecem depois que o mago chega ao palco). */
    val cardsAlpha: Float
        get() = when (phase) {
            Phase.PRESENTING -> ((t - 0.75f) / 0.4f).coerceIn(0f, 1f)
            Phase.CASTING -> (1f - castT / 0.22f).coerceIn(0f, 1f)
            else -> 0f
        }

    /** Só aceita a escolha quando as cartas já estão visíveis e nenhum feitiço está em curso. */
    val acceptingChoice: Boolean get() = phase == Phase.PRESENTING && t > 0.95f

    // ------------------------------------------------------------ posição na tela
    var x = 0f; private set
    var y = 0f; private set
    var scale = 1f; private set
    private var vx = 0f
    private var vy = 0f
    private var placed = false

    private var homeX = 0f
    private var homeY = 0f
    private var homeScale = 1f
    private var stageX = 0f
    private var stageY = 0f
    private var stageScale = 1f
    private var roomLeft = 0f
    private var roomRight = 0f

    // patrulha lateral (mascote): destino atual, pausa ao chegar e ritmo variado por trecho
    private var patrolTarget = 0f
    private var patrolPause = 1f
    private var patrolSpeed = 1f
    private var patrolInit = false
    private var spellSoundDone = false

    private var lookTargetX = 0f
    private var lookTargetY = 0f
    private var hasLookTarget = false

    // ------------------------------------------------------------ tempo / estado
    private var clock = 0f
    private var t = 0f            // tempo na fase atual
    private var actionT = 0f
    private var actionDuration = 4f
    private var lastAction = Action.FLOAT

    private var blinkTimer = 2.5f
    private var blinkT = -1f
    private var doubleBlink = false

    // feitiço
    private var castT = 0f
    private var spellType: PowerUpType? = null
    private var spellLabel = ""
    private var spellCol = 0xFFB17EFF.toInt()
    /** Feitiço ofensivo (maldição do modo 1v1): pose maliciosa e risada após o impacto. */
    private var hostileCast = false
    private var spellTargetX = 0f
    private var spellTargetY = 0f
    private var onSpellComplete: (() -> Unit)? = null
    private var orbLaunched = false
    private var orbStartX = 0f
    private var orbStartY = 0f
    private var orbX = 0f
    private var orbY = 0f
    private val trailX = FloatArray(14)
    private val trailY = FloatArray(14)
    private var trailCount = 0
    private var impactT = -1f
    private var impactX = 0f
    private var impactY = 0f
    private var impactLabel = ""
    private var impactColor = 0xFF00F0FF.toInt()

    // ------------------------------------------------------------ pose (interpolada)
    private class Pose {
        var bodyDy = 0f; var tilt = 0f; var lie = 0f; var sit = 0f
        var lArm = 1.95f; var rArm = 1.15f; var staff = -1.38f
        var headTilt = 0f
        var eyeOpen = 1f; var eyeHappy = 0f; var eyeWide = 1f
        var brow = 0f; var smile = 0.5f; var mouthOpen = 0f; var mouthO = 0f
        var lookX = 0f; var lookY = 0f
        var hatDroop = 0f; var glow = 0.35f; var palmMagic = 0f
        var bounce = 0f; var wave = 0f; var laugh = 0f; var fiddle = 0f; var kick = 0f; var zzz = 0f
        var lean = 0f; var anger = 0f

        fun neutral() {
            bodyDy = 0f; tilt = 0f; lie = 0f; sit = 0f
            lArm = 1.95f; rArm = 1.15f; staff = -1.38f
            headTilt = 0f
            eyeOpen = 1f; eyeHappy = 0f; eyeWide = 1f
            brow = 0f; smile = 0.5f; mouthOpen = 0f; mouthO = 0f
            lookX = 0f; lookY = 0f
            hatDroop = 0f; glow = 0.35f; palmMagic = 0f
            bounce = 0f; wave = 0f; laugh = 0f; fiddle = 0f; kick = 0f; zzz = 0f
            lean = 0f; anger = 0f
        }

        fun approach(o: Pose, k: Float) {
            bodyDy += (o.bodyDy - bodyDy) * k; tilt += (o.tilt - tilt) * k
            lie += (o.lie - lie) * k; sit += (o.sit - sit) * k
            lArm += (o.lArm - lArm) * k; rArm += (o.rArm - rArm) * k; staff += (o.staff - staff) * k
            headTilt += (o.headTilt - headTilt) * k
            eyeOpen += (o.eyeOpen - eyeOpen) * k; eyeHappy += (o.eyeHappy - eyeHappy) * k
            eyeWide += (o.eyeWide - eyeWide) * k; brow += (o.brow - brow) * k
            smile += (o.smile - smile) * k; mouthOpen += (o.mouthOpen - mouthOpen) * k
            mouthO += (o.mouthO - mouthO) * k
            lookX += (o.lookX - lookX) * k; lookY += (o.lookY - lookY) * k
            hatDroop += (o.hatDroop - hatDroop) * k; glow += (o.glow - glow) * k
            palmMagic += (o.palmMagic - palmMagic) * k
            bounce += (o.bounce - bounce) * k; wave += (o.wave - wave) * k; laugh += (o.laugh - laugh) * k
            fiddle += (o.fiddle - fiddle) * k; kick += (o.kick - kick) * k; zzz += (o.zzz - zzz) * k
            lean += (o.lean - lean) * k; anger += (o.anger - anger) * k
        }
    }

    private val pose = Pose()
    private val target = Pose()

    // geometria calculada por frame (coordenadas do corpo)
    private var lHandX = 0f; private var lHandY = 0f
    private var rHandX = 0f; private var rHandY = 0f
    private var tipX = 0f; private var tipY = 0f
    private var staffBotX = 0f; private var staffBotY = 0f
    private var lArmAng = 0f; private var rArmAng = 0f; private var staffAng = 0f
    private var bob = 0f
    private var jump = 0f
    private var hatSway = 0f
    private var hatVel = 0f
    private var cloudSquash = 0f

    private val bodyMatrix = Matrix()
    private val mapPts = FloatArray(2)
    private var tipScreenX = 0f; private var tipScreenY = 0f
    private var palmScreenX = 0f; private var palmScreenY = 0f
    private var headScreenX = 0f; private var headScreenY = 0f

    // ------------------------------------------------------------ partículas (tela)
    private val pCount = 120
    private val px = FloatArray(pCount)
    private val py = FloatArray(pCount)
    private val pvx = FloatArray(pCount)
    private val pvy = FloatArray(pCount)
    private val plife = FloatArray(pCount)
    private val psize = FloatArray(pCount)
    private val pcol = IntArray(pCount)

    private val redSparks = intArrayOf(0xFFFFE27A.toInt(), 0xFFFFFFFF.toInt(), 0xFFFF9BE0.toInt(), 0xFFFFC2D1.toInt())
    private val blueSparks = intArrayOf(0xFFA8EEFF.toInt(), 0xFF7BE8FF.toInt(), 0xFFFFFFFF.toInt(), 0xFF4DA6FF.toInt())
    private val purpleSparks = intArrayOf(0xFFD1A8FF.toInt(), 0xFFB17EFF.toInt(), 0xFFFFB6F0.toInt(), 0xFFFFFFFF.toInt())

    private fun sparkColors(): IntArray = when (skinColor) {
        "blue" -> blueSparks
        "purple" -> purpleSparks
        else -> redSparks
    }

    // ------------------------------------------------------------ tintas
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val shaded = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create("sans-serif-black", Typeface.NORMAL)
    }
    private val path = Path()
    private val moonCut = Path()
    private val rect = RectF()

    private class Palette(
        val main: Int, val light: Int, val dark: Int, val shadow: Int,
        val robe: Shader, val hat: Shader, val sleeve: Int, val glow: Int
    )

    private var palette: Palette? = null
    private var paletteSkin = ""

    private val faceShader: Shader = RadialGradient(
        -18f, -228f, 96f, intArrayOf(0xFFFFE6D3.toInt(), 0xFFFFD9BF.toInt(), 0xFFF2BFA0.toInt()),
        floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP
    )
    private val blushShader: Shader = RadialGradient(
        0f, 0f, 1f, intArrayOf(0x99FF7D8F.toInt(), 0x00FF7D8F), null, Shader.TileMode.CLAMP
    )
    private val cloudTopShader: Shader = LinearGradient(
        0f, -40f, 0f, 50f,
        intArrayOf(0xFFFFFFFF.toInt(), 0xFFF1EAFF.toInt(), 0xFFC9B6F5.toInt()),
        floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP
    )
    private val cloudBackShader: Shader = LinearGradient(
        0f, -40f, 0f, 60f,
        intArrayOf(0xFFE4D8FF.toInt(), 0xFFB79EF0.toInt(), 0xFF8E6FD8.toInt()),
        floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP
    )
    private val woodShader: Shader = LinearGradient(
        -6f, 0f, 6f, 0f, intArrayOf(0xFFB98053.toInt(), 0xFF7A4B2A.toInt(), 0xFF5A3219.toInt()),
        floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP
    )

    private fun pal(): Palette {
        val cached = palette
        if (cached != null && paletteSkin == skinColor) return cached
        val (main, light, dark, shadow, glow) = when (skinColor) {
            "blue" -> listOf(0xFF3C7BE8.toInt(), 0xFF6FA8FF.toInt(), 0xFF2A4FA0.toInt(), 0x55143A80, 0xFF7BE8FF.toInt())
            "purple" -> listOf(0xFF9B3BF0.toInt(), 0xFFC27BFF.toInt(), 0xFF6420A8.toInt(), 0x55451B78, 0xFFFFB6F0.toInt())
            else -> listOf(0xFFE8453C.toInt(), 0xFFFF7A66.toInt(), 0xFFA82630.toInt(), 0x55801820, 0xFFFFE27A.toInt())
        }
        val robe = LinearGradient(
            -90f, -160f, 80f, -20f, intArrayOf(light, main, dark), floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP
        )
        val hat = LinearGradient(
            -70f, -250f, 60f, -350f, intArrayOf(main, light, main), floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP
        )
        val p = Palette(main, light, dark, shadow, robe, hat, main, glow)
        palette = p
        paletteSkin = skinColor
        return p
    }

    // ================================================================ API

    /**
     * Posição de descanso do mascote (pés sobre a nuvem). Chamado todo frame pelo GameView.
     * [roomL]/[roomR]: quanto (px) ele pode passear para cada lado sem sair da tela/invadir a torre.
     */
    fun setHome(cx: Float, cy: Float, s: Float, roomL: Float, roomR: Float) {
        homeX = cx; homeY = cy; homeScale = s; roomLeft = roomL; roomRight = roomR
        if (!placed) {
            placed = true
            x = cx; y = cy; scale = s
            vx = 0f; vy = 0f
        }
        if (phase == Phase.HIDDEN) {
            phase = Phase.MASCOT
            t = 0f
            pickAction(Action.FLOAT, 2.5f)
        }
    }

    /** Palco usado na apresentação dos poderes. */
    fun setStage(cx: Float, cy: Float, s: Float) {
        stageX = cx; stageY = cy; stageScale = s
    }

    fun setLookTarget(tx: Float, ty: Float) {
        lookTargetX = tx; lookTargetY = ty; hasLookTarget = true
    }

    fun clearLookTarget() {
        hasLookTarget = false
    }

    /** O mago sobe até o palco e apresenta três poderes. */
    fun summon(pool: List<PowerUpType> = PowerUpType.values().toList()) {
        currentCards = pool.shuffled().take(3)
        if (phase == Phase.HIDDEN) {
            placed = true
            x = stageX; y = stageY; scale = stageScale
        }
        phase = Phase.PRESENTING
        t = 0f
        burst(x, y - 60f * scale, 16, 6f * scale)
    }

    fun castSpell(type: PowerUpType, targetX: Float, targetY: Float, onComplete: () -> Unit) {
        if (phase != Phase.PRESENTING) {
            onComplete()
            return
        }
        spellType = type
        spellLabel = type.title
        spellCol = spellColor(type)
        hostileCast = false
        startCast(targetX, targetY, onComplete)
    }

    /**
     * Modo 1v1: lança uma maldição ([label], cor [color]) em direção a [targetX]/[targetY]
     * (topo da torre adversária). Mesma coreografia do feitiço de poder, com pose maliciosa.
     */
    fun castCurse(label: String, color: Int, targetX: Float, targetY: Float, onComplete: () -> Unit) {
        if (phase != Phase.PRESENTING) {
            onComplete()
            return
        }
        spellType = null
        spellLabel = label
        spellCol = color
        hostileCast = true
        startCast(targetX, targetY, onComplete)
    }

    private fun startCast(targetX: Float, targetY: Float, onComplete: () -> Unit) {
        spellTargetX = targetX
        spellTargetY = targetY
        onSpellComplete = onComplete
        castT = 0f
        orbLaunched = false
        spellSoundDone = false
        trailCount = 0
        phase = Phase.CASTING
        t = 0f
        burst(x, y - 220f * scale, 22, 7f * scale)
    }

    fun celebrate() = react(Action.CELEBRATE, 1.5f) { burst(x, y - 330f * scale, 14, 6f * scale) }
    fun expressSurprise() = react(Action.SURPRISED, 1.2f) {}
    fun expressSad() = react(Action.SAD, 3.2f) {}
    fun expressAngry(duration: Float = 2.6f) = react(Action.ANGRY, duration) {}
    fun taunt(duration: Float = 2.2f) = react(Action.TAUNT, duration) { burst(tipScreenX, tipScreenY, 8, 4f * scale) }
    fun celebrateLong(duration: Float = 4f) = react(Action.CELEBRATE, duration) { burst(x, y - 330f * scale, 18, 7f * scale) }

    /** Nova partida: cancela qualquer evento pendente, mas o mago continua presente. */
    fun onNewGame() {
        currentCards = emptyList()
        onSpellComplete = null
        spellType = null
        hostileCast = false
        impactT = -1f
        orbLaunched = false
        if (phase == Phase.PRESENTING || phase == Phase.CASTING) {
            phase = Phase.RETURNING
            t = 0f
        }
        if (action == Action.SAD) pickAction(Action.FLOAT, 2f)
    }



    /** Compatibilidade: equivalente a [onNewGame]. */
    fun reset() = onNewGame()

    private inline fun react(a: Action, duration: Float, extra: () -> Unit) {
        if (phase != Phase.MASCOT && phase != Phase.RETURNING) return
        pickAction(a, duration)
        actionSound(a, spontaneous = false)
        extra()
    }

    private fun sfx(s: WizardSfx) {
        soundListener?.invoke(s)
    }

    /** Som de cada ação; as espontâneas tocam só às vezes para não cansar. */
    private fun actionSound(a: Action, spontaneous: Boolean) {
        val s = when (a) {
            Action.LIE_DOWN -> WizardSfx.YAWN
            Action.SIT, Action.ARM_WAVE -> WizardSfx.POP
            Action.MINI_MAGIC, Action.STAFF_FIDDLE -> WizardSfx.TWINKLE
            Action.LAUGH -> WizardSfx.GIGGLE
            Action.CELEBRATE -> WizardSfx.CHEER
            Action.SURPRISED -> WizardSfx.SURPRISE
            Action.SAD -> WizardSfx.SAD
            Action.ANGRY -> WizardSfx.SURPRISE
            Action.TAUNT -> WizardSfx.GIGGLE
            else -> return
        }
        if (!spontaneous || Random.nextFloat() < 0.6f) sfx(s)
    }

    // ================================================================ atualização

    /** Chamado uma vez por frame (~60 fps). */
    fun update() {
        val dt = 1f / 60f
        clock += dt
        if (phase == Phase.HIDDEN) {
            updateParticles()
            return
        }
        t += dt

        when (phase) {
            Phase.MASCOT -> updateIdleScheduler(dt)
            Phase.PRESENTING -> {}
            Phase.CASTING -> updateCasting(dt)
            Phase.RETURNING -> {
                val dist = hypot(x - patrolTarget, y - homeY)
                if (t > 0.5f && dist < 4f * scale && abs(vy) < 30f * scale) {
                    phase = Phase.MASCOT
                    t = 0f
                    pickAction(Action.FLOAT, 1.5f + Random.nextFloat() * 1.5f)
                }
            }
            else -> {}
        }
        if (impactT >= 0f) {
            impactT += dt
            if (impactT > 1.3f) impactT = -1f
        }

        updateMovement(dt)
        updateBlink(dt)
        buildTargetPose()
        pose.approach(target, 1f - exp(-9f * dt))
        computeGeometry()
        updateEmitters()
        updateParticles()
    }

    private fun updateIdleScheduler(dt: Float) {
        actionT += dt
        if (actionT < actionDuration) return
        val showy = action != Action.FLOAT
        val next = if (showy && Random.nextFloat() < 0.5f) {
            Action.FLOAT
        } else {
            val options = arrayOf(
                Action.DRIFT to 2.6f, Action.LIE_DOWN to 1.4f, Action.SIT to 1.8f, Action.LOOK_AT_PLAYER to 1.6f,
                Action.LOOK_AROUND to 1.6f, Action.STAFF_FIDDLE to 1.6f, Action.MINI_MAGIC to 1.7f, Action.LAUGH to 1.2f,
                Action.ARM_WAVE to 1.2f, Action.CELEBRATE to 0.6f, Action.FLOAT to 1.2f
            ).filter { it.first != action && it.first != lastAction }
            val total = options.sumOf { it.second.toDouble() }.toFloat()
            var r = Random.nextFloat() * total
            var chosen = options.last().first
            for ((a, w) in options) {
                r -= w
                if (r <= 0f) { chosen = a; break }
            }
            chosen
        }
        val d = when (next) {
            Action.FLOAT -> 2.5f + Random.nextFloat() * 3f
            Action.DRIFT -> 4f + Random.nextFloat() * 3f
            Action.LIE_DOWN -> 5f + Random.nextFloat() * 3f
            Action.SIT -> 4f + Random.nextFloat() * 3f
            Action.LOOK_AT_PLAYER -> 2f + Random.nextFloat() * 1.5f
            Action.STAFF_FIDDLE -> 2.6f + Random.nextFloat() * 1.4f
            Action.MINI_MAGIC -> 2.8f + Random.nextFloat() * 1.4f
            Action.LAUGH -> 1.6f + Random.nextFloat() * 0.8f
            Action.ARM_WAVE -> 1.8f + Random.nextFloat() * 1f
            Action.LOOK_AROUND -> 2.8f + Random.nextFloat() * 1.4f
            Action.CELEBRATE -> 1.4f + Random.nextFloat() * 0.4f
            else -> 2f
        }
        pickAction(next, d)
        actionSound(next, spontaneous = true)
    }

    private fun pickAction(a: Action, duration: Float) {
        if (a != action) lastAction = action
        action = a
        actionT = 0f
        actionDuration = duration
    }

    private fun updateCasting(dt: Float) {
        castT += dt
        if (!spellSoundDone && castT >= REACT_END) {
            spellSoundDone = true
            sfx(WizardSfx.SPELL)
        }
        if (!orbLaunched && castT >= LAUNCH_AT) {
            orbLaunched = true
            orbStartX = tipScreenX
            orbStartY = tipScreenY
            orbX = orbStartX; orbY = orbStartY
            trailCount = 0
            burst(tipScreenX, tipScreenY, 18, 8f * scale)
        }
        if (orbLaunched && castT < IMPACT_AT) {
            val p = ((castT - LAUNCH_AT) / (IMPACT_AT - LAUNCH_AT)).coerceIn(0f, 1f)
            val e = p * p * (3f - 2f * p)
            val cx = (orbStartX + spellTargetX) * 0.5f
            val cy = minOf(orbStartY, spellTargetY) - 220f * scale
            val a = 1f - e
            orbX = a * a * orbStartX + 2f * a * e * cx + e * e * spellTargetX
            orbY = a * a * orbStartY + 2f * a * e * cy + e * e * spellTargetY
            for (i in trailX.size - 1 downTo 1) { trailX[i] = trailX[i - 1]; trailY[i] = trailY[i - 1] }
            trailX[0] = orbX; trailY[0] = orbY
            if (trailCount < trailX.size) trailCount++
            if (Random.nextInt(2) == 0) burst(orbX, orbY, 1, 3f * scale)
        }
        if (onSpellComplete != null && castT >= IMPACT_AT) {
            impactT = 0f
            impactX = spellTargetX
            impactY = spellTargetY
            impactLabel = spellLabel
            impactColor = spellCol
            burst(impactX, impactY, 40, 12f * scale)
            val cb = onSpellComplete
            onSpellComplete = null
            currentCards = emptyList()
            sfx(WizardSfx.GRANT)
            cb?.invoke()
        }
        if (castT >= RETURN_AT) {
            // desce com a nuvem em linha reta até a faixa de patrulha (sem voltar a um canto fixo)
            patrolTarget = x.coerceIn(homeX - roomLeft, homeX + roomRight)
            patrolPause = 1.2f
            phase = Phase.RETURNING
            t = 0f
            if (hostileCast) pickAction(Action.TAUNT, 2.2f) else pickAction(Action.FLOAT, 3f)
        }
    }

    private fun updateMovement(dt: Float) {
        var tx: Float
        var ty: Float
        val ts: Float
        when (phase) {
            Phase.PRESENTING, Phase.CASTING -> {
                tx = stageX; ty = stageY; ts = stageScale
                ty += sin(clock * 1.6f) * 6f * scale
            }
            else -> {
                val lo = homeX - roomLeft
                val hi = homeX + roomRight
                if (!patrolInit) { patrolInit = true; patrolTarget = x.coerceIn(lo, hi) }
                patrolTarget = patrolTarget.coerceIn(lo, hi)
                tx = if (phase == Phase.RETURNING) patrolTarget else x
                ty = homeY; ts = homeScale
                if (phase == Phase.MASCOT) {
                    updatePatrol(dt, lo, hi)
                    // flutuação vertical (duas ondas defasadas) + sobe um pouco enquanto viaja
                    val travel = (abs(vx) / (PATROL_SPEED * homeScale)).coerceIn(0f, 1f)
                    ty += (sin(clock * 1.3f) * 7f + sin(clock * 0.53f + 0.7f) * 5f - travel * 12f) * homeScale
                }
            }
        }
        val k = if (phase == Phase.RETURNING) 9f else 14f
        val c = 2f * kotlin.math.sqrt(k)
        if (phase != Phase.MASCOT) {
            vx += ((tx - x) * k - vx * c) * dt
            x += vx * dt
        }
        vy += ((ty - y) * k - vy * c) * dt
        y += vy * dt
        scale += (ts - scale) * (1f - exp(-4f * dt))

        // chapéu com atraso (movimento secundário)
        val hatTarget = (-vx / scale * 0.012f).coerceIn(-14f, 14f) + sin(clock * 1.7f) * 2.2f
        hatVel += ((hatTarget - hatSway) * 60f - hatVel * 9f) * dt
        hatSway += hatVel * dt
        cloudSquash = (vy / scale * 0.0007f).coerceIn(-0.12f, 0.12f)
    }

    /**
     * Patrulha do mascote: escolhe destinos variados na faixa [lo, hi], acelera e desacelera
     * suavemente (velocidade desejada limitada + aproximação exponencial), faz pausas e muda de
     * direção perto dos limites. Algumas ações (sentar, magia...) desaceleram até parar.
     */
    private fun updatePatrol(dt: Float, lo: Float, hi: Float) {
        val factor = when (action) {
            Action.FLOAT, Action.LOOK_AROUND, Action.ARM_WAVE -> 1f
            Action.DRIFT -> 1.35f
            Action.LIE_DOWN -> 0.35f      // descansa enquanto a nuvem vaga devagar
            Action.SIT -> 0.45f
            Action.CELEBRATE, Action.SURPRISED, Action.SAD -> 0.2f
            else -> 0f                    // para para fazer a ação (cajado, magia, risada...)
        }
        if (abs(patrolTarget - x) < 8f * homeScale) {
            patrolPause -= dt
            if (patrolPause <= 0f) choosePatrolTarget(lo, hi)
        }
        // fora da faixa (ex.: mudou de tela): realoca com mais pressa, ainda suave
        val outside = x < lo - 6f * homeScale || x > hi + 6f * homeScale
        val maxV = PATROL_SPEED * homeScale * (if (outside) 2.6f else patrolSpeed * factor)
        val desired = ((patrolTarget - x) * 1.6f).coerceIn(-maxV, maxV)
        vx += (desired - vx) * (1f - exp(-2.6f * dt))
        x += vx * dt
    }

    private fun choosePatrolTarget(lo: Float, hi: Float) {
        val range = hi - lo
        if (range < 20f * homeScale) {
            patrolTarget = (lo + hi) / 2f
            patrolPause = 2f
            return
        }
        var nt = if (Random.nextFloat() < 0.6f) {
            // vai para o lado oposto (trecho longo)
            if (x - lo > hi - x) lo + Random.nextFloat() * 0.35f * range else hi - Random.nextFloat() * 0.35f * range
        } else {
            lo + Random.nextFloat() * range
        }
        if (abs(nt - x) < 0.18f * range) {
            nt = if (x < (lo + hi) / 2f) minOf(hi, x + 0.3f * range) else maxOf(lo, x - 0.3f * range)
        }
        patrolTarget = nt
        patrolPause = 0.4f + Random.nextFloat() * 2.2f
        patrolSpeed = 0.7f + Random.nextFloat() * 0.5f
        if (abs(nt - x) > 0.35f * range && Random.nextFloat() < 0.5f) sfx(WizardSfx.MOVE)
    }

    private fun updateBlink(dt: Float) {
        if (blinkT >= 0f) {
            blinkT += dt
            if (blinkT > BLINK_TIME) {
                if (doubleBlink) {
                    doubleBlink = false
                    blinkT = 0f
                } else {
                    blinkT = -1f
                }
            }
        } else {
            blinkTimer -= dt
            if (blinkTimer <= 0f) {
                blinkT = 0f
                doubleBlink = Random.nextFloat() < 0.22f
                blinkTimer = 2f + Random.nextFloat() * 3.5f
            }
        }
    }

    private fun lookAtTarget(o: Pose) {
        if (hasLookTarget) {
            val dx = lookTargetX - headScreenX
            val dy = lookTargetY - headScreenY
            val d = hypot(dx, dy).coerceAtLeast(1f)
            o.lookX = dx / d
            o.lookY = (dy / d) * 0.8f
        } else {
            o.lookX = sin(clock * 0.45f) * 0.45f
            o.lookY = sin(clock * 0.31f) * 0.2f
        }
    }

    private fun buildTargetPose() {
        val o = target
        o.neutral()
        when (phase) {
            Phase.PRESENTING -> {
                if (t < 0.7f) {
                    // subindo com a nuvem: animado, acenando
                    o.smile = 1f; o.mouthOpen = 0.35f; o.lArm = -2.1f; o.wave = 0.7f
                    o.eyeWide = 1.08f; o.brow = 0.4f; o.glow = 0.7f
                } else {
                    // apresentação: braços abertos, olhando para as cartas
                    o.lArm = -2.75f; o.rArm = -0.45f; o.staff = -1.2f
                    o.smile = 1f; o.mouthOpen = 0.3f; o.eyeWide = 1.06f; o.brow = 0.35f
                    o.lookX = 0f; o.lookY = 0.65f; o.glow = 1f
                }
            }
            Phase.CASTING -> {
                val c = castT
                when {
                    c < REACT_END && hostileCast -> {
                        // risadinha maliciosa: escolheu a maldição
                        o.laugh = 1f; o.eyeHappy = 0.7f; o.smile = 1f; o.mouthOpen = 0.6f
                        o.anger = 0.6f; o.lArm = -0.75f; o.rArm = -0.8f; o.staff = -1.1f; o.glow = 1.2f
                    }
                    c < REACT_END -> {
                        // reação positiva à escolha
                        o.bounce = 1f; o.eyeHappy = 1f; o.smile = 1f; o.mouthOpen = 0.85f
                        o.lArm = -2.3f; o.rArm = -0.8f; o.staff = -1.1f; o.glow = 0.9f; o.brow = 0.5f
                    }
                    c < LAUNCH_AT -> {
                        // gesto mágico: ergue o cajado e concentra energia
                        o.rArm = -1.3f; o.staff = -1.52f; o.lArm = -2.45f
                        o.lookX = 0.55f; o.lookY = -1f; o.brow = 0.25f; o.smile = 0.7f
                        o.glow = 1.6f; o.eyeWide = 1.1f; o.bodyDy = -6f
                        if (hostileCast) { o.anger = 0.8f; o.smile = 0.4f; o.glow = 2f }
                    }
                    c < IMPACT_AT -> {
                        // lança a energia em direção à torre
                        o.rArm = -0.25f; o.staff = -0.6f; o.lArm = 2.6f
                        o.lean = 6f; o.smile = 0.9f; o.mouthOpen = 0.4f; o.glow = 1.1f
                        val dx = orbX - headScreenX
                        val dy = orbY - headScreenY
                        val d = hypot(dx, dy).coerceAtLeast(1f)
                        o.lookX = dx / d; o.lookY = dy / d
                    }
                    else -> {
                        // comemora o poder aplicado
                        o.lArm = -2.2f; o.smile = 1f; o.eyeHappy = 0.8f; o.mouthOpen = 0.5f; o.bounce = 0.45f
                        o.lookX = 0f; o.lookY = 0.5f
                    }
                }
            }
            Phase.RETURNING -> {
                o.smile = 0.8f; o.lookX = 0f; o.lookY = 0.4f
                o.lArm = 2.2f
            }
            else -> applyAction(o)
        }

        // inclinação suave na direção do movimento (nunca giro completo)
        o.tilt += (vx / scale * 0.03f).coerceIn(-9f, 9f) + o.lean

        // piscar
        if (blinkT >= 0f && o.eyeHappy < 0.5f) {
            val b = (blinkT / BLINK_TIME).coerceIn(0f, 1f)
            o.eyeOpen *= abs(1f - 2f * b).coerceIn(0f, 1f)
        }
    }

    private fun applyAction(o: Pose) {
        // fator de entrada/saída (tempo absoluto): entra em ~0,6 s e relaxa no último ~0,7 s
        val env = smoothstep(0f, 0.6f, actionT) *
            (1f - smoothstep(actionDuration - 0.7f, actionDuration, actionT))
        when (action) {
            Action.FLOAT -> lookAtTarget(o)
            Action.DRIFT -> {
                lookAtTarget(o)
                o.lookX = (o.lookX + vx / (scale * 120f)).coerceIn(-1f, 1f)
                o.smile = 0.8f; o.mouthOpen = 0.2f * env
            }
            Action.LOOK_AROUND -> {
                // olha para um lado, depois para o outro (com a cabeça acompanhando)
                val side = if (((actionT * 0.85f).toInt() % 2) == 0) -1f else 1f
                o.lookX = side * env; o.lookY = -0.15f; o.headTilt = side * 6f * env
                o.brow = 0.35f; o.mouthO = 0.45f * env; o.smile = 0.3f
            }
            Action.LIE_DOWN -> {
                o.lie = env; o.eyeOpen = 1f - env; o.smile = 0.35f; o.zzz = env
                o.lArm = 1.7f; o.rArm = 1.35f; o.staff = -1.25f; o.glow = 0.15f
            }
            Action.SIT -> {
                o.sit = env; o.kick = env; o.smile = 0.7f
                lookAtTarget(o)
                o.lArm = 1.55f; o.rArm = 1.3f; o.staff = -1.45f
            }
            Action.LOOK_AT_PLAYER -> {
                o.lookX = 0f; o.lookY = 0.1f; o.eyeWide = 1.12f; o.headTilt = 7f * env
                o.smile = 0.9f; o.brow = 0.3f
            }
            Action.STAFF_FIDDLE -> {
                o.fiddle = env; o.lookX = 0.85f; o.lookY = -0.75f; o.brow = 0.35f
                o.mouthO = 0.35f * env; o.smile = 0.3f; o.glow = 0.9f
                o.rArm = 0.7f; o.lArm = 0.9f
            }
            Action.MINI_MAGIC -> {
                o.lArm = -2.25f; o.palmMagic = env; o.lookX = -0.75f; o.lookY = -0.7f
                o.smile = 0.95f; o.eyeWide = 1.08f; o.glow = 0.7f
            }
            Action.LAUGH -> {
                o.laugh = env; o.eyeHappy = env; o.mouthOpen = 0.85f * env; o.smile = 1f
                o.lArm = -0.75f; o.headTilt = -4f
            }
            Action.ARM_WAVE -> {
                o.wave = env; o.lArm = -2.05f; o.smile = 1f; o.mouthOpen = 0.3f; o.brow = 0.3f
                o.lookX = 0f; o.lookY = 0.15f
            }
            Action.CELEBRATE -> {
                o.bounce = 1f; o.lArm = -2.3f; o.rArm = -0.75f; o.staff = -1.05f
                o.eyeHappy = 1f; o.mouthOpen = 0.9f; o.smile = 1f; o.glow = 1.2f
            }
            Action.SURPRISED -> {
                o.eyeWide = 1.35f; o.brow = 1f; o.mouthO = 1f; o.smile = 0f
                o.tilt = -7f; o.bodyDy = -10f; o.lArm = 2.65f; o.rArm = 0.7f
                o.lookX = if (hasLookTarget) ((lookTargetX - headScreenX) / (200f * scale)).coerceIn(-1f, 1f) else 0f
            }
            Action.SAD -> {
                o.brow = -1f; o.eyeOpen = 0.62f; o.smile = -0.65f; o.hatDroop = 1f
                o.bodyDy = 6f; o.tilt = 3f; o.lArm = 1.75f; o.rArm = 1.3f; o.lookY = 0.7f; o.glow = 0.1f
            }
            Action.ANGRY -> {
                // braços cruzados no peito, sobrancelhas inclinadas e aura vermelha pulsando
                o.anger = env; o.smile = -0.45f; o.eyeOpen = 0.8f
                o.lArm = 0.3f; o.rArm = 2.85f; o.staff = -1.75f
                o.tilt = sin(actionT * 14f) * 1.5f * env; o.bodyDy = -3f * env; o.glow = 1.4f
                lookAtTarget(o)
            }
            Action.TAUNT -> {
                // ri e sacode o cajado na direção do rival
                o.laugh = env; o.eyeHappy = env; o.mouthOpen = 0.8f * env; o.smile = 1f
                o.fiddle = env; o.rArm = -0.5f; o.staff = -0.75f + sin(actionT * 10f) * 0.25f * env
                o.lArm = -0.75f; o.headTilt = -5f; o.glow = 1.1f; o.anger = 0.25f * env
                lookAtTarget(o)
            }
        }
    }

    private fun computeGeometry() {
        val ps = pose
        bob = sin(clock * 2.2f) * 7f
        jump = abs(sin(clock * 8.5f)) * 26f * ps.bounce + abs(sin(clock * 15f)) * 6f * ps.laugh
        if (ps.lie > 0.3f) bob *= 1f - ps.lie

        lArmAng = ps.lArm + sin(clock * 9f) * 0.38f * ps.wave + sin(clock * 1.3f) * 0.04f
        rArmAng = ps.rArm + sin(clock * 5f + 1f) * 0.22f * ps.fiddle + sin(clock * 1.1f) * 0.03f
        staffAng = ps.staff + sin(clock * 5f) * 0.32f * ps.fiddle + sin(clock * 1.4f) * 0.025f

        lHandX = -62f + cos(lArmAng) * ARM_LEN
        lHandY = -138f + sin(lArmAng) * ARM_LEN
        rHandX = 62f + cos(rArmAng) * ARM_LEN
        rHandY = -138f + sin(rArmAng) * ARM_LEN
        val sx = cos(staffAng)
        val sy = sin(staffAng)
        tipX = rHandX + sx * 150f
        tipY = rHandY + sy * 150f
        staffBotX = rHandX - sx * 78f
        staffBotY = rHandY - sy * 78f

        // matriz do corpo (mesma usada no desenho) → posições na tela
        bodyMatrix.reset()
        bodyMatrix.setTranslate(x, y)
        bodyMatrix.preScale(scale, scale)
        bodyMatrix.preTranslate(0f, bob + ps.bodyDy + 34f * ps.sit - jump)
        bodyMatrix.preTranslate(100f * ps.lie, -48f * ps.lie)
        bodyMatrix.preRotate(-80f * ps.lie + ps.tilt, 0f, -10f)

        mapPts[0] = tipX; mapPts[1] = tipY
        bodyMatrix.mapPoints(mapPts)
        tipScreenX = mapPts[0]; tipScreenY = mapPts[1]
        mapPts[0] = lHandX; mapPts[1] = lHandY - 26f
        bodyMatrix.mapPoints(mapPts)
        palmScreenX = mapPts[0]; palmScreenY = mapPts[1]
        mapPts[0] = 0f; mapPts[1] = -209f
        bodyMatrix.mapPoints(mapPts)
        headScreenX = mapPts[0]; headScreenY = mapPts[1]
    }

    private fun updateEmitters() {
        val colors = sparkColors()
        if (phase == Phase.MASCOT && Random.nextInt(18) == 0) {
            emit(tipScreenX, tipScreenY, colors, 2.5f)
        }
        if (pose.palmMagic > 0.5f && Random.nextInt(4) == 0) {
            emit(palmScreenX + (Random.nextFloat() - 0.5f) * 30f * scale, palmScreenY, colors, 2.2f)
        }
        if (phase == Phase.CASTING && castT in REACT_END..LAUNCH_AT && Random.nextInt(2) == 0) {
            // energia convergindo para a ponta do cajado
            val a = Random.nextFloat() * 2f * PI.toFloat()
            val r = 90f * scale
            spawn(tipScreenX + cos(a) * r, tipScreenY + sin(a) * r, -cos(a) * 3.2f * scale, -sin(a) * 3.2f * scale, colors)
        }
        if ((phase == Phase.PRESENTING || phase == Phase.RETURNING) && Random.nextInt(3) == 0) {
            // rastro de nuvem/brilho enquanto viaja
            val speed = hypot(vx, vy)
            if (speed > 60f * scale) emit(x + (Random.nextFloat() - 0.5f) * 160f * scale, y + 30f * scale, colors, 1.5f)
        }
    }

    private fun emit(cx: Float, cy: Float, colors: IntArray, speed: Float) {
        val a = Random.nextFloat() * 2f * PI.toFloat()
        spawn(cx, cy, cos(a) * speed * 0.5f * scale, -speed * scale * (0.5f + Random.nextFloat() * 0.5f), colors)
    }

    private fun spawn(cx: Float, cy: Float, vx0: Float, vy0: Float, colors: IntArray) {
        for (i in 0 until pCount) {
            if (plife[i] > 0f) continue
            px[i] = cx; py[i] = cy; pvx[i] = vx0; pvy[i] = vy0
            plife[i] = 0.6f + Random.nextFloat() * 0.4f
            psize[i] = (6f + Random.nextFloat() * 9f) * scale
            pcol[i] = colors[Random.nextInt(colors.size)]
            return
        }
    }

    private fun burst(cx: Float, cy: Float, count: Int, speed: Float) {
        var spawned = 0
        val colors = sparkColors()
        for (i in 0 until pCount) {
            if (spawned >= count) break
            if (plife[i] > 0f) continue
            val a = Random.nextFloat() * (2f * PI.toFloat())
            val v = speed * (0.35f + Random.nextFloat() * 0.65f)
            px[i] = cx; py[i] = cy
            pvx[i] = cos(a) * v
            pvy[i] = sin(a) * v - speed * 0.15f
            plife[i] = 0.7f + Random.nextFloat() * 0.3f
            psize[i] = (7f + Random.nextFloat() * 13f) * scale
            pcol[i] = colors[Random.nextInt(colors.size)]
            spawned++
        }
    }

    private fun updateParticles() {
        for (i in 0 until pCount) {
            if (plife[i] <= 0f) continue
            px[i] += pvx[i]
            py[i] += pvy[i]
            pvx[i] *= 0.96f
            pvy[i] = pvy[i] * 0.96f + 0.04f * scale
            plife[i] -= 0.016f
        }
    }

    // ================================================================ desenho

    fun draw(canvas: Canvas) {
        if (phase != Phase.HIDDEN && placed) {
            drawGatherCircle(canvas)
            drawCharacter(canvas)
        }
        drawOrb(canvas)
        drawImpact(canvas)
        drawParticles(canvas)
    }

    private fun drawCharacter(canvas: Canvas) {
        val ps = pose
        val p = pal()

        canvas.save()
        canvas.translate(x, y)
        canvas.scale(scale, scale)

        // nuvem: camada de trás + brilho inferior
        canvas.save()
        canvas.translate(0f, bob * 0.55f)
        canvas.scale(1f + 0.45f * ps.lie - cloudSquash, 1f + cloudSquash)
        drawCloudBack(canvas, p)
        canvas.restore()

        // aura de raiva (modo 1v1)
        if (ps.anger > 0.05f) {
            val pulseA = 0.7f + 0.3f * sin(clock * 9f)
            softGlow(canvas, 0f, -150f, 230f + 30f * pulseA, 0xFFFF3355.toInt(), (170f * ps.anger * pulseA).toInt().coerceIn(0, 255))
        }

        // personagem
        canvas.save()
        canvas.concat(localBodyMatrix())
        drawBody(canvas, p)
        canvas.restore()

        // frente da nuvem (o mago fica "aninhado") + pés quando sentado
        canvas.save()
        canvas.translate(0f, bob * 0.55f)
        canvas.scale(1f + 0.45f * ps.lie - cloudSquash, 1f + cloudSquash)
        drawCloudFront(canvas)
        canvas.restore()
        if (ps.sit > 0.25f) {
            canvas.save()
            canvas.concat(localBodyMatrix())
            drawDanglingFeet(canvas, smoothstep(0.25f, 0.7f, ps.sit))
            canvas.restore()
        }

        if (ps.zzz > 0.05f) drawZzz(canvas, ps.zzz)
        drawOrbitSparkles(canvas, p)
        canvas.restore()
    }

    private val localMatrix = Matrix()
    private fun localBodyMatrix(): Matrix {
        val ps = pose
        localMatrix.reset()
        localMatrix.setTranslate(0f, bob + ps.bodyDy + 34f * ps.sit - jump)
        localMatrix.preTranslate(100f * ps.lie, -48f * ps.lie)
        localMatrix.preRotate(-80f * ps.lie + ps.tilt, 0f, -10f)
        return localMatrix
    }

    // ---------------------------------------------------------------- nuvem

    private fun drawCloudBack(canvas: Canvas, p: Palette) {
        // halo mágico sob a nuvem
        val pulse = 0.75f + 0.25f * sin(clock * 2.4f)
        fill.shader = null
        canvas.save()
        canvas.scale(1f, 0.38f)
        softGlow(canvas, 0f, 120f, 170f, p.glow, (120 * pulse).toInt())
        softGlow(canvas, 0f, 120f, 120f, 0xFF7BE8FF.toInt(), (90 * pulse).toInt())
        canvas.restore()

        // massa de trás (mais escura = profundidade)
        fill.shader = cloudBackShader
        canvas.drawCircle(-96f, 14f, 26f, fill)
        canvas.drawCircle(-66f, -2f, 36f, fill)
        canvas.drawCircle(-22f, -16f, 42f, fill)
        canvas.drawCircle(28f, -20f, 46f, fill)
        canvas.drawCircle(74f, -4f, 36f, fill)
        canvas.drawCircle(104f, 14f, 24f, fill)
        rect.set(-122f, -4f, 122f, 50f)
        canvas.drawOval(rect, fill)
        fill.shader = null
        // luz de borda no topo da massa de trás
        stroke.shader = null
        stroke.color = 0x88FFFFFF.toInt()
        stroke.strokeWidth = 3.5f
        rect.set(-64f, -58f, 20f, 26f)
        canvas.drawArc(rect, 205f, 80f, false, stroke)
        rect.set(-18f, -66f, 74f, 26f)
        canvas.drawArc(rect, 215f, 85f, false, stroke)

        // fiapos que flutuam independentes
        for (i in 0 until 2) {
            val side = if (i == 0) -1f else 1f
            val wob = sin(clock * 1.8f + i * 2f) * 5f
            fill.color = 0xB3E9DDFF.toInt()
            rect.set(side * 112f - 24f + wob, 24f + wob * 0.4f, side * 112f + 24f + wob, 40f + wob * 0.4f)
            canvas.drawOval(rect, fill)
        }
    }

    private fun drawCloudFront(canvas: Canvas) {
        fill.shader = cloudTopShader
        canvas.drawCircle(-98f, 24f, 22f, fill)
        canvas.drawCircle(-66f, 28f, 30f, fill)
        canvas.drawCircle(-22f, 34f, 34f, fill)
        canvas.drawCircle(24f, 33f, 33f, fill)
        canvas.drawCircle(66f, 28f, 29f, fill)
        canvas.drawCircle(100f, 22f, 21f, fill)
        fill.shader = null

        // sombra inferior lilás + borda de luz ciano/magenta
        fill.color = 0x449468E8
        rect.set(-112f, 36f, 112f, 62f)
        canvas.drawOval(rect, fill)
        stroke.shader = null
        stroke.color = 0x66FFFFFF
        stroke.strokeWidth = 4f
        rect.set(-62f, -6f, -22f, 30f)
        canvas.drawArc(rect, 200f, 90f, false, stroke)
        rect.set(-14f, -2f, 30f, 36f)
        canvas.drawArc(rect, 200f, 90f, false, stroke)
        stroke.color = 0x55F15BB5
        stroke.strokeWidth = 3f
        rect.set(-112f, 10f, 112f, 62f)
        canvas.drawArc(rect, 20f, 140f, false, stroke)

        // brilhinhos na nuvem
        for (i in 0 until 3) {
            val tw = 0.5f + 0.5f * sin(clock * 3.3f + i * 2.1f)
            fill.color = withAlpha(0xFFFFFFFF.toInt(), (230 * tw).toInt())
            drawSparkle(canvas, -70f + i * 70f + sin(clock + i) * 6f, 18f + (i % 2) * 14f, 5f + 4f * tw)
        }
    }

    // ---------------------------------------------------------------- corpo

    private fun drawBody(canvas: Canvas, p: Palette) {
        val ps = pose
        val gold = 0xFFF6C445.toInt()
        val goldDark = 0xFFC98A1E.toInt()

        // pernas (encolhem quando sentado)
        val legK = 1f - 0.75f * ps.sit
        for (side in intArrayOf(-1, 1)) {
            val cx = side * 30f
            val top = -54f
            val len = 40f * legK
            val n = 5
            for (i in 0 until n) {
                fill.color = if (i % 2 == 0) 0xFF5E8C61.toInt() else 0xFFE8C547.toInt()
                val y0 = top + i * len / n
                canvas.drawRect(cx - 11f, y0, cx + 11f, y0 + len / n + 0.5f, fill)
            }
            if (ps.sit < 0.6f) drawShoe(canvas, cx, top + len + 6f, side.toFloat(), 1f - smoothstep(0.3f, 0.6f, ps.sit))
        }

        // gola traseira
        fill.color = p.dark
        rect.set(-86f, -186f, 86f, -130f)
        canvas.drawOval(rect, fill)

        // capa / túnica com degradê
        path.reset()
        path.moveTo(-58f, -152f)
        path.lineTo(58f, -152f)
        path.quadTo(100f, -90f, 116f, -34f)
        path.quadTo(0f, -8f, -116f, -34f)
        path.quadTo(-100f, -90f, -58f, -152f)
        path.close()
        shaded.shader = p.robe
        canvas.drawPath(path, shaded)
        shaded.shader = null
        // lado na sombra
        path.reset()
        path.moveTo(24f, -152f)
        path.lineTo(58f, -152f)
        path.quadTo(100f, -90f, 116f, -34f)
        path.quadTo(76f, -22f, 34f, -17f)
        path.close()
        fill.color = p.shadow
        canvas.drawPath(path, fill)
        // dobras do tecido
        stroke.color = withAlpha(p.dark, 110)
        stroke.strokeWidth = 3f
        path.reset(); path.moveTo(-40f, -110f); path.quadTo(-58f, -70f, -64f, -28f); canvas.drawPath(path, stroke)
        path.reset(); path.moveTo(44f, -106f); path.quadTo(62f, -70f, 70f, -24f); canvas.drawPath(path, stroke)
        // brilho na borda esquerda
        stroke.color = withAlpha(p.light, 150)
        stroke.strokeWidth = 4f
        path.reset(); path.moveTo(-60f, -146f); path.quadTo(-96f, -92f, -108f, -42f); canvas.drawPath(path, stroke)

        // barra dourada (bainha) com pontinhos
        stroke.color = gold
        stroke.strokeWidth = 7f
        path.reset(); path.moveTo(-114f, -34f); path.quadTo(0f, -8f, 114f, -34f); canvas.drawPath(path, stroke)
        fill.color = 0xFFFFF1B8.toInt()
        for (i in 0 until 7) {
            val tt = (i + 0.5f) / 7f
            val a = 1f - tt
            val bx = a * a * -114f + 2f * a * tt * 0f + tt * tt * 114f
            val by = a * a * -34f + 2f * a * tt * -8f + tt * tt * -34f
            canvas.drawCircle(bx, by, 2.6f, fill)
        }

        // camisa listrada + cinto
        for (i in 0 until 6) {
            fill.color = if (i % 2 == 0) 0xFF2E8B8E.toInt() else 0xFFE98B3A.toInt()
            canvas.drawRect(-17f, -152f + i * 15f, 17f, -137f + i * 15f, fill)
        }
        fill.color = 0xFF4A2A1C.toInt()
        canvas.drawRect(-19f, -100f, 19f, -88f, fill)
        fill.color = gold
        rect.set(-7f, -102f, 7f, -86f)
        canvas.drawRoundRect(rect, 3f, 3f, fill)
        fill.color = 0xFF4A2A1C.toInt()
        rect.set(-3.5f, -98f, 3.5f, -90f)
        canvas.drawRect(rect, fill)

        // broche com gema
        fill.color = goldDark
        canvas.drawCircle(0f, -152f, 10f, fill)
        fill.color = gold
        canvas.drawCircle(0f, -153f, 8f, fill)
        fill.color = p.glow
        canvas.drawCircle(0f, -153f, 4.5f, fill)
        fill.color = Color.WHITE
        canvas.drawCircle(-1.5f, -154.5f, 1.6f, fill)

        // estrelas e lua na capa
        fill.color = gold
        drawStar(canvas, -72f, -100f, 13f, -0.2f + sin(clock * 1.5f) * 0.05f)
        drawStar(canvas, 74f, -82f, 11f, 0.3f)
        drawStar(canvas, -44f, -54f, 9f, 0.1f)
        drawStar(canvas, 60f, -48f, 11f, -0.3f)
        drawStar(canvas, -92f, -60f, 6f, 0.2f)
        drawMoon(canvas, 88f, -118f, 9f, gold)

        // braço esquerdo por cima da capa
        drawArm(canvas, -62f, -138f, lHandX, lHandY, p)

        // cajado atrás da mão direita, braço direito por cima
        drawStaff(canvas, p)
        drawArm(canvas, 62f, -138f, rHandX, rHandY, p)

        // magia na palma esquerda
        if (ps.palmMagic > 0.02f) drawPalmMagic(canvas, p, ps.palmMagic)

        drawHead(canvas, p)
    }

    private fun drawShoe(canvas: Canvas, cx: Float, cy: Float, side: Float, a: Float) {
        if (a <= 0.01f) return
        val al = (255 * a).toInt()
        fill.color = withAlpha(0xFF3D5A40.toInt(), al)
        rect.set(cx - 24f, cy - 13f, cx + 24f, cy + 11f)
        canvas.drawOval(rect, fill)
        // bico enrolado
        stroke.color = withAlpha(0xFF3D5A40.toInt(), al)
        stroke.strokeWidth = 7f
        rect.set(cx + side * 16f - 9f, cy - 20f, cx + side * 16f + 9f, cy - 2f)
        canvas.drawArc(rect, if (side > 0) 90f else -90f, if (side > 0) -200f else 200f, false, stroke)
        fill.color = withAlpha(0xFF6E9C70.toInt(), (al * 0.8f).toInt())
        rect.set(cx - 16f, cy - 11f, cx + 6f, cy - 4f)
        canvas.drawOval(rect, fill)
        fill.color = withAlpha(0xFFF6C445.toInt(), al)
        canvas.drawCircle(cx - side * 2f, cy - 2f, 3.5f, fill)
    }

    private fun drawDanglingFeet(canvas: Canvas, a: Float) {
        val kick = pose.kick
        for (side in intArrayOf(-1, 1)) {
            val swing = sin(clock * 3.4f + side * 1.6f) * 7f * kick
            val cx = side * 32f
            val cy = 2f + swing
            val al = (255 * a).toInt()
            // meias saindo da barra da túnica e pendendo na frente da nuvem
            for (i in 0 until 4) {
                fill.color = withAlpha(if (i % 2 == 0) 0xFF5E8C61.toInt() else 0xFFE8C547.toInt(), al)
                canvas.drawRect(cx - 10f, cy - 34f + i * 8f, cx + 10f, cy - 26f + i * 8f, fill)
            }
            drawShoe(canvas, cx, cy + 2f, side.toFloat(), a)
        }
    }

    private fun drawArm(canvas: Canvas, sx: Float, sy: Float, hx: Float, hy: Float, p: Palette) {
        // manga em forma de sino
        val dx = hx - sx
        val dy = hy - sy
        val len = hypot(dx, dy).coerceAtLeast(1f)
        val nx = -dy / len
        val ny = dx / len
        val cuffX = sx + dx * 0.82f
        val cuffY = sy + dy * 0.82f
        path.reset()
        path.moveTo(sx + nx * 15f, sy + ny * 15f)
        path.lineTo(cuffX + nx * 19f, cuffY + ny * 19f)
        path.lineTo(cuffX - nx * 19f, cuffY - ny * 19f)
        path.lineTo(sx - nx * 15f, sy - ny * 15f)
        path.close()
        fill.color = p.main
        canvas.drawPath(path, fill)
        fill.color = p.shadow
        path.reset()
        path.moveTo(sx, sy)
        path.lineTo(cuffX, cuffY)
        path.lineTo(cuffX - nx * 19f, cuffY - ny * 19f)
        path.lineTo(sx - nx * 15f, sy - ny * 15f)
        path.close()
        canvas.drawPath(path, fill)
        fill.color = p.main
        canvas.drawCircle(sx, sy, 15f, fill)
        // punho dourado
        stroke.color = 0xFFF6C445.toInt()
        stroke.strokeWidth = 5f
        canvas.drawLine(cuffX + nx * 19f, cuffY + ny * 19f, cuffX - nx * 19f, cuffY - ny * 19f, stroke)
        // mão
        fill.color = 0xFFFFD9BF.toInt()
        canvas.drawCircle(hx, hy, 12.5f, fill)
        fill.color = 0x33C9805A
        canvas.drawCircle(hx + 3f, hy + 3f, 8f, fill)
    }

    private fun drawStaff(canvas: Canvas, p: Palette) {
        val ps = pose
        val ang = staffAng
        val deg = Math.toDegrees(ang.toDouble()).toFloat() + 90f
        val len = hypot(tipX - staffBotX, tipY - staffBotY)

        // haste de madeira (desenhada em pé e girada para o ângulo do cajado)
        canvas.save()
        canvas.translate(staffBotX, staffBotY)
        canvas.rotate(deg)
        fill.shader = woodShader
        rect.set(-6f, -len, 6f, 0f)
        canvas.drawRoundRect(rect, 6f, 6f, fill)
        fill.shader = null
        // ranhuras em espiral
        stroke.color = 0x885A3219.toInt()
        stroke.strokeWidth = 2.5f
        var gy = -30f
        while (gy > -len + 40f) {
            canvas.drawLine(-5f, gy, 5f, gy - 9f, stroke)
            gy -= 26f
        }
        // anéis dourados
        fill.color = 0xFFF6C445.toInt()
        rect.set(-8f, -len + 30f, 8f, -len + 38f); canvas.drawRoundRect(rect, 3f, 3f, fill)
        rect.set(-7.5f, -16f, 7.5f, -10f); canvas.drawRoundRect(rect, 3f, 3f, fill)
        // gancho de madeira segurando o cristal
        stroke.color = 0xFF7A4B2A.toInt()
        stroke.strokeWidth = 7f
        rect.set(-17f, -len - 8f, 17f, -len + 26f)
        canvas.drawArc(rect, 120f, 300f, false, stroke)
        canvas.restore()

        // brilho do cristal
        val pulse = 0.75f + 0.25f * sin(clock * 4.2f)
        val g = ps.glow.coerceAtLeast(0f)
        softGlow(canvas, tipX, tipY, 44f + 22f * g, p.glow, (150f * g * pulse).toInt())
        softGlow(canvas, tipX, tipY, 22f + 8f * g, 0xFFFFFFFF.toInt(), (170f * g * pulse).toInt())

        // cristal (losango) com faceta clara
        canvas.save()
        canvas.translate(tipX, tipY)
        canvas.rotate(deg)
        path.reset()
        path.moveTo(0f, -21f); path.lineTo(11f, 0f); path.lineTo(0f, 15f); path.lineTo(-11f, 0f); path.close()
        fill.color = 0xFF7BE8FF.toInt()
        canvas.drawPath(path, fill)
        path.reset()
        path.moveTo(0f, -21f); path.lineTo(-11f, 0f); path.lineTo(0f, 2f); path.close()
        fill.color = 0xCCFFFFFF.toInt()
        canvas.drawPath(path, fill)
        path.reset()
        path.moveTo(0f, 2f); path.lineTo(11f, 0f); path.lineTo(0f, 15f); path.close()
        fill.color = 0xFF3FA2E5.toInt()
        canvas.drawPath(path, fill)
        canvas.restore()
        fill.color = withAlpha(0xFFFFFFFF.toInt(), (200 * pulse).toInt())
        drawSparkle(canvas, tipX + 8f, tipY - 12f, 6f + 4f * sin(clock * 7f))
    }

    private fun drawPalmMagic(canvas: Canvas, p: Palette, a: Float) {
        val cx = lHandX
        val cy = lHandY - 30f + sin(clock * 3f) * 5f
        softGlow(canvas, cx, cy, 40f * a, p.glow, (200 * a).toInt())
        softGlow(canvas, cx, cy, 16f * a, 0xFFFFFFFF.toInt(), (255 * a).toInt())
        for (i in 0 until 3) {
            val ang = clock * 4f + i * 2.094f
            fill.color = withAlpha(if (i == 1) 0xFFF15BB5.toInt() else 0xFF7BE8FF.toInt(), (230 * a).toInt())
            drawSparkle(canvas, cx + cos(ang) * 22f, cy + sin(ang) * 10f, 6f * a)
        }
    }

    private fun drawHead(canvas: Canvas, p: Palette) {
        val ps = pose
        val shake = sin(clock * 22f) * 2.2f * ps.laugh
        canvas.save()
        canvas.rotate(ps.headTilt + shake, 0f, -160f)

        // orelhas
        fill.color = 0xFFFFD9BF.toInt()
        canvas.drawCircle(-71f, -206f, 12f, fill)
        canvas.drawCircle(71f, -206f, 12f, fill)
        fill.color = 0x55E98A7A
        canvas.drawCircle(-72f, -206f, 6f, fill)
        canvas.drawCircle(72f, -206f, 6f, fill)

        // rosto
        shaded.shader = faceShader
        rect.set(-72f, -276f, 72f, -142f)
        canvas.drawOval(rect, shaded)
        shaded.shader = null
        // sombra do chapéu sobre a testa
        fill.color = 0x22000000
        rect.set(-66f, -262f, 66f, -226f)
        canvas.drawOval(rect, fill)

        // cabelo / franja com reflexo
        fill.color = 0xFF4B2A27.toInt()
        path.reset()
        path.moveTo(-72f, -256f)
        path.lineTo(72f, -256f)
        path.lineTo(70f, -232f)
        path.quadTo(46f, -218f, 30f, -230f)
        path.quadTo(14f, -214f, 0f, -236f)
        path.quadTo(-18f, -214f, -34f, -230f)
        path.quadTo(-50f, -218f, -70f, -232f)
        path.close()
        canvas.drawPath(path, fill)
        path.reset()
        path.moveTo(-72f, -250f); path.lineTo(-73f, -200f); path.quadTo(-62f, -212f, -58f, -238f); path.close()
        canvas.drawPath(path, fill)
        path.reset()
        path.moveTo(72f, -250f); path.lineTo(73f, -200f); path.quadTo(62f, -212f, 58f, -238f); path.close()
        canvas.drawPath(path, fill)
        stroke.color = 0x88A0664F.toInt()
        stroke.strokeWidth = 3f
        path.reset(); path.moveTo(-46f, -249f); path.quadTo(-38f, -240f, -40f, -232f); canvas.drawPath(path, stroke)

        // bochechas
        for (side in intArrayOf(-1, 1)) {
            canvas.save()
            canvas.translate(side * 46f, -188f)
            canvas.scale(19f, 15f)
            shaded.shader = blushShader
            canvas.drawCircle(0f, 0f, 1f, shaded)
            shaded.shader = null
            canvas.restore()
        }

        drawEyes(canvas)

        // nariz
        fill.color = 0xFFF2A08E.toInt()
        rect.set(-5f, -199f, 5f, -190f)
        canvas.drawOval(rect, fill)
        fill.color = 0x88FFFFFF.toInt()
        canvas.drawCircle(-1.5f, -197f, 1.6f, fill)

        drawMouth(canvas)

        canvas.restore()

        // chapéu (segue a cabeça, com balanço secundário)
        canvas.save()
        canvas.rotate(ps.headTilt + shake * 0.6f + hatSway * 0.35f, 0f, -240f)
        drawHat(canvas, p)
        canvas.restore()
    }

    private fun drawEyes(canvas: Canvas) {
        val ps = pose
        val lx = ps.lookX.coerceIn(-1f, 1f) * 4.5f
        val ly = ps.lookY.coerceIn(-1f, 1f) * 3.5f
        val wide = ps.eyeWide
        val open = ps.eyeOpen.coerceIn(0f, 1f)
        val happy = ps.eyeHappy.coerceIn(0f, 1f)

        for (side in intArrayOf(-1, 1)) {
            val ex = side * 26f
            val ey = -207f
            if (happy > 0.5f) {
                // olhos sorrindo (^ ^)
                stroke.color = 0xFF1E1A22.toInt()
                stroke.strokeWidth = 5f
                path.reset()
                path.moveTo(ex - 9f, ey + 3f)
                path.quadTo(ex, ey - 11f, ex + 9f, ey + 3f)
                canvas.drawPath(path, stroke)
            } else if (open < 0.18f) {
                // fechado (piscando / dormindo)
                stroke.color = 0xFF1E1A22.toInt()
                stroke.strokeWidth = 4f
                path.reset()
                path.moveTo(ex - 9f, ey)
                path.quadTo(ex, ey + 6f, ex + 9f, ey)
                canvas.drawPath(path, stroke)
            } else {
                val rx = 7.5f * wide
                val ry = 10f * wide * open
                fill.color = 0xFF1E1A22.toInt()
                rect.set(ex + lx - rx, ey + ly - ry, ex + lx + rx, ey + ly + ry)
                canvas.drawOval(rect, fill)
                // íris sutil + brilhos
                fill.color = 0xFF3B2A4F.toInt()
                rect.set(ex + lx - rx * 0.6f, ey + ly, ex + lx + rx * 0.6f, ey + ly + ry * 0.8f)
                canvas.drawOval(rect, fill)
                fill.color = Color.WHITE
                canvas.drawCircle(ex + lx + 2.6f, ey + ly - 3.6f * open, 3.2f * wide, fill)
                canvas.drawCircle(ex + lx - 2.2f, ey + ly + 3.4f * open, 1.5f, fill)
                // pálpebra superior no meio-fechado
                if (open < 0.85f) {
                    stroke.color = 0xFF1E1A22.toInt()
                    stroke.strokeWidth = 3.5f
                    canvas.drawLine(ex + lx - rx - 1f, ey + ly - ry, ex + lx + rx + 1f, ey + ly - ry, stroke)
                }
            }

            // sobrancelhas expressivas
            val b = ps.brow
            val by = ey - 19f - b.coerceAtLeast(0f) * 7f + ps.anger * 3f
            // tristeza: ponta interna sobe; raiva: ponta interna desce
            val innerUp = -b.coerceAtMost(0f) * 6f - ps.anger * 10f
            stroke.color = 0xFF4B2A27.toInt()
            stroke.strokeWidth = 4.5f
            val innerX = ex - side * 8f
            val outerX = ex + side * 9f
            path.reset()
            path.moveTo(innerX, by - innerUp + 1f)
            path.quadTo(ex, by - 4f - b.coerceAtLeast(0f) * 2f, outerX, by + 2f + innerUp * 0.4f)
            canvas.drawPath(path, stroke)
        }
    }

    private fun drawMouth(canvas: Canvas) {
        val ps = pose
        val my = -178f
        if (ps.mouthO > 0.4f) {
            val k = ps.mouthO
            fill.color = 0xFF5A1E2A.toInt()
            rect.set(-6f * k, my - 7f * k, 6f * k, my + 8f * k)
            canvas.drawOval(rect, fill)
            fill.color = 0xFFFF8FA0.toInt()
            rect.set(-3.5f * k, my + 1f * k, 3.5f * k, my + 6.5f * k)
            canvas.drawOval(rect, fill)
            return
        }
        val open = ps.mouthOpen + abs(sin(clock * 16f)) * 0.25f * ps.laugh
        if (open > 0.15f) {
            val w = 14f + 2f * ps.smile
            val d = 6f + 12f * open
            path.reset()
            path.moveTo(-w, my - 3f)
            path.quadTo(0f, my + 1f, w, my - 3f)
            path.quadTo(0f, my + d * 1.6f, -w, my - 3f)
            path.close()
            fill.color = 0xFF5A1E2A.toInt()
            canvas.drawPath(path, fill)
            fill.color = 0xFFFF8FA0.toInt()
            rect.set(-w * 0.55f, my + d * 0.35f, w * 0.55f, my + d * 0.85f)
            canvas.drawOval(rect, fill)
            fill.color = Color.WHITE
            rect.set(-w * 0.6f, my - 2.5f, w * 0.6f, my + 1.5f)
            canvas.drawRoundRect(rect, 2f, 2f, fill)
        } else {
            val s = ps.smile
            stroke.color = 0xFF7A3B33.toInt()
            stroke.strokeWidth = 3.5f
            path.reset()
            path.moveTo(-12f, my - 2f - 2f * s)
            path.quadTo(0f, my - 2f + 14f * s, 12f, my - 2f - 2f * s)
            canvas.drawPath(path, stroke)
        }
    }

    private fun drawHat(canvas: Canvas, p: Palette) {
        val ps = pose
        val gold = 0xFFF6C445.toInt()
        val bend = hatSway * 2.2f + ps.hatDroop * 46f
        val tipX = 50f + bend
        val tipY = -358f + ps.hatDroop * 52f

        // aba (atrás)
        fill.color = p.dark
        rect.set(-96f, -254f, 96f, -226f)
        canvas.drawOval(rect, fill)

        // cone curvo
        path.reset()
        path.moveTo(-74f, -242f)
        path.quadTo(-36f, -296f, tipX, tipY)
        path.quadTo(70f + bend * 0.3f, -300f, 76f, -242f)
        path.quadTo(0f, -230f, -74f, -242f)
        path.close()
        shaded.shader = p.hat
        canvas.drawPath(path, shaded)
        shaded.shader = null
        // sombra lateral
        path.reset()
        path.moveTo(tipX, tipY)
        path.quadTo(70f + bend * 0.3f, -300f, 76f, -242f)
        path.quadTo(46f, -236f, 22f, -238f)
        path.quadTo(42f + bend * 0.5f, -300f, tipX, tipY)
        path.close()
        fill.color = p.shadow
        canvas.drawPath(path, fill)
        // reflexo
        stroke.color = withAlpha(p.light, 170)
        stroke.strokeWidth = 4f
        path.reset()
        path.moveTo(-50f, -258f)
        path.quadTo(-20f, -296f, tipX - 12f, tipY + 22f)
        canvas.drawPath(path, stroke)

        // faixa dourada com fivela
        path.reset()
        path.moveTo(-74f, -258f)
        path.quadTo(0f, -246f, 74f, -258f)
        path.lineTo(76f, -244f)
        path.quadTo(0f, -232f, -76f, -244f)
        path.close()
        fill.color = gold
        canvas.drawPath(path, fill)
        fill.color = 0x33000000
        path.reset()
        path.moveTo(-76f, -248f)
        path.quadTo(0f, -236f, 76f, -248f)
        path.lineTo(76f, -244f)
        path.quadTo(0f, -232f, -76f, -244f)
        path.close()
        canvas.drawPath(path, fill)

        // aba (frente)
        fill.color = p.main
        path.reset()
        path.moveTo(-98f, -240f)
        path.quadTo(0f, -214f, 98f, -240f)
        path.quadTo(0f, -224f, -98f, -240f)
        path.close()
        canvas.drawPath(path, fill)

        // estrela grande com brilho
        val tw = 0.5f + 0.5f * sin(clock * 2.6f)
        softGlow(canvas, -6f, -290f, 44f, 0xFFFFE27A.toInt(), (90 + 70 * tw).toInt())
        fill.color = 0xFFC98A1E.toInt()
        drawStar(canvas, -6f, -287f, 27f, -0.2f)
        fill.color = gold
        drawStar(canvas, -6f, -289f, 25f, -0.2f)
        fill.color = 0xAAFFFFFF.toInt()
        drawStar(canvas, -11f, -294f, 8f, -0.2f)
        fill.color = gold
        drawStar(canvas, 46f, -266f, 8f, 0.2f)

        // pompom estrela na ponta
        softGlow(canvas, tipX, tipY, 22f, p.glow, (140 + 100 * tw).toInt())
        fill.color = 0xFFFFF4C8.toInt()
        drawStar(canvas, tipX, tipY, 11f, clock * 0.8f)
    }

    private fun drawZzz(canvas: Canvas, a: Float) {
        textPaint.color = withAlpha(0xFFE9DDFF.toInt(), (220 * a).toInt())
        for (i in 0 until 3) {
            val ph = (clock * 0.45f + i / 3f) % 1f
            val zx = -90f - ph * 40f + sin(ph * 6f) * 10f
            val zy = -150f - ph * 120f
            textPaint.textSize = 22f + 18f * ph
            textPaint.alpha = (220 * a * (1f - ph)).toInt().coerceIn(0, 255)
            canvas.drawText("z", zx, zy, textPaint)
        }
    }

    private fun drawOrbitSparkles(canvas: Canvas, p: Palette) {
        for (i in 0 until 4) {
            val ang = clock * 0.8f + i * 1.5708f
            val sx = cos(ang) * (150f + 12f * sin(clock * 2f + i))
            val sy = -180f + sin(ang) * 80f
            val tw = 0.5f + 0.5f * sin(clock * 5f + i * 2f)
            // as que passam "atrás" do mago ficam mais fracas (profundidade)
            val depth = if (sin(ang) < 0f) 0.45f else 1f
            fill.color = withAlpha(p.glow, ((90 + 140 * tw) * depth).toInt())
            drawSparkle(canvas, sx, sy, (7f + 6f * tw) * depth)
        }
    }

    // ---------------------------------------------------------------- efeitos do feitiço

    private fun spellColor(type: PowerUpType?): Int = when (type) {
        PowerUpType.FREEZE, PowerUpType.EXTRA_LIFE -> 0xFF00F0FF.toInt()
        PowerUpType.DOUBLE_COINS, PowerUpType.SCORE_BOOST, PowerUpType.SPEED_BOOST -> 0xFFFFD700.toInt()
        PowerUpType.MAGIC_BLOCK, PowerUpType.AUTO_PERFECT, PowerUpType.WIDEN_BASE -> 0xFFFF4FC8.toInt()
        else -> 0xFFB17EFF.toInt()
    }

    private fun drawGatherCircle(canvas: Canvas) {
        if (phase != Phase.CASTING || castT < REACT_END || castT > LAUNCH_AT + 0.1f) return
        val p = ((castT - REACT_END) / (LAUNCH_AT - REACT_END)).coerceIn(0f, 1f)
        val col = spellCol
        val r = (40f + 50f * p) * scale
        val a = (sin(p * PI.toFloat()) * 220f).toInt().coerceIn(0, 255)
        stroke.shader = null
        stroke.color = withAlpha(col, a)
        stroke.strokeWidth = 4f * scale
        canvas.drawCircle(tipScreenX, tipScreenY, r, stroke)
        stroke.strokeWidth = 2f * scale
        canvas.drawCircle(tipScreenX, tipScreenY, r * 0.72f, stroke)
        fill.color = withAlpha(Color.WHITE, a)
        for (i in 0 until 6) {
            val ang = clock * 2.2f + i * (PI.toFloat() / 3f)
            drawSparkle(canvas, tipScreenX + cos(ang) * r * 0.86f, tipScreenY + sin(ang) * r * 0.86f, 6f * scale)
        }
        fill.color = withAlpha(col, (a * 0.5f).toInt())
        canvas.drawCircle(tipScreenX, tipScreenY, 26f * scale * (0.5f + p), fill)
    }

    private fun drawOrb(canvas: Canvas) {
        if (phase != Phase.CASTING || !orbLaunched || castT >= IMPACT_AT) return
        val col = spellCol
        for (i in trailCount - 1 downTo 1) {
            val k = 1f - i / trailCount.toFloat()
            fill.color = withAlpha(col, (150 * k).toInt())
            canvas.drawCircle(trailX[i], trailY[i], 22f * scale * k, fill)
        }
        softGlow(canvas, orbX, orbY, 70f * scale, col, 230)
        fill.color = withAlpha(col, 235)
        canvas.drawCircle(orbX, orbY, 24f * scale, fill)
        fill.color = Color.WHITE
        canvas.drawCircle(orbX, orbY, 13f * scale, fill)
        drawSparkle(canvas, orbX, orbY, 30f * scale * (0.8f + 0.2f * sin(clock * 20f)))
    }

    private fun drawImpact(canvas: Canvas) {
        if (impactT < 0f) return
        val p = (impactT / 1.3f).coerceIn(0f, 1f)
        val col = impactColor
        // anel isométrico expandindo sobre o topo da torre
        val e = 1f - (1f - p) * (1f - p)
        val a = ((1f - p) * 230f).toInt().coerceIn(0, 255)
        stroke.color = withAlpha(col, a)
        stroke.strokeWidth = 8f * scale * (1f - p) + 1f
        rect.set(impactX - 260f * scale * e, impactY - 130f * scale * e, impactX + 260f * scale * e, impactY + 130f * scale * e)
        canvas.drawOval(rect, stroke)
        stroke.color = withAlpha(Color.WHITE, (a * 0.7f).toInt())
        stroke.strokeWidth = 4f * scale * (1f - p) + 1f
        rect.set(impactX - 170f * scale * e, impactY - 85f * scale * e, impactX + 170f * scale * e, impactY + 85f * scale * e)
        canvas.drawOval(rect, stroke)
        // clarão
        if (p < 0.35f) {
            val f = 1f - p / 0.35f
            fill.color = withAlpha(col, (140 * f).toInt())
            canvas.drawCircle(impactX, impactY, 90f * scale * (0.6f + p), fill)
            fill.color = withAlpha(Color.WHITE, (200 * f).toInt())
            canvas.drawCircle(impactX, impactY, 40f * scale * (0.6f + p), fill)
        }
        // nome do poder subindo
        if (impactLabel.isNotEmpty()) {
            val rise = 150f * scale * e
            val ta = if (p < 0.75f) 255 else ((1f - (p - 0.75f) / 0.25f) * 255f).toInt()
            textPaint.textSize = 54f * scale
            textPaint.color = withAlpha(0xFF1D0A45.toInt(), ta)
            canvas.drawText(impactLabel, impactX, impactY - 40f * scale - rise + 4f * scale, textPaint)
            textPaint.color = withAlpha(Color.WHITE, ta)
            canvas.drawText(impactLabel, impactX, impactY - 40f * scale - rise, textPaint)
        }
    }

    private fun drawParticles(canvas: Canvas) {
        for (i in 0 until pCount) {
            val l = plife[i]
            if (l <= 0f) continue
            val al = (l.coerceIn(0f, 1f) * 255f).toInt()
            fill.color = (al shl 24) or (pcol[i] and 0x00FFFFFF)
            if (i % 2 == 0) drawSparkle(canvas, px[i], py[i], psize[i] * (0.5f + l * 0.5f))
            else canvas.drawCircle(px[i], py[i], psize[i] * 0.35f * l, fill)
        }
    }

    // ---------------------------------------------------------------- primitivas

    private fun drawSparkle(canvas: Canvas, cx: Float, cy: Float, r: Float) {
        path.reset()
        path.moveTo(cx, cy - r)
        path.lineTo(cx + r * 0.28f, cy - r * 0.28f)
        path.lineTo(cx + r, cy)
        path.lineTo(cx + r * 0.28f, cy + r * 0.28f)
        path.lineTo(cx, cy + r)
        path.lineTo(cx - r * 0.28f, cy + r * 0.28f)
        path.lineTo(cx - r, cy)
        path.lineTo(cx - r * 0.28f, cy - r * 0.28f)
        path.close()
        canvas.drawPath(path, fill)
    }

    private fun drawStar(canvas: Canvas, cx: Float, cy: Float, r: Float, rot: Float) {
        path.reset()
        for (i in 0 until 10) {
            val rad = if (i % 2 == 0) r else r * 0.45f
            val ang = rot + i * (PI.toFloat() / 5f) - PI.toFloat() / 2f
            val sx = cx + cos(ang) * rad
            val sy = cy + sin(ang) * rad
            if (i == 0) path.moveTo(sx, sy) else path.lineTo(sx, sy)
        }
        path.close()
        canvas.drawPath(path, fill)
    }

    private fun drawMoon(canvas: Canvas, cx: Float, cy: Float, r: Float, color: Int) {
        path.reset()
        path.addCircle(cx, cy, r, Path.Direction.CW)
        val cut = moonCut
        cut.reset()
        cut.addCircle(cx + r * 0.5f, cy - r * 0.3f, r * 0.85f, Path.Direction.CW)
        path.op(cut, Path.Op.DIFFERENCE)
        fill.color = color
        canvas.drawPath(path, fill)
    }

    private val glowShaders = HashMap<Int, Shader>()

    /** Brilho suave (degradê radial) — substitui círculos chapados. */
    private fun softGlow(canvas: Canvas, cx: Float, cy: Float, r: Float, color: Int, alpha: Int) {
        if (r <= 0.5f || alpha <= 0) return
        val rgb = color and 0x00FFFFFF
        val sh = glowShaders.getOrPut(rgb) {
            RadialGradient(
                0f, 0f, 1f,
                intArrayOf(0xFF000000.toInt() or rgb, 0x88000000.toInt() or rgb, rgb),
                floatArrayOf(0f, 0.4f, 1f), Shader.TileMode.CLAMP
            )
        }
        canvas.save()
        canvas.translate(cx, cy)
        canvas.scale(r, r)
        shaded.shader = sh
        shaded.alpha = alpha.coerceIn(0, 255)
        canvas.drawCircle(0f, 0f, 1f, shaded)
        shaded.shader = null
        shaded.alpha = 255
        canvas.restore()
    }

    private fun withAlpha(c: Int, a: Int): Int = (a.coerceIn(0, 255) shl 24) or (c and 0x00FFFFFF)

    private fun smoothstep(a: Float, b: Float, v: Float): Float {
        val k = ((v - a) / (b - a)).coerceIn(0f, 1f)
        return k * k * (3f - 2f * k)
    }

    private companion object {
        const val ARM_LEN = 60f
        const val PATROL_SPEED = 210f   // unidades locais/s (× escala = px/s)
        const val BLINK_TIME = 0.15f
        const val REACT_END = 0.5f
        const val LAUNCH_AT = 1.1f
        const val IMPACT_AT = 1.75f
        const val RETURN_AT = 2.15f
    }
}
