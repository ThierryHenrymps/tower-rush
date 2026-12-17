package com.henry.towerrush.entities

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import com.henry.towerrush.media.Voice
import com.henry.towerrush.media.WizardSfx
import com.henry.towerrush.powerups.PowerUpType
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

/**
 * Mago do Tower Rush (mascote do modo clássico e duelistas do 1v1).
 *
 * Arte: cartoon desenhado em código — contornos de tinta, formas arredondadas, sombreamento
 * em duas tonalidades (cel shading), cabeça grande com olhos expressivos. Cada [WizardSkin]
 * tem silhueta própria (chapéu, cabelo, gola, barra da túnica, sapatos, cajado), expressão
 * de repouso, efeitos mágicos, aura, voz e jeito de se mexer.
 *
 * Comportamento: máquina de estados em duas camadas —
 *  - [Phase]: o que o mago está fazendo no jogo (mascote, apresentando poderes, lançando,
 *    voltando para casa). Só uma fase por vez.
 *  - [Action]: a animação de personagem dentro da fase de mascote (flutuar, passear, deitar,
 *    sentar, pensar, mexer no cajado, magia, risada, reações...). Uma ação por vez, com
 *    duração própria, escolhida por pesos que dependem da personalidade. Reações de jogo
 *    substituem a ação atual; a pose é sempre interpolada (sem cortes secos).
 *  Piscar, balanço do chapéu, capa e nuvem são camadas secundárias independentes.
 *
 * Coordenadas locais: (0,0) = topo da nuvem sob os pés; a ponta do chapéu fica em ~-400.
 */
class Wizard {
    /**
     * [FALLEN]: Duelo 1v1, perdeu uma vida. Sequência própria (ver [fallAndRecover]):
     * susto → a nuvem se desfaz → queda até o topo da torre → invoca nova nuvem → sobe de volta.
     */
    enum class Phase { HIDDEN, MASCOT, PRESENTING, CASTING, RETURNING, FALLEN }

    enum class Action {
        FLOAT, DRIFT, LIE_DOWN, SIT, LOOK_AT_PLAYER, LOOK_AROUND, STAFF_FIDDLE, MINI_MAGIC, LAUGH, ARM_WAVE,
        /** Mão no queixo, olhar para cima (favorita do Cobalto). */
        THINK,
        CELEBRATE, SURPRISED, SAD,
        /** Modo 1v1: bravo (sobrancelhas inclinadas, braços cruzados, aura intensa). */
        ANGRY,
        /** Modo 1v1: provocação (deboche + gesto com o cajado). */
        TAUNT,
        /** Atingido por uma maldição: susto + irritação. */
        HURT,
        /** Torre em perigo: tremendo, suando, olhos arregalados. */
        WORRIED,
        /** De volta à nuvem depois de cair: "ufa!", mão na testa e sorriso aliviado. */
        RELIEF
    }

    var skinColor: String = "red"
        set(value) {
            if (field != value) {
                field = value
                skin = WizardSkin.of(value)
            }
        }
    var skin: WizardSkin = WizardSkin.RED
        private set

    /** Efeitos mágicos (não vocais) do personagem. */
    var soundListener: ((Wizard, WizardSfx) -> Unit)? = null
    /** Vocalizações do personagem (gritinhos, risadas...). */
    var voiceListener: ((Wizard, Voice) -> Unit)? = null

    /** Intensidade extra da aura (tela de seleção de skins). */
    var auraBoost = 0f
    /**
     * Modo vitrine (tela de seleção): não patrulha, prefere ações voltadas ao jogador e
     * mostra mais as animações características.
     */
    var showcase = false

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

    private var patrolTarget = 0f
    private var patrolPause = 1f
    private var patrolSpeed = 1f
    private var patrolInit = false
    private var spellSoundDone = false
    private var effortDone = false

    private var lookTargetX = 0f
    private var lookTargetY = 0f
    private var hasLookTarget = false

    // ------------------------------------------------------------ tempo / estado
    private var clock = Random.nextFloat() * 10f
    private var t = 0f
    private var actionT = 0f
    private var actionDuration = 4f
    private var lastAction = Action.FLOAT

    private var blinkTimer = 2.5f
    private var blinkT = -1f
    private var doubleBlink = false

    // vocalização agendada (sincronizada com a animação)
    private var queuedVoice: Voice? = null
    private var queuedVoiceT = 0f
    private var offerVoiceDone = false
    private var laughAfterImpact = -1f

    // feitiço
    private var castT = 0f
    private var spellType: PowerUpType? = null
    private var spellLabel = ""
    private var spellCol = 0xFFB17EFF.toInt()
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

    // ------------------------------------------------------------ queda e volta (1v1)
    private var fallT = 0f
    private var fallStage = 0
    private var fallFromX = 0f
    private var fallFromY = 0f
    private var landX = 0f
    private var landY = 0f
    private var riseFromX = 0f
    private var riseFromY = 0f
    /** Nuvem antiga: fica onde estava (tela) e se desfaz enquanto o mago cai. */
    private var oldCloudX = 0f
    private var oldCloudY = 0f
    private var onRecovered: (() -> Unit)? = null

    val isRecovering: Boolean get() = phase == Phase.FALLEN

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
        var lid = 0f; var smirk = 0f; var sweat = 0f; var think = 0f; var shiver = 0f
        /** Pernas se debatendo (queda). */
        var flail = 0f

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
            lid = 0f; smirk = 0f; sweat = 0f; think = 0f; shiver = 0f
            flail = 0f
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
            lid += (o.lid - lid) * k; smirk += (o.smirk - smirk) * k; sweat += (o.sweat - sweat) * k
            think += (o.think - think) * k; shiver += (o.shiver - shiver) * k
            flail += (o.flail - flail) * k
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
    private var capeFlow = 0f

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
    /** 0 = brilho de 4 pontas, 1 = ponto, 2 = brasa (sobe), 3 = bolha. */
    private val pshape = IntArray(pCount)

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
    private val path2 = Path()
    private val clipP = Path()
    private val rect = RectF()

    // ================================================================ API

    /**
     * Posição de descanso (pés sobre a nuvem). Chamado todo frame por quem controla o mago.
     * [roomL]/[roomR]: quanto (px) ele pode passear para cada lado.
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
            pickAction(Action.ARM_WAVE, 2f)
            burst(x, y - 120f * scale, 14, 6f * scale)
            queueVoice(Voice.INTRO, 0.35f)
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
        offerVoiceDone = false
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
        effortDone = false
        trailCount = 0
        phase = Phase.CASTING
        t = 0f
        burst(x, y - 220f * scale, 22, 7f * scale)
        voice(Voice.APPROVE) // gritinho de aprovação pela escolha
    }

    /** Reação curta (encaixe perfeito etc.). */
    /**
     * Fim da construção com água: só a voz e um brilho na ponta do cajado — a magia já foi o
     * gesto, então não se inicia uma segunda animação de corpo inteiro.
     */
    fun waterBuildFinished(perfect: Boolean, cut: Boolean) {
        if (phase != Phase.MASCOT && phase != Phase.RETURNING) return
        when {
            perfect -> { voice(Voice.APPROVE); burst(tipScreenX, tipScreenY, 10, 5f * scale) }
            cut -> voice(Voice.SURPRISE)
        }
    }

    fun celebrate() = react(Action.CELEBRATE, 1.5f, Voice.APPROVE) { burst(x, y - 330f * scale, 14, 6f * scale) }
    fun expressSurprise() = react(Action.SURPRISED, 1.2f, Voice.SURPRISE) {}
    fun expressSad() = react(Action.SAD, 3.2f, Voice.LOSE) {}
    fun expressAngry(duration: Float = 2.6f) = react(Action.ANGRY, duration, Voice.GRUMBLE) {}
    fun taunt(duration: Float = 2.2f) = react(Action.TAUNT, duration, Voice.TAUNT) { burst(tipScreenX, tipScreenY, 8, 4f * scale) }
    /** Vitória: comemoração longa com grito. */
    fun celebrateLong(duration: Float = 4f) = react(Action.CELEBRATE, duration, Voice.CHEER) { burst(x, y - 330f * scale, 18, 7f * scale) }
    /** Atingido por maldição: grito de susto/irritação. */
    fun expressHurt() = react(Action.HURT, 1.6f, Voice.HURT) { burst(headScreenX, headScreenY, 10, 5f * scale) }
    /** Torre em perigo: vocalização de tensão. */
    fun expressWorried(duration: Float = 2.4f) = react(Action.WORRIED, duration, Voice.TENSION) {}

    /**
     * Duelo 1v1: perdeu uma vida. O mago se assusta, a nuvem se desfaz, ele cai até o topo da
     * própria torre ([landX], [landY] em tela), invoca uma nova nuvem com o cajado e sobe de volta.
     * [onReady] é chamado quando ele está de novo na nuvem, pronto para continuar.
     *
     * Só uma sequência por vez: chamadas durante a queda são ignoradas. Se o mago estiver ocupado
     * com as cartas (não acontece no fluxo normal), a animação é pulada e [onReady] vem na hora.
     */
    fun fallAndRecover(landX: Float, landY: Float, onReady: () -> Unit) {
        if (phase == Phase.FALLEN) return
        if (!placed || phase == Phase.HIDDEN || phase == Phase.PRESENTING || phase == Phase.CASTING) {
            onReady()
            return
        }
        cancelConjure()
        phase = Phase.FALLEN
        t = 0f
        fallT = 0f
        fallStage = 0
        fallFromX = x; fallFromY = y
        oldCloudX = x; oldCloudY = y
        this.landX = landX; this.landY = landY
        vx = 0f; vy = 0f
        onRecovered = onReady
        queuedVoice = null
        voice(Voice.SURPRISE)
        sfx(if (skin == WizardSkin.AQUA) WizardSfx.AQUA_DROPS else WizardSfx.CLOUD_BREAK)
    }

    /** Topo da torre (tela) onde o mago vai pousar; chamado todo frame durante a queda. */
    fun updateLanding(x: Float, y: Float) {
        if (phase != Phase.FALLEN) return
        landX = x; landY = y
    }

    /** Troca de skin na vitrine: reação de apresentação. */
    fun presentSkin() {
        if (phase == Phase.HIDDEN) return
        pickAction(Action.CELEBRATE, 1.4f)
        burst(x, y - 200f * scale, 26, 8f * scale)
        burst(tipScreenX, tipScreenY, 10, 6f * scale)
        voice(Voice.INTRO)
    }

    /** Vitrine: o mago demonstra sua magia característica (prévia dos efeitos). */
    fun showOff() {
        if (phase != Phase.MASCOT && phase != Phase.RETURNING) return
        pickAction(Action.MINI_MAGIC, 2.8f)
        sfx(WizardSfx.TWINKLE)
        voice(Voice.EFFORT)
        burst(palmScreenX, palmScreenY, 18, 6f * scale)
        burst(tipScreenX, tipScreenY, 10, 5f * scale)
    }

    // ------------------------------------------------------------ construção com água

    private var conjureT = -1f
    private var conjureTX = 0f
    private var conjureTY = 0f

    /** Brilho extra do orbe do cajado durante a conjuração (0..1). */
    var conjureGlow = 0f; private set

    /** Ponta do cajado em coordenadas de tela (origem do fluxo de água). */
    val wandTipX: Float get() = tipScreenX
    val wandTipY: Float get() = tipScreenY

    /** O mago está conjurando água (fluxo saindo do cajado)? */
    val isConjuring: Boolean get() = conjureT >= 0f

    /**
     * Skin Aquática: ergue o cajado, aponta para (targetX, targetY) e conjura o fluxo de água
     * que vira o bloco. Só visual — o bloco já foi colocado pelo motor do jogo.
     * Funciona com o mago em cena (mascote/retornando); nas apresentações é ignorado.
     */
    fun conjureWater(targetX: Float, targetY: Float, raise: Float = RAISE_TIME, total: Float = CONJURE_TIME) {
        if (phase != Phase.MASCOT && phase != Phase.RETURNING) return
        conjureRaise = raise
        conjureTotal = maxOf(total, raise + 0.1f)
        // já apontando (colocações seguidas): continua apontando, sem erguer o cajado de novo
        conjureT = if (conjureT >= raise) raise else 0f
        conjureTX = targetX
        conjureTY = targetY
        // interrompe ações longas (deitar/sentar) para a conjuração ficar legível
        if (action == Action.LIE_DOWN || action == Action.SIT || action == Action.THINK) pickAction(Action.FLOAT, 1.2f)
    }

    /** Atualiza o alvo da conjuração (a câmera pode mover o bloco na tela). */
    fun retargetConjure(targetX: Float, targetY: Float) {
        if (conjureT < 0f) return
        conjureTX = targetX
        conjureTY = targetY
    }

    /** Interrompe a conjuração (o mago volta à pose normal suavemente). */
    fun cancelConjure() {
        conjureT = -1f
    }

    private var conjureRaise = RAISE_TIME
    private var conjureTotal = CONJURE_TIME

    private fun applyConjure(o: Pose) {
        val k = conjureT
        // ângulo do ombro direito até o alvo, em coordenadas de tela
        val shX = x + SHOULDER_X * scale
        val shY = y + SHOULDER_Y * scale
        val aim = atan2(conjureTY - shY, conjureTX - shX)
        val follow = smoothstep(conjureTotal - 0.16f, conjureTotal, k)
        if (k < conjureRaise) {
            // 1) ergue o cajado bem alto, braço esticado para cima
            o.rArm = -1.25f; o.staff = -1.62f; o.lArm = -2.2f; o.bodyDy = -4f
        } else {
            // 2) aponta para o ponto de construção (o fluxo sai da ponta); no fim, um leve
            //    "floreio" para cima antes de devolver a pose ao idle
            o.rArm = aim * 0.75f - 0.2f - 0.35f * follow; o.staff = aim - 0.5f * follow; o.lArm = -2.45f + 0.6f * follow
        }
        o.glow = 1.6f; o.eyeWide = 1.1f; o.brow = 0.45f; o.smile = 0.9f
        o.mouthOpen = if (k < conjureRaise) 0.15f else 0.45f * (1f - follow) + 0.1f
        o.lid = 0f; o.lie = 0f; o.sit = 0f; o.think = 0f; o.zzz = 0f
        val dx = conjureTX - headScreenX
        val dy = conjureTY - headScreenY
        val d = hypot(dx, dy).coerceAtLeast(1f)
        o.lookX = dx / d; o.lookY = dy / d
    }

    /** Nova partida: cancela qualquer evento pendente, mas o mago continua presente. */
    fun onNewGame() {
        if (phase == Phase.FALLEN) {
            // partida acabou/reiniciou no meio da queda: volta para a nuvem sem chamar o callback
            onRecovered = null
            phase = Phase.RETURNING
            t = 0f
            fallT = 0f
            vx = 0f; vy = 0f
        }
        currentCards = emptyList()
        onSpellComplete = null
        spellType = null
        hostileCast = false
        impactT = -1f
        laughAfterImpact = -1f
        orbLaunched = false
        if (phase == Phase.PRESENTING || phase == Phase.CASTING) {
            phase = Phase.RETURNING
            t = 0f
        }
        if (action == Action.SAD || action == Action.WORRIED || action == Action.HURT) pickAction(Action.FLOAT, 2f)
    }

    /** Compatibilidade: equivalente a [onNewGame]. */
    fun reset() = onNewGame()

    private inline fun react(a: Action, duration: Float, v: Voice?, extra: () -> Unit) {
        if (phase != Phase.MASCOT && phase != Phase.RETURNING) return
        pickAction(a, duration)
        if (v != null) voice(v)
        extra()
    }

    private fun sfx(s: WizardSfx) {
        soundListener?.invoke(this, s)
    }

    private fun voice(v: Voice) {
        voiceListener?.invoke(this, v)
    }

    private fun queueVoice(v: Voice, delay: Float) {
        queuedVoice = v
        queuedVoiceT = delay
    }

    /** Sons das ações espontâneas: só às vezes, para o mago não falar o tempo todo. */
    private fun idleSound(a: Action) {
        when (a) {
            Action.LAUGH -> if (Random.nextFloat() < 0.5f) queueVoice(Voice.GIGGLE, 0.25f)
            Action.MINI_MAGIC, Action.STAFF_FIDDLE -> if (Random.nextFloat() < 0.6f) sfx(WizardSfx.TWINKLE)
            Action.SIT, Action.ARM_WAVE -> if (Random.nextFloat() < 0.4f) sfx(WizardSfx.POP)
            Action.CELEBRATE -> if (Random.nextFloat() < 0.4f) voice(Voice.EFFORT)
            else -> {}
        }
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
            Phase.PRESENTING -> if (!offerVoiceDone && t > 0.55f) {
                offerVoiceDone = true
                voice(Voice.OFFER)
            }
            Phase.CASTING -> updateCasting(dt)
            Phase.FALLEN -> updateFall(dt)
            Phase.RETURNING -> {
                val dist = hypot(x - patrolTarget, y - homeY)
                if (t > 0.5f && dist < 4f * scale && abs(vy) < 30f * scale) {
                    phase = Phase.MASCOT
                    t = 0f
                    if (action != Action.TAUNT) pickAction(Action.FLOAT, 1.5f + Random.nextFloat() * 1.5f)
                }
            }
            else -> {}
        }
        if (impactT >= 0f) {
            impactT += dt
            if (impactT > 1.3f) impactT = -1f
        }
        if (laughAfterImpact >= 0f) {
            laughAfterImpact -= dt
            if (laughAfterImpact < 0f) voice(Voice.LAUGH)
        }
        queuedVoice?.let {
            queuedVoiceT -= dt
            if (queuedVoiceT <= 0f) { queuedVoice = null; voice(it) }
        }

        if (conjureT >= 0f) {
            conjureT += dt
            if (conjureT > conjureTotal || (phase != Phase.MASCOT && phase != Phase.RETURNING)) conjureT = -1f
        }
        val glowTarget = if (conjureT >= 0f) 1f - smoothstep(conjureTotal - 0.15f, conjureTotal, conjureT) else 0f
        conjureGlow += (glowTarget - conjureGlow) * 0.3f

        updateMovement(dt)
        updateBlink(dt)
        buildTargetPose()
        // a conjuração é um gesto rápido: a pose acompanha mais depressa
        pose.approach(target, 1f - exp(-(if (conjureT >= 0f || phase == Phase.FALLEN) 24f else 9f) * dt))
        computeGeometry()
        updateEmitters()
        updateParticles()
    }

    /** Pesos das ações espontâneas por personalidade. */
    private fun idleWeights(): Array<Pair<Action, Float>> = when (skin) {
        WizardSkin.RED -> arrayOf(
            Action.DRIFT to 3.0f, Action.LIE_DOWN to 0.7f, Action.SIT to 1.1f, Action.LOOK_AT_PLAYER to 1.4f,
            Action.LOOK_AROUND to 1.2f, Action.STAFF_FIDDLE to 1.6f, Action.MINI_MAGIC to 1.9f, Action.LAUGH to 1.6f,
            Action.ARM_WAVE to 1.8f, Action.CELEBRATE to 0.9f, Action.THINK to 0.3f, Action.FLOAT to 1.0f
        )
        WizardSkin.BLUE -> arrayOf(
            Action.DRIFT to 1.6f, Action.LIE_DOWN to 1.0f, Action.SIT to 2.0f, Action.LOOK_AT_PLAYER to 1.4f,
            Action.LOOK_AROUND to 1.9f, Action.STAFF_FIDDLE to 1.8f, Action.MINI_MAGIC to 1.6f, Action.LAUGH to 0.5f,
            Action.ARM_WAVE to 0.6f, Action.CELEBRATE to 0.3f, Action.THINK to 2.4f, Action.FLOAT to 1.6f
        )
        WizardSkin.PURPLE -> arrayOf(
            Action.DRIFT to 2.4f, Action.LIE_DOWN to 1.8f, Action.SIT to 1.4f, Action.LOOK_AT_PLAYER to 1.6f,
            Action.LOOK_AROUND to 1.5f, Action.STAFF_FIDDLE to 1.2f, Action.MINI_MAGIC to 2.3f, Action.LAUGH to 2.0f,
            Action.ARM_WAVE to 1.0f, Action.CELEBRATE to 0.5f, Action.THINK to 0.6f, Action.FLOAT to 1.0f
        )
        // Maré: sereno, flutua e brinca com a água; de vez em quando, uma onda de animação
        WizardSkin.AQUA -> arrayOf(
            Action.DRIFT to 2.2f, Action.LIE_DOWN to 1.2f, Action.SIT to 1.3f, Action.LOOK_AT_PLAYER to 1.3f,
            Action.LOOK_AROUND to 1.4f, Action.STAFF_FIDDLE to 1.4f, Action.MINI_MAGIC to 2.6f, Action.LAUGH to 1.1f,
            Action.ARM_WAVE to 1.0f, Action.CELEBRATE to 0.6f, Action.THINK to 0.9f, Action.FLOAT to 2.2f
        )
    }

    private fun updateIdleScheduler(dt: Float) {
        actionT += dt
        if (actionT < actionDuration) return
        val showy = action != Action.FLOAT
        val restChance = if (showcase) 0.25f else 0.5f
        val next = if (showy && Random.nextFloat() < restChance) {
            Action.FLOAT
        } else {
            val options = idleWeights().filter {
                it.first != action && it.first != lastAction && !(showcase && (it.first == Action.DRIFT || it.first == Action.LIE_DOWN))
            }
            val total = options.sumOf { it.second.toDouble() }.toFloat()
            var r = Random.nextFloat() * total
            var chosen = options.last().first
            for ((a, w) in options) {
                r -= w
                if (r <= 0f) { chosen = a; break }
            }
            chosen
        }
        // ritmo: Brasa é inquieto, Cobalto é calmo
        val pace = when (skin) { WizardSkin.RED -> 0.8f; WizardSkin.BLUE -> 1.2f; else -> 1f }
        val d = pace * when (next) {
            Action.FLOAT -> 2.2f + Random.nextFloat() * 2.6f
            Action.DRIFT -> 4f + Random.nextFloat() * 3f
            Action.LIE_DOWN -> 5f + Random.nextFloat() * 3f
            Action.SIT -> 4f + Random.nextFloat() * 3f
            Action.LOOK_AT_PLAYER -> 2f + Random.nextFloat() * 1.5f
            Action.STAFF_FIDDLE -> 2.6f + Random.nextFloat() * 1.4f
            Action.MINI_MAGIC -> 2.8f + Random.nextFloat() * 1.4f
            Action.LAUGH -> 1.6f + Random.nextFloat() * 0.8f
            Action.ARM_WAVE -> 1.8f + Random.nextFloat() * 1f
            Action.LOOK_AROUND -> 2.8f + Random.nextFloat() * 1.4f
            Action.THINK -> 3.2f + Random.nextFloat() * 1.6f
            Action.CELEBRATE -> 1.4f + Random.nextFloat() * 0.4f
            else -> 2f
        }
        pickAction(next, d)
        idleSound(next)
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
            if (hostileCast) voice(Voice.CAST)
        }
        if (!effortDone && castT >= LAUNCH_AT - 0.08f) {
            effortDone = true
            if (!hostileCast) voice(Voice.EFFORT)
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
            if (hostileCast) laughAfterImpact = 0.3f // risada de provocação ao acertar
            cb?.invoke()
        }
        if (castT >= RETURN_AT) {
            patrolTarget = x.coerceIn(homeX - roomLeft, homeX + roomRight)
            patrolPause = 1.2f
            phase = Phase.RETURNING
            t = 0f
            if (hostileCast) pickAction(Action.TAUNT, 2.2f) else pickAction(Action.FLOAT, 3f)
        }
    }

    private fun updateMovement(dt: Float) {
        if (phase == Phase.FALLEN) {
            moveFallen(dt)
            return
        }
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
                    val travel = (abs(vx) / (PATROL_SPEED * homeScale)).coerceIn(0f, 1f)
                    // flutuação: Arteiro balança mais (vai-e-vem travesso), Cobalto é sereno
                    val amp = when (skin) { WizardSkin.PURPLE -> 1.35f; WizardSkin.BLUE -> 0.8f; else -> 1f }
                    ty += (sin(clock * 1.3f) * 7f * amp + sin(clock * 0.53f + 0.7f) * 5f - travel * 12f) * homeScale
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
        secondaryMotion(dt)
    }

    /** Chapéu, capa e nuvem reagem à velocidade com atraso (movimento secundário). */
    private fun secondaryMotion(dt: Float) {
        val hatTarget = (-vx / scale * 0.012f).coerceIn(-14f, 14f) + sin(clock * 1.7f) * 2.2f
        hatVel += ((hatTarget - hatSway) * 60f - hatVel * 9f) * dt
        hatSway += hatVel * dt
        val capeTarget = (-vx / scale * 0.06f).coerceIn(-26f, 26f)
        capeFlow += (capeTarget - capeFlow) * (1f - exp(-3f * dt))
        cloudSquash = (vy / scale * 0.0007f).coerceIn(-0.12f, 0.12f)
    }

    private fun updatePatrol(dt: Float, lo: Float, hi: Float) {
        val factor = when (action) {
            Action.FLOAT, Action.LOOK_AROUND, Action.ARM_WAVE -> 1f
            Action.DRIFT -> 1.35f
            Action.LIE_DOWN -> 0.35f
            Action.SIT -> 0.45f
            Action.CELEBRATE, Action.SURPRISED, Action.SAD, Action.WORRIED, Action.RELIEF -> 0.2f
            else -> 0f
        }
        val personality = when (skin) { WizardSkin.RED -> 1.25f; WizardSkin.BLUE -> 0.8f; else -> 1f }
        if (abs(patrolTarget - x) < 8f * homeScale) {
            patrolPause -= dt
            if (patrolPause <= 0f) choosePatrolTarget(lo, hi)
        }
        val outside = x < lo - 6f * homeScale || x > hi + 6f * homeScale
        val maxV = PATROL_SPEED * homeScale * (if (outside) 2.6f else patrolSpeed * factor * personality)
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
        // expressão de repouso de cada personalidade
        when (skin) {
            WizardSkin.RED -> { o.anger = 0.12f; o.smile = 0.75f; o.eyeWide = 1.04f }
            WizardSkin.BLUE -> { o.lid = 0.32f; o.smile = 0.55f }
            WizardSkin.PURPLE -> { o.smirk = 0.8f; o.smile = 0.7f; o.lid = 0.26f }
            WizardSkin.AQUA -> { o.lid = 0.18f; o.smile = 0.65f }
        }
        when (phase) {
            Phase.PRESENTING -> {
                if (t < 0.7f) {
                    o.smile = 1f; o.mouthOpen = 0.35f; o.lArm = -2.1f; o.wave = 0.7f
                    o.eyeWide = 1.08f; o.brow = 0.4f; o.glow = 0.7f; o.lid = 0f
                } else {
                    o.lArm = -2.75f; o.rArm = -0.45f; o.staff = -1.2f
                    o.smile = 1f; o.mouthOpen = 0.3f; o.eyeWide = 1.06f; o.brow = 0.35f
                    o.lookX = 0f; o.lookY = 0.65f; o.glow = 1f; o.lid = 0f
                }
            }
            Phase.CASTING -> {
                val c = castT
                o.lid = 0f
                when {
                    c < REACT_END && hostileCast -> {
                        o.laugh = 1f; o.eyeHappy = 0.7f; o.smile = 1f; o.mouthOpen = 0.6f; o.smirk = 0.8f
                        o.anger = 0.6f; o.lArm = -0.75f; o.rArm = -0.8f; o.staff = -1.1f; o.glow = 1.2f
                    }
                    c < REACT_END -> {
                        o.bounce = 1f; o.eyeHappy = 1f; o.smile = 1f; o.mouthOpen = 0.85f
                        o.lArm = -2.3f; o.rArm = -0.8f; o.staff = -1.1f; o.glow = 0.9f; o.brow = 0.5f
                    }
                    c < LAUNCH_AT -> {
                        o.rArm = -1.3f; o.staff = -1.52f; o.lArm = -2.45f
                        o.lookX = 0.55f; o.lookY = -1f; o.brow = 0.25f; o.smile = 0.7f
                        o.glow = 1.6f; o.eyeWide = 1.1f; o.bodyDy = -6f
                        if (hostileCast) { o.anger = 0.8f; o.smile = 0.4f; o.glow = 2f; o.mouthOpen = 0.5f }
                    }
                    c < IMPACT_AT -> {
                        o.rArm = -0.25f; o.staff = -0.6f; o.lArm = 2.6f
                        o.lean = 6f; o.smile = 0.9f; o.mouthOpen = 0.55f; o.glow = 1.1f
                        val dx = orbX - headScreenX
                        val dy = orbY - headScreenY
                        val d = hypot(dx, dy).coerceAtLeast(1f)
                        o.lookX = dx / d; o.lookY = dy / d
                    }
                    else -> {
                        o.lArm = -2.2f; o.smile = 1f; o.eyeHappy = 0.8f; o.mouthOpen = 0.5f; o.bounce = 0.45f
                        o.lookX = 0f; o.lookY = 0.5f
                    }
                }
            }
            Phase.FALLEN -> applyFallPose(o)
            Phase.RETURNING -> {
                if (action == Action.TAUNT) applyAction(o) else {
                    o.smile = 0.8f; o.lookX = 0f; o.lookY = 0.4f
                    o.lArm = 2.2f
                }
            }
            else -> applyAction(o)
        }
        if (conjureT >= 0f && (phase == Phase.MASCOT || phase == Phase.RETURNING)) applyConjure(o)

        o.tilt += (vx / scale * 0.03f).coerceIn(-9f, 9f) + o.lean

        if (blinkT >= 0f && o.eyeHappy < 0.5f) {
            val b = (blinkT / BLINK_TIME).coerceIn(0f, 1f)
            o.eyeOpen *= abs(1f - 2f * b).coerceIn(0f, 1f)
        }
    }

    private fun applyAction(o: Pose) {
        val env = smoothstep(0f, 0.6f, actionT) *
            (1f - smoothstep(actionDuration - 0.7f, actionDuration, actionT))
        when (action) {
            Action.FLOAT -> lookAtTarget(o)
            Action.DRIFT -> {
                lookAtTarget(o)
                o.lookX = (o.lookX + vx / (scale * 120f)).coerceIn(-1f, 1f)
                o.smile = 0.85f; o.mouthOpen = 0.2f * env
                // Brasa passeia de braço erguido; Arteiro balança a cabeça
                if (skin == WizardSkin.RED) { o.lArm = 1.95f - 3.9f * env * 0.55f }
                if (skin == WizardSkin.PURPLE) o.headTilt = sin(clock * 3f) * 6f * env
            }
            Action.LOOK_AROUND -> {
                val side = if (((actionT * 0.85f).toInt() % 2) == 0) -1f else 1f
                o.lookX = side * env; o.lookY = -0.15f; o.headTilt = side * 6f * env
                o.brow = 0.35f; o.mouthO = 0.45f * env; o.smile = 0.3f; o.lid *= 1f - env
            }
            Action.LIE_DOWN -> {
                o.lie = env; o.eyeOpen = 1f - env; o.smile = 0.45f; o.zzz = env; o.smirk = 0f
                o.lArm = 1.7f; o.rArm = 1.35f; o.staff = -1.25f; o.glow = 0.15f
            }
            Action.SIT -> {
                o.sit = env; o.kick = env; o.smile = 0.75f
                lookAtTarget(o)
                o.lArm = 1.55f; o.rArm = 1.3f; o.staff = -1.45f
            }
            Action.LOOK_AT_PLAYER -> {
                o.lookX = 0f; o.lookY = 0.1f; o.eyeWide = 1.12f; o.headTilt = 7f * env
                o.smile = 0.95f; o.brow = 0.3f; o.lid *= 0.4f
                if (skin == WizardSkin.PURPLE) o.smirk = 1f
            }
            Action.STAFF_FIDDLE -> {
                o.fiddle = env; o.lookX = 0.85f; o.lookY = -0.75f; o.brow = 0.35f
                o.mouthO = 0.35f * env; o.smile = 0.3f; o.glow = 0.9f
                o.rArm = 0.7f; o.lArm = 0.9f
            }
            Action.MINI_MAGIC -> {
                o.lArm = -2.25f; o.palmMagic = env; o.lookX = -0.75f; o.lookY = -0.7f
                o.smile = 0.95f; o.eyeWide = 1.08f; o.glow = 0.7f; o.lid *= 0.3f
            }
            Action.LAUGH -> {
                o.laugh = env; o.eyeHappy = env; o.mouthOpen = 0.85f * env; o.smile = 1f
                o.lArm = -0.75f; o.headTilt = -4f
            }
            Action.ARM_WAVE -> {
                o.wave = env; o.lArm = -2.05f; o.smile = 1f; o.mouthOpen = 0.3f; o.brow = 0.3f
                o.lookX = 0f; o.lookY = 0.15f; o.lid = 0f
            }
            Action.THINK -> {
                // mão no queixo, olhar para cima, uma sobrancelha erguida
                o.think = env; o.lArm = -0.08f; o.lookX = 0.55f; o.lookY = -0.85f
                o.brow = 0.25f; o.smirk = 0.6f * env; o.smile = 0.35f; o.headTilt = -5f * env
                if (actionT % 1.6f < 0.8f) o.mouthO = 0f else o.smile = 0.45f
            }
            Action.CELEBRATE -> {
                o.bounce = 1f; o.lArm = -2.3f; o.rArm = -0.75f; o.staff = -1.05f; o.lid = 0f
                o.eyeHappy = 1f; o.mouthOpen = 0.9f; o.smile = 1f; o.glow = 1.2f; o.anger = 0f
            }
            Action.SURPRISED -> {
                o.eyeWide = 1.35f; o.brow = 1f; o.mouthO = 1f; o.smile = 0f; o.lid = 0f; o.smirk = 0f; o.anger = 0f
                o.tilt = -7f; o.bodyDy = -10f; o.lArm = 2.65f; o.rArm = 0.7f
                o.lookX = if (hasLookTarget) ((lookTargetX - headScreenX) / (200f * scale)).coerceIn(-1f, 1f) else 0f
            }
            Action.HURT -> {
                // susto no começo, irritação depois
                val k = smoothstep(0.5f, 1f, actionT)
                o.eyeWide = 1.3f - 0.35f * k; o.brow = 1f - 1f * k; o.anger = 0.8f * k
                o.mouthO = 1f - k; o.mouthOpen = 0.55f * k; o.smile = -0.4f * k; o.lid = 0f; o.smirk = 0f
                o.tilt = -9f * (1f - k) + sin(actionT * 30f) * 3f * (1f - k); o.bodyDy = -14f * (1f - k)
                o.lArm = 2.7f - 2.4f * k; o.rArm = 0.6f; o.hatDroop = 0.35f * (1f - k); o.glow = 1.2f
                lookAtTarget(o)
            }
            Action.WORRIED -> {
                o.eyeWide = 1.22f; o.brow = -0.7f; o.smile = -0.35f; o.mouthOpen = 0.25f; o.lid = 0f; o.smirk = 0f; o.anger = 0f
                o.sweat = env; o.shiver = env; o.lArm = 0.4f; o.rArm = 1.6f; o.bodyDy = 4f
                o.lookX = 0f; o.lookY = 0.75f
            }
            Action.RELIEF -> {
                // "ufa!": mão na testa, olhos fechados de alívio e um sorrisão
                val wipe = 1f - smoothstep(0.9f, 1.5f, actionT)
                o.eyeHappy = 0.85f * env; o.smile = 1f; o.mouthOpen = 0.35f * env; o.brow = 0.25f; o.lid = 0f
                o.lArm = -1.1f * wipe + 1.95f * (1f - wipe); o.sweat = 0.7f * wipe
                o.bounce = 0.2f * env; o.glow = 0.9f; o.lookX = 0f; o.lookY = 0.2f
            }
            Action.SAD -> {
                o.brow = -1f; o.eyeOpen = 0.62f; o.smile = -0.65f; o.hatDroop = 1f; o.smirk = 0f; o.anger = 0f; o.lid = 0f
                o.bodyDy = 6f; o.tilt = 3f; o.lArm = 1.75f; o.rArm = 1.3f; o.lookY = 0.7f; o.glow = 0.1f
            }
            Action.ANGRY -> {
                o.anger = env; o.smile = -0.45f; o.eyeOpen = 0.8f; o.smirk = 0f; o.lid = 0f
                o.lArm = 0.3f; o.rArm = 2.85f; o.staff = -1.75f
                o.tilt = sin(actionT * 14f) * 1.5f * env; o.bodyDy = -3f * env; o.glow = 1.4f
                if (skin == WizardSkin.RED) { o.bodyDy -= abs(sin(actionT * 9f)) * 8f * env; o.mouthOpen = 0.4f * env }
                lookAtTarget(o)
            }
            Action.TAUNT -> {
                o.laugh = env; o.eyeHappy = env; o.mouthOpen = 0.8f * env; o.smile = 1f; o.smirk = 0.8f
                o.fiddle = env; o.rArm = -0.5f; o.staff = -0.75f + sin(actionT * 10f) * 0.25f * env
                o.lArm = -0.75f; o.headTilt = -5f; o.glow = 1.1f; o.anger = 0.25f * env
                lookAtTarget(o)
            }
        }
    }

    // ================================================================ queda e volta (1v1)

    /** Avança a sequência e dispara sons/partículas na virada de cada etapa. */
    private fun updateFall(dt: Float) {
        fallT += dt
        val ft = fallT
        val aqua = skin == WizardSkin.AQUA
        if (fallStage == 0 && ft >= SHOCK_END) {
            // a nuvem estoura em fiapos e o mago despenca
            fallStage = 1
            sfx(WizardSfx.FALL)
            voice(Voice.HURT)
            cloudPuffs(oldCloudX, oldCloudY, 16)
        }
        if (fallStage == 1 && ft >= FALL_END) {
            // pousa no topo da torre: poeira nos pés, estrelinhas de tontura
            fallStage = 2
            sfx(WizardSfx.LAND)
            dust(landX, landY, 14)
            dizzyStars()
        }
        if (fallStage == 2 && ft >= LAND_END) {
            // levanta o cajado e começa a invocar
            fallStage = 3
            voice(Voice.EFFORT)
            sfx(if (aqua) WizardSfx.AQUA_CONJURE else WizardSfx.SPELL)
        }
        if (fallStage == 3 && ft >= FORM_END) {
            // a nuvem nova se completa
            fallStage = 4
            sfx(if (aqua) WizardSfx.AQUA_FORM else WizardSfx.CLOUD_FORM)
            burst(x, y + 30f * scale, 22, 9f * scale)
            cloudPuffs(x, y, 10)
        }
        if (fallStage == 4 && ft >= CONJURE_END) {
            // sobe de volta para o lugar dele
            fallStage = 5
            riseFromX = x; riseFromY = y
            voice(Voice.APPROVE)
        }
        if (ft >= RISE_END) finishRecovery()
    }

    private fun finishRecovery() {
        phase = Phase.MASCOT
        t = 0f
        fallT = 0f
        vx = 0f; vy = 0f
        patrolTarget = x
        pickAction(Action.RELIEF, 1.8f)
        sfx(WizardSfx.TWINKLE)
        burst(x, y - 60f * scale, 10, 5f * scale)
        val cb = onRecovered
        onRecovered = null
        cb?.invoke()
    }

    /** Posição durante a queda: calculada direto pelo tempo (sem mola), para ser previsível. */
    private fun moveFallen(dt: Float) {
        val ft = fallT
        val ox = x
        val oy = y
        val outward = if (fallFromX < landX) -1f else 1f
        when {
            ft < SHOCK_END -> {
                // susto: um pulinho, com a nuvem tremendo embaixo
                val p = ft / SHOCK_END
                x = fallFromX + sin(clock * 48f) * 3f * scale * (1f - p)
                y = fallFromY - sin(p * PI.toFloat()) * 24f * scale
            }
            ft < FALL_END -> {
                // gravidade: começa devagar e acelera; desliza num arco até o topo da torre
                val p = (ft - SHOCK_END) / (FALL_END - SHOCK_END)
                x = lerp(fallFromX, landX, smoothstep(0f, 1f, p)) + sin(p * PI.toFloat()) * 22f * scale * outward
                y = lerp(fallFromY, landY, p * p)
            }
            ft < LAND_END -> {
                // quica uma vez no topo
                val q = (ft - FALL_END) / (LAND_END - FALL_END)
                x = landX
                y = landY - abs(sin(q * PI.toFloat())) * 20f * scale * (1f - q)
            }
            ft < CONJURE_END -> {
                // a nuvem nova cresce sob os pés e o ergue um pouco
                x = landX
                y = landY - 46f * scale * easeOutBack(newCloudForm())
            }
            else -> {
                val p = ((ft - CONJURE_END) / (RISE_END - CONJURE_END)).coerceIn(0f, 1f)
                x = lerp(riseFromX, homeX, smoothstep(0f, 1f, p))
                y = lerp(riseFromY, homeY, easeOutBack(p))
            }
        }
        vx = (x - ox) / dt
        vy = (y - oy) / dt
        scale += (homeScale - scale) * (1f - exp(-4f * dt))
        secondaryMotion(dt)
    }

    /** 0..1: quanto a nuvem nova já se formou (1 fora da sequência). */
    private fun newCloudForm(): Float = when {
        phase != Phase.FALLEN -> 1f
        fallT < FORM_START -> 0f
        else -> ((fallT - FORM_START) / (FORM_END - FORM_START)).coerceIn(0f, 1f)
    }

    /** 1..0: a nuvem antiga perdendo a forma (0 = sumiu). */
    private fun oldCloudFade(): Float =
        if (phase != Phase.FALLEN) 0f else 1f - smoothstep(SHOCK_END - 0.06f, SHOCK_END + 0.34f, fallT)

    private fun applyFallPose(o: Pose) {
        val ft = fallT
        o.lid = 0f; o.smirk = 0f; o.anger = 0f
        when {
            ft < SHOCK_END -> {
                // susto: olhos arregalados, boca em "O", braços para cima, olhando a nuvem sumir
                o.eyeWide = 1.4f; o.brow = 1f; o.mouthO = 1f; o.smile = 0f
                o.lArm = -2.35f; o.rArm = -0.7f; o.staff = -1f
                o.bodyDy = -6f; o.tilt = -5f; o.glow = 1f; o.lookX = 0f; o.lookY = 0.95f
            }
            ft < FALL_END -> {
                // caindo: braços e pernas se debatendo, corpo balançando, chapéu desabando
                o.eyeWide = 1.35f; o.brow = 1f; o.mouthOpen = 0.85f; o.mouthO = 0.5f; o.smile = -0.25f
                o.lArm = -2.1f + sin(clock * 19f) * 0.7f
                o.rArm = -0.95f + sin(clock * 16f + 1.3f) * 0.65f
                o.staff = -0.95f + sin(clock * 12f) * 0.45f
                o.tilt = sin(clock * 8f) * 13f; o.hatDroop = 0.7f; o.flail = 1f; o.glow = 0.8f
                o.lookX = 0f; o.lookY = 1f
            }
            ft < LAND_END -> {
                // pouso: amassado, tonto, chapéu caído na cara
                val q = ((ft - FALL_END) / (LAND_END - FALL_END)).coerceIn(0f, 1f)
                o.bodyDy = 16f * (1f - q); o.eyeOpen = 0.2f; o.brow = -0.6f; o.smile = -0.35f; o.mouthOpen = 0.3f
                o.hatDroop = 1f; o.tilt = 7f * (1f - q) + sin(clock * 6f) * 3f
                o.lArm = 1.55f; o.rArm = 1f; o.staff = -1.25f; o.sweat = 0.8f; o.glow = 0.3f
            }
            ft < CONJURE_END -> {
                // esforço: cajado erguido bem alto, a outra mão aponta para os pés, rosto concentrado
                val q = ((ft - LAND_END) / (CONJURE_END - LAND_END)).coerceIn(0f, 1f)
                o.rArm = -1.45f; o.staff = -1.55f; o.lArm = 2.25f; o.palmMagic = 1f
                o.brow = 0.55f; o.lid = 0.3f; o.eyeWide = 1.05f; o.smile = -0.05f; o.mouthOpen = 0.18f
                o.glow = 1.7f; o.shiver = 0.4f * (1f - q); o.sweat = 0.55f; o.bodyDy = -4f
                o.hatDroop = 0.3f * (1f - q); o.lookX = 0f; o.lookY = 0.9f
            }
            else -> {
                // subindo de volta: alegria
                o.smile = 1f; o.eyeHappy = 0.7f; o.mouthOpen = 0.5f; o.brow = 0.4f
                o.lArm = -2.45f; o.rArm = -0.85f; o.staff = -1.15f; o.glow = 1.3f
            }
        }
    }

    /** Partículas contínuas de cada etapa da queda. */
    private fun emitFallParticles() {
        val ft = fallT
        val s = scale
        val aqua = skin == WizardSkin.AQUA
        when {
            ft < SHOCK_END -> {
                // a nuvem perdendo estabilidade: fiapos se soltando das bordas
                if (Random.nextInt(2) == 0) {
                    val side = if (Random.nextBoolean()) -1f else 1f
                    spawnPuff(oldCloudX + side * (70f + Random.nextFloat() * 60f) * s, oldCloudY + (10f + Random.nextFloat() * 40f) * s,
                        side * (0.8f + Random.nextFloat()) * s, 0.5f * s, CLOUD_BACK, (12f + Random.nextFloat() * 10f) * s)
                }
                if (Random.nextInt(3) == 0) emit(oldCloudX + (Random.nextFloat() - 0.5f) * 200f * s, oldCloudY + 30f * s, skin.sparks, 1.8f)
                if (aqua && Random.nextInt(3) == 0)
                    spawn(oldCloudX + (Random.nextFloat() - 0.5f) * 180f * s, oldCloudY + 60f * s, 0f, 1.2f * s, skin.sparks, 4)
            }
            ft < FALL_END -> {
                // rastro de fumaça e magia acima do mago
                if (Random.nextInt(2) == 0)
                    spawnPuff(x + (Random.nextFloat() - 0.5f) * 60f * s, y - (110f + Random.nextFloat() * 120f) * s,
                        0f, -0.6f * s, 0xFFEDE7FF.toInt(), (10f + Random.nextFloat() * 10f) * s)
                if (Random.nextInt(2) == 0) emit(x + (Random.nextFloat() - 0.5f) * 120f * s, y - 160f * s, skin.sparks, 1.4f)
            }
            ft in LAND_END..FORM_END -> {
                // conjuração: partículas convergindo para baixo dos pés + vapor se condensando
                val cx = x
                val cy = y + 36f * s
                repeat(2) {
                    val a = Random.nextFloat() * 2f * PI.toFloat()
                    val r = (150f + Random.nextFloat() * 40f) * s
                    spawn(cx + cos(a) * r, cy + sin(a) * r * 0.45f, -cos(a) * 3.6f * s, -sin(a) * 1.6f * s, skin.sparks, if (aqua && it == 0) 3 else -1)
                }
                if (Random.nextInt(3) == 0)
                    spawnPuff(cx + (Random.nextFloat() - 0.5f) * 160f * s, cy + (Random.nextFloat() - 0.5f) * 30f * s,
                        0f, -0.2f * s, Color.WHITE, (10f + Random.nextFloat() * 12f) * s)
                if (Random.nextInt(3) == 0) emit(tipScreenX, tipScreenY, skin.sparks, 2.6f)
            }
            ft >= CONJURE_END -> {
                // subida: brilho escorrendo da nuvem
                if (Random.nextInt(2) == 0) emit(x + (Random.nextFloat() - 0.5f) * 180f * s, y + 50f * s, skin.sparks, 1.2f)
            }
        }
    }

    /** Fiapos de nuvem espalhando a partir da nuvem centrada em (cx, cy). */
    private fun cloudPuffs(cx: Float, cy: Float, n: Int) {
        val s = scale
        repeat(n) {
            val a = Random.nextFloat() * 2f * PI.toFloat()
            val v = (2.2f + Random.nextFloat() * 2.6f) * s
            spawnPuff(cx + cos(a) * 110f * s, cy + 24f * s + sin(a) * 36f * s, cos(a) * v, sin(a) * v * 0.6f,
                if (it % 3 == 0) CLOUD_BACK else Color.WHITE, (18f + Random.nextFloat() * 20f) * s)
        }
        if (skin == WizardSkin.AQUA) repeat(n / 2) {
            spawn(cx + (Random.nextFloat() - 0.5f) * 200f * s, cy + 40f * s, (Random.nextFloat() - 0.5f) * 3f * s, -2f * s, skin.sparks, 4)
        }
    }

    /** Poeira levantando dos dois lados dos pés. */
    private fun dust(cx: Float, cy: Float, n: Int) {
        val s = scale
        repeat(n) {
            val side = if (it % 2 == 0) -1f else 1f
            spawnPuff(cx + side * Random.nextFloat() * 40f * s, cy - 6f * s, side * (2f + Random.nextFloat() * 3.5f) * s,
                -(0.4f + Random.nextFloat() * 1.2f) * s, 0xFFF4EEE4.toInt(), (12f + Random.nextFloat() * 12f) * s)
        }
    }

    /** Estrelinhas de tontura em volta da cabeça. */
    private fun dizzyStars() {
        val s = scale
        for (i in 0 until 6) {
            val a = i * (PI.toFloat() / 3f)
            spawn(headScreenX + cos(a) * 70f * s, headScreenY - 40f * s + sin(a) * 22f * s, -sin(a) * 1.8f * s, cos(a) * 0.6f * s - 0.4f * s,
                STAR_COLORS, 0)
        }
    }

    private fun spawnPuff(cx: Float, cy: Float, vx0: Float, vy0: Float, color: Int, size: Float) {
        for (i in 0 until pCount) {
            if (plife[i] > 0f) continue
            px[i] = cx; py[i] = cy; pvx[i] = vx0; pvy[i] = vy0
            plife[i] = 0.55f + Random.nextFloat() * 0.35f
            psize[i] = size
            pcol[i] = color
            pshape[i] = 5
            return
        }
    }

    /** Círculo de runas sob os pés enquanto a nuvem nova é invocada. */
    private fun drawSummonRing(canvas: Canvas) {
        if (phase != Phase.FALLEN) return
        val a = smoothstep(LAND_END, LAND_END + 0.25f, fallT) * (1f - smoothstep(FORM_END, CONJURE_END + 0.12f, fallT))
        if (a <= 0.01f) return
        val r = 110f + 50f * smoothstep(LAND_END, FORM_END, fallT)
        canvas.save()
        canvas.translate(0f, 38f)
        canvas.scale(1f, 0.32f)
        softGlow(canvas, 0f, 0f, r * 1.3f, skin.glow, (160 * a).toInt())
        stroke.shader = null
        stroke.color = withAlpha(skin.sparks[0], (235 * a).toInt())
        stroke.strokeWidth = 7f
        canvas.drawCircle(0f, 0f, r, stroke)
        stroke.color = withAlpha(skin.sparks[1 % skin.sparks.size], (210 * a).toInt())
        stroke.strokeWidth = 5f
        val rot = clock * 2.4f
        for (i in 0 until 12) {
            val ang = rot + i * (PI.toFloat() / 6f)
            canvas.drawLine(cos(ang) * (r - 24f), sin(ang) * (r - 24f), cos(ang) * (r - 8f), sin(ang) * (r - 8f), stroke)
        }
        stroke.strokeWidth = 3.5f
        canvas.drawCircle(0f, 0f, r * 0.6f, stroke)
        canvas.restore()
    }

    /**
     * Desenha a nuvem (parte de trás ou da frente). Fora da queda é a nuvem normal; na queda,
     * a nuvem antiga treme e se desfaz no lugar onde estava, e a nova nasce pequena sob os pés.
     */
    private fun drawCloudLayer(canvas: Canvas, front: Boolean) {
        val ps = pose
        if (phase != Phase.FALLEN) {
            canvas.save()
            canvas.translate(0f, bob * 0.55f)
            canvas.scale(1f + 0.45f * ps.lie - cloudSquash, 1f + cloudSquash)
            if (front) drawCloudFront(canvas) else drawCloudBack(canvas)
            canvas.restore()
            return
        }
        val fade = oldCloudFade()
        if (fade > 0.01f) {
            val shake = if (fallT < SHOCK_END) sin(clock * 55f) * 8f * (fallT / SHOCK_END) else 0f
            val grow = 1f + 0.4f * (1f - fade)
            canvas.save()
            canvas.translate((oldCloudX - x) / scale + shake, (oldCloudY - y) / scale + 22f * (1f - fade))
            canvas.scale(grow, grow * (0.7f + 0.3f * fade))
            canvas.saveLayerAlpha(-230f, -120f, 230f, 200f, (255 * fade).toInt())
            if (front) drawCloudFront(canvas) else drawCloudBack(canvas)
            canvas.restore()
            canvas.restore()
        }
        val form = newCloudForm()
        if (form > 0.01f) {
            val sc = 0.15f + 0.85f * easeOutBack(form)
            canvas.save()
            canvas.translate(0f, 10f * (1f - form))
            canvas.scale(sc, sc)
            canvas.saveLayerAlpha(-230f, -120f, 230f, 200f, (255 * smoothstep(0f, 0.35f, form)).toInt())
            if (front) drawCloudFront(canvas) else drawCloudBack(canvas)
            canvas.restore()
            canvas.restore()
        }
    }

    private fun lerp(a: Float, b: Float, k: Float): Float = a + (b - a) * k

    private fun easeOutBack(p: Float): Float {
        val c1 = 1.70158f
        val c3 = c1 + 1f
        val q = p - 1f
        return 1f + c3 * q * q * q + c1 * q * q
    }

    private fun staffLen(): Float = when (skin) { WizardSkin.RED -> 118f; WizardSkin.BLUE -> 168f; else -> 150f }
    private fun staffBack(): Float = when (skin) { WizardSkin.RED -> 34f; WizardSkin.BLUE -> 92f; else -> 70f }

    private fun computeGeometry() {
        val ps = pose
        bob = sin(clock * 2.2f) * 7f
        jump = abs(sin(clock * 8.5f)) * 26f * ps.bounce + abs(sin(clock * 15f)) * 6f * ps.laugh
        if (ps.lie > 0.3f) bob *= 1f - ps.lie
        if (phase == Phase.FALLEN && fallT < CONJURE_END) bob = 0f

        lArmAng = ps.lArm + sin(clock * 9f) * 0.38f * ps.wave + sin(clock * 1.3f) * 0.04f
        rArmAng = ps.rArm + sin(clock * 5f + 1f) * 0.22f * ps.fiddle + sin(clock * 1.1f) * 0.03f
        staffAng = ps.staff + sin(clock * 5f) * 0.32f * ps.fiddle + sin(clock * 1.4f) * 0.025f

        lHandX = -SHOULDER_X + cos(lArmAng) * ARM_LEN
        lHandY = SHOULDER_Y + sin(lArmAng) * ARM_LEN
        rHandX = SHOULDER_X + cos(rArmAng) * ARM_LEN
        rHandY = SHOULDER_Y + sin(rArmAng) * ARM_LEN
        val sx = cos(staffAng)
        val sy = sin(staffAng)
        tipX = rHandX + sx * staffLen()
        tipY = rHandY + sy * staffLen()
        staffBotX = rHandX - sx * staffBack()
        staffBotY = rHandY - sy * staffBack()

        bodyMatrix.reset()
        bodyMatrix.setTranslate(x, y)
        bodyMatrix.preScale(scale, scale)
        bodyMatrix.preConcat(localBodyMatrix())

        mapPts[0] = tipX; mapPts[1] = tipY
        bodyMatrix.mapPoints(mapPts)
        tipScreenX = mapPts[0]; tipScreenY = mapPts[1]
        mapPts[0] = lHandX; mapPts[1] = lHandY - 26f
        bodyMatrix.mapPoints(mapPts)
        palmScreenX = mapPts[0]; palmScreenY = mapPts[1]
        mapPts[0] = 0f; mapPts[1] = HEAD_CY
        bodyMatrix.mapPoints(mapPts)
        headScreenX = mapPts[0]; headScreenY = mapPts[1]
    }

    private fun updateEmitters() {
        if (phase == Phase.FALLEN) emitFallParticles()
        val colors = skin.sparks
        val idleRate = if (auraBoost > 0.5f) 9 else 18
        if (phase == Phase.MASCOT && Random.nextInt(idleRate) == 0) {
            emit(tipScreenX, tipScreenY, colors, 2.5f)
        }
        // Brasa solta brasas da varinha; Arteiro, bolhinhas da nuvem
        if (phase != Phase.HIDDEN && skin == WizardSkin.RED && Random.nextInt(14) == 0) {
            spawn(tipScreenX + (Random.nextFloat() - 0.5f) * 14f * scale, tipScreenY, (Random.nextFloat() - 0.5f) * 1.2f * scale, -2.2f * scale, colors, 2)
        }
        if (phase != Phase.HIDDEN && skin == WizardSkin.PURPLE && Random.nextInt(24) == 0) {
            spawn(x + (Random.nextFloat() - 0.5f) * 200f * scale, y + 10f * scale, (Random.nextFloat() - 0.5f) * 0.8f * scale, -1.4f * scale, colors, 3)
        }
        if (phase != Phase.HIDDEN && skin == WizardSkin.AQUA) {
            // bolhas subindo da nuvem e gotinhas pingando do orbe do cajado
            if (Random.nextInt(16) == 0)
                spawn(x + (Random.nextFloat() - 0.5f) * 220f * scale, y + 14f * scale, (Random.nextFloat() - 0.5f) * 0.6f * scale, -1.2f * scale, colors, 3)
            if (Random.nextInt(26) == 0)
                spawn(tipScreenX + (Random.nextFloat() - 0.5f) * 10f * scale, tipScreenY + 8f * scale, 0f, 0.6f * scale, colors, 4)
        }
        if (pose.palmMagic > 0.5f && Random.nextInt(4) == 0) {
            emit(palmScreenX + (Random.nextFloat() - 0.5f) * 30f * scale, palmScreenY, colors, 2.2f)
        }
        if (phase == Phase.CASTING && castT in REACT_END..LAUNCH_AT && Random.nextInt(2) == 0) {
            val a = Random.nextFloat() * 2f * PI.toFloat()
            val r = 90f * scale
            spawn(tipScreenX + cos(a) * r, tipScreenY + sin(a) * r, -cos(a) * 3.2f * scale, -sin(a) * 3.2f * scale, colors, -1)
        }
        if ((phase == Phase.PRESENTING || phase == Phase.RETURNING) && Random.nextInt(3) == 0) {
            val speed = hypot(vx, vy)
            if (speed > 60f * scale) emit(x + (Random.nextFloat() - 0.5f) * 160f * scale, y + 30f * scale, colors, 1.5f)
        }
        if (pose.anger > 0.5f && Random.nextInt(6) == 0) {
            // fumacinha de raiva saindo do chapéu
            spawn(headScreenX + (Random.nextFloat() - 0.5f) * 90f * scale, headScreenY - 140f * scale, 0f, -1.6f * scale,
                intArrayOf(0xFFFF6A5A.toInt(), 0xFFFFB0A0.toInt()), 1)
        }
    }

    private fun emit(cx: Float, cy: Float, colors: IntArray, speed: Float) {
        val a = Random.nextFloat() * 2f * PI.toFloat()
        spawn(cx, cy, cos(a) * speed * 0.5f * scale, -speed * scale * (0.5f + Random.nextFloat() * 0.5f), colors, -1)
    }

    private fun defaultShape(): Int = when (skin) {
        WizardSkin.RED -> if (Random.nextInt(3) == 0) 0 else 2
        WizardSkin.BLUE -> if (Random.nextInt(4) == 0) 1 else 0
        WizardSkin.PURPLE -> if (Random.nextInt(3) == 0) 3 else 0
        WizardSkin.AQUA -> when (Random.nextInt(3)) { 0 -> 3; 1 -> 4; else -> 0 }  // bolhas, gotas e brilhos
    }

    private fun spawn(cx: Float, cy: Float, vx0: Float, vy0: Float, colors: IntArray, shape: Int) {
        for (i in 0 until pCount) {
            if (plife[i] > 0f) continue
            px[i] = cx; py[i] = cy; pvx[i] = vx0; pvy[i] = vy0
            plife[i] = 0.6f + Random.nextFloat() * 0.4f
            psize[i] = (6f + Random.nextFloat() * 9f) * scale
            pcol[i] = colors[Random.nextInt(colors.size)]
            pshape[i] = if (shape < 0) defaultShape() else shape
            return
        }
    }

    private fun burst(cx: Float, cy: Float, count: Int, speed: Float) {
        var spawned = 0
        val colors = skin.sparks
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
            pshape[i] = if (Random.nextInt(2) == 0) 0 else defaultShape()
            spawned++
        }
    }

    private fun updateParticles() {
        for (i in 0 until pCount) {
            if (plife[i] <= 0f) continue
            px[i] += pvx[i]
            py[i] += pvy[i]
            pvx[i] *= 0.96f
            pvy[i] = when (pshape[i]) {
                2, 3 -> pvy[i] * 0.985f - 0.01f * scale          // brasas e bolhas sobem
                4 -> pvy[i] * 0.99f + 0.09f * scale              // gotas caem
                5 -> pvy[i] * 0.92f - 0.02f * scale              // fiapos de nuvem freiam e sobem devagar
                else -> pvy[i] * 0.96f + 0.04f * scale
            }
            if (pshape[i] == 3) px[i] += sin(clock * 5f + i) * 0.6f * scale
            if (pshape[i] == 5) pvx[i] *= 0.95f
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
        canvas.save()
        canvas.translate(x, y)
        canvas.scale(scale, scale)

        // aura própria (sempre sutil; forte na vitrine)
        val pulse = 0.8f + 0.2f * sin(clock * 2.1f)
        val auraA = ((40f + 140f * auraBoost) * pulse + 50f * (ps.glow - 0.35f).coerceAtLeast(0f)).toInt().coerceIn(0, 200)
        softGlow(canvas, 0f, -190f, 250f + 40f * auraBoost, skin.glow, auraA)

        drawSummonRing(canvas)
        drawCloudLayer(canvas, front = false)

        if (ps.anger > 0.05f) {
            val pulseA = 0.7f + 0.3f * sin(clock * 9f)
            softGlow(canvas, 0f, -150f, 230f + 30f * pulseA, 0xFFFF3355.toInt(), (150f * ps.anger * pulseA).toInt().coerceIn(0, 255))
        }

        canvas.save()
        canvas.concat(localBodyMatrix())
        if (ps.shiver > 0.02f) canvas.translate(sin(clock * 47f) * 2.2f * ps.shiver, 0f)
        drawBody(canvas)
        canvas.restore()

        drawCloudLayer(canvas, front = true)
        if (ps.sit > 0.25f) {
            canvas.save()
            canvas.concat(localBodyMatrix())
            drawDanglingFeet(canvas, smoothstep(0.25f, 0.7f, ps.sit))
            canvas.restore()
        }

        if (ps.zzz > 0.05f) drawZzz(canvas, ps.zzz)
        drawOrbitSparkles(canvas)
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

    // ---------------------------------------------------------------- primitivas de tinta

    /** Preenche [p] com [color], aplica [shading] recortado na forma e contorna com tinta. */
    private inline fun inked(canvas: Canvas, p: Path, color: Int, w: Float = INK, shading: () -> Unit = {}) {
        fill.shader = null
        fill.color = color
        canvas.drawPath(p, fill)
        canvas.save()
        canvas.clipPath(p)
        shading()
        canvas.restore()
        stroke.shader = null
        stroke.color = skin.ink
        stroke.strokeWidth = w
        canvas.drawPath(p, stroke)
    }

    private fun inkCircle(canvas: Canvas, cx: Float, cy: Float, r: Float, color: Int, w: Float = INK) {
        fill.shader = null
        fill.color = color
        canvas.drawCircle(cx, cy, r, fill)
        stroke.color = skin.ink
        stroke.strokeWidth = w
        canvas.drawCircle(cx, cy, r, stroke)
    }

    private fun inkLine(canvas: Canvas, p: Path, w: Float, color: Int = skin.ink) {
        stroke.shader = null
        stroke.color = color
        stroke.strokeWidth = w
        canvas.drawPath(p, stroke)
    }

    // ---------------------------------------------------------------- nuvem

    private fun drawCloudBack(canvas: Canvas) {
        val pulse = 0.75f + 0.25f * sin(clock * 2.4f)
        canvas.save()
        canvas.scale(1f, 0.38f)
        softGlow(canvas, 0f, 120f, 170f, skin.glow, (110 * pulse).toInt())
        canvas.restore()

        val back = cloudBackPath()
        fill.shader = null
        fill.color = CLOUD_BACK
        canvas.drawPath(back, fill)
        canvas.save()
        canvas.clipPath(back)
        fill.color = CLOUD_BACK_SHADE
        rect.set(-140f, 8f, 140f, 80f)
        canvas.drawOval(rect, fill)
        canvas.restore()
        stroke.color = CLOUD_INK
        stroke.strokeWidth = 5f
        canvas.drawPath(back, stroke)

        // fiapos soltos que flutuam
        for (i in 0 until 2) {
            val side = if (i == 0) -1f else 1f
            val wob = sin(clock * 1.8f + i * 2f) * 5f
            rect.set(side * 128f - 20f + wob, 30f + wob * 0.4f, side * 128f + 20f + wob, 44f + wob * 0.4f)
            fill.color = CLOUD_BACK
            canvas.drawOval(rect, fill)
            stroke.strokeWidth = 3.5f
            canvas.drawOval(rect, stroke)
        }
    }

    private fun drawCloudFront(canvas: Canvas) {
        val front = cloudFrontPath()
        fill.shader = null
        fill.color = Color.WHITE
        canvas.drawPath(front, fill)
        canvas.save()
        canvas.clipPath(front)
        // sombra macia na parte de baixo + reflexo colorido da aura
        fill.color = CLOUD_SHADE
        rect.set(-150f, 30f, 150f, 100f)
        canvas.drawOval(rect, fill)
        fill.color = withAlpha(skin.glow, 50)
        rect.set(-120f, 44f, 120f, 90f)
        canvas.drawOval(rect, fill)
        canvas.restore()
        stroke.color = CLOUD_INK
        stroke.strokeWidth = 5f
        canvas.drawPath(front, stroke)

        // brilhos de luz nos gomos
        stroke.color = Color.WHITE
        stroke.strokeWidth = 5f
        rect.set(-86f, 6f, -50f, 40f); canvas.drawArc(rect, 200f, 70f, false, stroke)
        rect.set(-40f, 10f, -2f, 46f); canvas.drawArc(rect, 205f, 70f, false, stroke)
        rect.set(12f, 10f, 50f, 46f); canvas.drawArc(rect, 210f, 60f, false, stroke)

        for (i in 0 until 3) {
            val tw = 0.5f + 0.5f * sin(clock * 3.3f + i * 2.1f)
            fill.color = withAlpha(skin.sparks[i % skin.sparks.size], (220 * tw).toInt())
            drawSparkle(canvas, -70f + i * 70f + sin(clock + i) * 6f, 26f + (i % 2) * 12f, 5f + 4f * tw)
        }
        if (skin == WizardSkin.AQUA) drawCloudWater(canvas)
    }

    /** Nuvem do Maré: faixa de onda na base e gotas que pingam e voltam a se formar. */
    private fun drawCloudWater(canvas: Canvas) {
        val s = skin
        val front = cloudFrontPath()
        canvas.save()
        canvas.clipPath(front)
        path2.reset()
        val base = 62f
        path2.moveTo(-170f, base)
        var xx = -170f
        while (xx < 170f) {
            val k = xx + 30f
            path2.quadTo(xx + 15f, base - 12f + sin(clock * 3f + xx * 0.05f) * 4f, k, base)
            xx = k
        }
        path2.lineTo(170f, 140f); path2.lineTo(-170f, 140f); path2.close()
        fill.color = withAlpha(s.light, 150)
        canvas.drawPath(path2, fill)
        canvas.restore()
        // gotas penduradas na borda de baixo
        for (i in 0 until 3) {
            val ph = (clock * 0.55f + i * 0.37f) % 1f
            val gx = -70f + i * 70f
            val gy = 78f + (if (ph > 0.7f) (ph - 0.7f) / 0.3f * 60f else 0f)
            val r = 5f + 4f * min(1f, ph / 0.7f)
            val a = if (ph > 0.7f) ((1f - (ph - 0.7f) / 0.3f) * 255f).toInt() else 255
            dropPath(path2, gx, gy, r)
            fill.color = withAlpha(s.light, a)
            canvas.drawPath(path2, fill)
            stroke.color = withAlpha(CLOUD_INK, a)
            stroke.strokeWidth = 3f
            canvas.drawPath(path2, stroke)
            fill.color = withAlpha(Color.WHITE, a)
            canvas.drawCircle(gx - r * 0.3f, gy - r * 0.1f, r * 0.3f, fill)
        }
    }

    // ---------------------------------------------------------------- corpo

    private fun drawBody(canvas: Canvas) {
        val ps = pose
        drawCapeBack(canvas)

        val legK = 1f - 0.75f * ps.sit
        for (side in intArrayOf(-1, 1)) {
            // na queda as pernas se debatem: abrem, encolhem e esticam fora de fase
            val kick = sin(clock * 17f + side * 1.9f) * ps.flail
            val cx = side * (28f + 8f * ps.flail) + kick * 7f
            val top = -50f
            val len = 36f * legK + kick * 11f
            drawSock(canvas, cx, top, len, 255)
            if (ps.sit < 0.6f) drawShoe(canvas, cx, top + len + 6f, side.toFloat(), 1f - smoothstep(0.3f, 0.6f, ps.sit))
        }

        drawRobe(canvas)
        drawCollar(canvas)

        if (ps.think < 0.5f) drawArm(canvas, -SHOULDER_X, SHOULDER_Y, lHandX, lHandY, false)
        drawStaff(canvas)
        drawArm(canvas, SHOULDER_X, SHOULDER_Y, rHandX, rHandY, true)
        if (ps.palmMagic > 0.02f) drawPalmMagic(canvas, ps.palmMagic)

        drawHead(canvas)
        if (ps.think >= 0.5f) drawArm(canvas, -SHOULDER_X, SHOULDER_Y, lHandX, lHandY, false)
    }

    /** Capa / cachecol atrás do corpo, com ondulação e atraso ao se mover. */
    private fun drawCapeBack(canvas: Canvas) {
        val s = skin
        val wave = sin(clock * 2.6f) * 6f
        val fl = capeFlow
        path.reset()
        path.moveTo(-46f, -156f)
        path.cubicTo(-96f, -120f, -128f + fl * 0.6f, -70f, -134f + fl + wave, -18f)
        when (s) {
            WizardSkin.RED -> {
                // barra em labaredas
                path.lineTo(-104f + fl, -34f + wave * 0.5f)
                path.lineTo(-84f + fl * 0.8f, -12f)
                path.lineTo(-60f + fl * 0.6f, -30f)
            }
            WizardSkin.BLUE -> path.quadTo(-100f + fl, -4f, -60f + fl * 0.5f, -16f)
            WizardSkin.PURPLE -> {
                path.quadTo(-118f + fl, 2f, -96f + fl * 0.8f, -14f)
                path.quadTo(-80f + fl * 0.7f, 0f, -60f + fl * 0.6f, -18f)
            }
            WizardSkin.AQUA -> {
                // barra em ondas que "quebram" para fora
                path.quadTo(-140f + fl, 4f, -112f + fl * 0.9f, -8f + wave * 0.4f)
                path.quadTo(-100f + fl * 0.8f, -26f, -86f + fl * 0.8f, -10f)
                path.quadTo(-74f + fl * 0.7f, 4f, -60f + fl * 0.6f, -16f)
            }
        }
        path.lineTo(60f + fl * 0.6f, -18f)
        when (s) {
            WizardSkin.RED -> {
                path.lineTo(84f + fl * 0.8f, -12f)
                path.lineTo(104f + fl, -34f - wave * 0.5f)
            }
            WizardSkin.BLUE -> path.quadTo(100f + fl, -4f, 134f + fl - wave, -18f)
            WizardSkin.PURPLE -> {
                path.quadTo(80f + fl * 0.7f, 0f, 96f + fl * 0.8f, -14f)
                path.quadTo(118f + fl, 2f, 134f + fl - wave, -18f)
            }
            WizardSkin.AQUA -> {
                path.quadTo(74f + fl * 0.7f, 4f, 86f + fl * 0.8f, -10f)
                path.quadTo(100f + fl * 0.8f, -26f, 112f + fl * 0.9f, -8f - wave * 0.4f)
                path.quadTo(140f + fl, 4f, 134f + fl - wave, -18f)
            }
        }
        path.lineTo(134f + fl - wave, -18f)
        path.cubicTo(128f + fl * 0.6f, -70f, 96f, -120f, 46f, -156f)
        path.close()
        inked(canvas, path, s.lining) {
            // lado de dentro em sombra
            fill.color = withAlpha(s.ink, 60)
            rect.set(-30f, -170f, 170f, 10f)
            canvas.drawOval(rect, fill)
        }

        if (s == WizardSkin.RED) {
            // pontas do cachecol tremulando para trás
            val sw = sin(clock * 4.2f) * 8f
            path.reset()
            path.moveTo(30f, -160f)
            path.cubicTo(70f + fl, -164f + sw, 100f + fl * 1.4f, -150f - sw, 128f + fl * 1.8f, -168f + sw)
            path.lineTo(122f + fl * 1.8f, -142f + sw)
            path.cubicTo(96f + fl * 1.4f, -130f - sw, 70f + fl, -140f + sw, 36f, -138f)
            path.close()
            inked(canvas, path, s.lining, 5f)
        }
    }

    private fun drawSock(canvas: Canvas, cx: Float, top: Float, len: Float, alpha: Int) {
        val s = skin
        val a = colorA(s.ink, alpha)
        val (c1, c2) = when (s) {
            WizardSkin.RED -> s.ink to s.lining
            WizardSkin.BLUE -> 0xFFE4EEFF.toInt() to 0xFFE4EEFF.toInt()
            WizardSkin.PURPLE -> s.ink to s.lining
            WizardSkin.AQUA -> s.trim to s.lining
        }
        val n = 4
        for (i in 0 until n) {
            fill.color = colorA(if (i % 2 == 0) c1 else c2, alpha)
            val y0 = top + i * len / n
            canvas.drawRect(cx - 10f, y0, cx + 10f, y0 + len / n + 0.5f, fill)
        }
        stroke.color = a
        stroke.strokeWidth = 4f
        canvas.drawRect(cx - 10f, top, cx + 10f, top + len, stroke)
    }

    private fun drawShoe(canvas: Canvas, cx: Float, cy: Float, side: Float, a: Float) {
        if (a <= 0.01f) return
        val s = skin
        val al = (255 * a).toInt()
        val shoe = when (s) {
            WizardSkin.RED -> 0xFF5A2A1E.toInt()
            WizardSkin.BLUE -> 0xFF1F2F70.toInt()
            WizardSkin.PURPLE -> 0xFF3B1866.toInt()
            WizardSkin.AQUA -> 0xFF0D4F7E.toInt()
        }
        path.reset()
        when (s) {
            WizardSkin.BLUE -> {
                // botinha arredondada
                rect.set(cx - 22f + side * 4f, cy - 14f, cx + 22f + side * 4f, cy + 10f)
                path.addRoundRect(rect, 12f, 12f, Path.Direction.CW)
            }
            WizardSkin.AQUA -> {
                // sapatilha em formato de nadadeira
                path.moveTo(cx - side * 16f, cy + 10f)
                path.quadTo(cx - side * 20f, cy - 14f, cx + side * 2f, cy - 12f)
                path.quadTo(cx + side * 30f, cy - 8f, cx + side * 36f, cy + 2f)
                path.quadTo(cx + side * 30f, cy + 6f, cx + side * 32f, cy + 12f)
                path.quadTo(cx + side * 10f, cy + 14f, cx - side * 16f, cy + 10f)
                path.close()
            }
            else -> {
                // bico pontudo enrolado (o do Arteiro é bem comprido)
                val reach = if (s == WizardSkin.PURPLE) 40f else 30f
                path.moveTo(cx - side * 18f, cy + 10f)
                path.quadTo(cx - side * 22f, cy - 14f, cx, cy - 13f)
                path.quadTo(cx + side * (reach - 6f), cy - 10f, cx + side * reach, cy - 22f)
                path.quadTo(cx + side * (reach + 6f), cy + 6f, cx + side * 10f, cy + 10f)
                path.close()
            }
        }
        fill.color = colorA(shoe, al)
        canvas.drawPath(path, fill)
        stroke.color = colorA(s.ink, al)
        stroke.strokeWidth = 4.5f
        canvas.drawPath(path, stroke)
        // brilho + detalhe
        fill.color = colorA(Color.WHITE, (al * 0.35f).toInt())
        rect.set(cx - 12f, cy - 10f, cx + 4f, cy - 4f)
        canvas.drawOval(rect, fill)
        if (s == WizardSkin.PURPLE) {
            fill.color = colorA(s.trim, al)
            canvas.drawCircle(cx + side * 40f, cy - 24f, 5f, fill)
            canvas.drawCircle(cx + side * 40f, cy - 24f, 5f, stroke.apply { strokeWidth = 3f })
        } else if (s == WizardSkin.RED) {
            fill.color = colorA(s.trim, al)
            rect.set(cx - 6f, cy - 9f, cx + 6f, cy + 1f)
            canvas.drawRoundRect(rect, 2f, 2f, fill)
        }
    }

    private fun drawDanglingFeet(canvas: Canvas, a: Float) {
        val kick = pose.kick
        for (side in intArrayOf(-1, 1)) {
            val swing = sin(clock * 3.4f + side * 1.6f) * 7f * kick
            val cx = side * 30f
            val cy = 2f + swing
            drawSock(canvas, cx, cy - 34f, 32f, (255 * a).toInt())
            drawShoe(canvas, cx, cy + 2f, side.toFloat(), a)
        }
    }

    /** Túnica com barra própria de cada mago, sombreamento e detalhes bordados. */
    private fun drawRobe(canvas: Canvas) {
        val s = skin
        path.reset()
        path.moveTo(-50f, -156f)
        path.lineTo(50f, -156f)
        path.quadTo(88f, -96f, 104f, -36f)
        when (s) {
            WizardSkin.RED -> {
                // barra em chamas (zigue-zague arredondado)
                val xs = floatArrayOf(104f, 70f, 36f, 0f, -36f, -70f, -104f)
                for (i in 1 until xs.size) {
                    val mx = (xs[i - 1] + xs[i]) / 2f
                    path.quadTo(mx + 6f, -12f, xs[i], -32f + (if (i % 2 == 0) 0f else 4f))
                }
            }
            WizardSkin.BLUE -> path.quadTo(0f, -12f, -104f, -36f)
            WizardSkin.PURPLE -> {
                val xs = floatArrayOf(104f, 62f, 21f, -21f, -62f, -104f)
                for (i in 1 until xs.size) {
                    val mx = (xs[i - 1] + xs[i]) / 2f
                    path.quadTo(mx, -6f, xs[i], -30f)
                }
            }
            WizardSkin.AQUA -> {
                // barra de ondas com cristas enroladas (balançam devagar)
                val xs = floatArrayOf(104f, 52f, 0f, -52f, -104f)
                for (i in 1 until xs.size) {
                    val sw = sin(clock * 2f + i) * 3f
                    path.quadTo(xs[i - 1] - 8f, -6f + sw, (xs[i - 1] + xs[i]) / 2f, -20f)
                    path.quadTo(xs[i] + 10f, -36f - sw, xs[i], -30f)
                }
            }
        }
        path.quadTo(-88f, -96f, -50f, -156f)
        path.close()
        inked(canvas, path, s.main) {
            // sombra do lado direito + luz na borda esquerda
            fill.color = s.dark
            path2.reset()
            path2.moveTo(30f, -160f)
            path2.quadTo(54f, -90f, 46f, -10f)
            path2.lineTo(130f, -10f)
            path2.lineTo(130f, -160f)
            path2.close()
            canvas.drawPath(path2, fill)
            fill.color = s.light
            path2.reset()
            path2.moveTo(-52f, -160f)
            path2.quadTo(-92f, -96f, -104f, -30f)
            path2.lineTo(-86f, -30f)
            path2.quadTo(-74f, -100f, -40f, -160f)
            path2.close()
            canvas.drawPath(path2, fill)
            drawRobeDetails(canvas)
        }
        // dobras do tecido
        path2.reset(); path2.moveTo(-26f, -118f); path2.quadTo(-38f, -80f, -40f, -44f)
        inkLine(canvas, path2, 3.5f, withAlpha(s.ink, 150))
        path2.reset(); path2.moveTo(22f, -112f); path2.quadTo(34f, -78f, 34f, -44f)
        inkLine(canvas, path2, 3.5f, withAlpha(s.ink, 150))
    }

    private fun drawRobeDetails(canvas: Canvas) {
        val s = skin
        when (s) {
            WizardSkin.RED -> {
                // faixa dourada na barra + bordados de chama
                stroke.color = s.trim
                stroke.strokeWidth = 7f
                path2.reset(); path2.moveTo(-110f, -46f); path2.quadTo(0f, -26f, 110f, -46f)
                canvas.drawPath(path2, stroke)
                fill.color = s.lining
                drawFlame(canvas, -62f, -74f, 13f, 0f)
                drawFlame(canvas, 58f, -66f, 11f, 1f)
                // cinto
                fill.color = s.ink
                rect.set(-60f, -104f, 60f, -90f)
                canvas.drawRect(rect, fill)
                inkRoundRect(canvas, -11f, -108f, 11f, -86f, 4f, s.trim)
            }
            WizardSkin.BLUE -> {
                // costura central com botões prateados + constelação bordada
                stroke.color = s.trim
                stroke.strokeWidth = 4f
                canvas.drawLine(0f, -150f, 0f, -24f, stroke)
                stroke.strokeWidth = 6f
                path2.reset(); path2.moveTo(-108f, -44f); path2.quadTo(0f, -20f, 108f, -44f)
                canvas.drawPath(path2, stroke)
                for (i in 0 until 3) inkCircle(canvas, 0f, -132f + i * 30f, 5.5f, s.trim, 3f)
                stroke.color = withAlpha(s.lining, 170)
                stroke.strokeWidth = 2.5f
                canvas.drawLine(-70f, -96f, -50f, -76f, stroke)
                canvas.drawLine(-50f, -76f, -66f, -56f, stroke)
                canvas.drawLine(48f, -104f, 66f, -84f, stroke)
                fill.color = s.lining
                drawSparkle(canvas, -70f, -96f, 7f)
                drawSparkle(canvas, -50f, -76f, 5f)
                drawSparkle(canvas, -66f, -56f, 6f)
                drawSparkle(canvas, 48f, -104f, 5f)
                drawSparkle(canvas, 66f, -84f, 7f)
            }
            WizardSkin.PURPLE -> {
                // estrelas e lua menta + remendo costurado
                fill.color = s.trim
                drawStar(canvas, -64f, -88f, 11f, -0.2f)
                drawStar(canvas, 62f, -70f, 9f, 0.3f)
                drawMoon(canvas, -40f, -52f, 9f, s.trim)
                inkRoundRect(canvas, 26f, -60f, 58f, -32f, 4f, s.light)
                stroke.color = s.ink
                stroke.strokeWidth = 2.5f
                for (i in 0 until 3) {
                    val xx = 32f + i * 10f
                    canvas.drawLine(xx, -63f, xx + 4f, -57f, stroke)
                    canvas.drawLine(xx, -35f, xx + 4f, -29f, stroke)
                }
                // faixa de babado na cintura
                fill.color = s.lining
                rect.set(-56f, -106f, 56f, -92f)
                canvas.drawRoundRect(rect, 6f, 6f, fill)
            }
            WizardSkin.AQUA -> {
                // espuma branca ondulada acima da barra + ondas bordadas + faixa de pérolas
                stroke.color = s.lining
                stroke.strokeWidth = 7f
                path2.reset()
                path2.moveTo(-112f, -52f)
                var xx = -112f
                while (xx < 112f) {
                    path2.quadTo(xx + 14f, -62f + sin(clock * 2.4f + xx * 0.04f) * 3f, xx + 28f, -52f)
                    xx += 28f
                }
                canvas.drawPath(path2, stroke)
                stroke.color = withAlpha(s.trim, 200)
                stroke.strokeWidth = 4f
                for (w in intArrayOf(-1, 1)) {
                    val cx = w * 54f
                    val cy = -80f + (if (w > 0) 10f else 0f)
                    rect.set(cx - 16f, cy - 12f, cx + 4f, cy + 8f)
                    canvas.drawArc(rect, 160f, 220f, false, stroke)
                    canvas.drawLine(cx + 4f, cy - 2f, cx + 18f, cy + 6f, stroke)
                }
                fill.color = s.dark
                rect.set(-58f, -106f, 58f, -92f)
                canvas.drawRoundRect(rect, 6f, 6f, fill)
                for (i in 0 until 5) inkCircle(canvas, -40f + i * 20f, -99f, 5.5f, s.trim, 2.5f)
            }
        }
    }

    private fun drawCollar(canvas: Canvas) {
        val s = skin
        when (s) {
            WizardSkin.RED -> {
                for (side in intArrayOf(-1, 1)) {
                    path.reset()
                    path.moveTo(side * 8f, -150f)
                    path.lineTo(side * 84f, -178f)
                    path.quadTo(side * 66f, -156f, side * 48f, -146f)
                    path.close()
                    inked(canvas, path, s.lining, 5f)
                }
            }
            WizardSkin.BLUE -> {
                path.reset()
                rect.set(-62f, -172f, 62f, -138f)
                path.addOval(rect, Path.Direction.CW)
                inked(canvas, path, s.trim, 5f) {
                    fill.color = s.lining
                    rect.set(-62f, -156f, 62f, -130f)
                    canvas.drawOval(rect, fill)
                }
            }
            WizardSkin.PURPLE -> {
                for (i in 0 until 7) {
                    val cx = -54f + i * 18f
                    val cy = -152f + abs(i - 3) * 2f
                    path.reset()
                    path.addCircle(cx, cy, 13f, Path.Direction.CW)
                    inked(canvas, path, if (i % 2 == 0) s.lining else s.trim, 4f)
                }
            }
            WizardSkin.AQUA -> {
                // gola em concha (leque com nervuras) + pérola
                path.reset()
                path.moveTo(-66f, -146f)
                for (i in 0..6) {
                    val a = PI.toFloat() * (1f - i / 6f)
                    path.lineTo(cos(a) * 66f, -146f - sin(a) * 26f - 6f)
                }
                path.lineTo(66f, -146f)
                path.quadTo(0f, -128f, -66f, -146f)
                path.close()
                inked(canvas, path, s.lining, 5f) {
                    stroke.color = withAlpha(s.ink, 110)
                    stroke.strokeWidth = 3f
                    for (i in 1..5) {
                        val a = PI.toFloat() * (1f - i / 6f)
                        canvas.drawLine(0f, -136f, cos(a) * 60f, -146f - sin(a) * 22f, stroke)
                    }
                }
                inkCircle(canvas, 0f, -138f, 8f, s.trim, 3.5f)
            }
        }
    }

    private fun drawArm(canvas: Canvas, sx: Float, sy: Float, hx: Float, hy: Float, staffHand: Boolean) {
        val s = skin
        val dx = hx - sx
        val dy = hy - sy
        val len = hypot(dx, dy).coerceAtLeast(1f)
        val nx = -dy / len
        val ny = dx / len
        val cuffX = sx + dx * 0.78f
        val cuffY = sy + dy * 0.78f
        // manga em sino (arredondada)
        path.reset()
        path.moveTo(sx + nx * 16f, sy + ny * 16f)
        path.quadTo(sx + dx * 0.5f + nx * 20f, sy + dy * 0.5f + ny * 20f, cuffX + nx * 22f, cuffY + ny * 22f)
        path.quadTo(cuffX + dx * 0.08f, cuffY + dy * 0.08f, cuffX - nx * 22f, cuffY - ny * 22f)
        path.quadTo(sx + dx * 0.5f - nx * 16f, sy + dy * 0.5f - ny * 16f, sx - nx * 16f, sy - ny * 16f)
        path.quadTo(sx - dx * 0.25f, sy - dy * 0.25f, sx + nx * 16f, sy + ny * 16f)
        path.close()
        inked(canvas, path, s.main, 5f) {
            fill.color = s.dark
            path2.reset()
            path2.moveTo(sx, sy)
            path2.lineTo(cuffX, cuffY)
            path2.lineTo(cuffX - nx * 30f, cuffY - ny * 30f)
            path2.lineTo(sx - nx * 30f, sy - ny * 30f)
            path2.close()
            canvas.drawPath(path2, fill)
        }
        // punho
        stroke.color = if (s == WizardSkin.PURPLE) s.lining else s.trim
        stroke.strokeWidth = 7f
        canvas.drawLine(cuffX + nx * 20f, cuffY + ny * 20f, cuffX - nx * 20f, cuffY - ny * 20f, stroke)
        // mão (luvinha redonda + polegar)
        val hr = 13f
        inkCircle(canvas, hx + nx * 9f * (if (staffHand) -1f else 1f), hy + ny * 9f * (if (staffHand) -1f else 1f), 6f, s.skinTone, 3.5f)
        inkCircle(canvas, hx, hy, hr, s.skinTone, 4f)
        fill.color = withAlpha(s.skinShade, 160)
        canvas.drawCircle(hx + 3f, hy + 4f, 7f, fill)
    }

    private fun drawStaff(canvas: Canvas) {
        val s = skin
        val ps = pose
        val deg = Math.toDegrees(staffAng.toDouble()).toFloat() + 90f
        val len = hypot(tipX - staffBotX, tipY - staffBotY)

        canvas.save()
        canvas.translate(staffBotX, staffBotY)
        canvas.rotate(deg)
        path.reset()
        when (s) {
            WizardSkin.PURPLE -> {
                // cajado torto e retorcido
                path.moveTo(-6f, 0f)
                var yy = 0f
                var i = 0
                while (yy > -len + 6f) {
                    val nyy = (yy - 30f).coerceAtLeast(-len + 6f)
                    path.quadTo(if (i % 2 == 0) -11f else -1f, (yy + nyy) / 2f, -6f, nyy)
                    yy = nyy; i++
                }
                path.lineTo(6f, -len + 6f)
                yy = -len + 6f
                i = 0
                while (yy < 0f) {
                    val nyy = (yy + 30f).coerceAtMost(0f)
                    path.quadTo(if (i % 2 == 0) 11f else 1f, (yy + nyy) / 2f, 6f, nyy)
                    yy = nyy; i++
                }
                path.close()
            }
            else -> {
                val w = if (s == WizardSkin.RED) 6.5f else 5.5f
                rect.set(-w, -len, w, 0f)
                path.addRoundRect(rect, w, w, Path.Direction.CW)
            }
        }
        val wood = when (s) {
            WizardSkin.RED -> 0xFF3A1F1A.toInt()
            WizardSkin.BLUE -> 0xFFE4EEFF.toInt()
            WizardSkin.AQUA -> 0xFFF6E7C8.toInt()   // madeira clara de praia
            else -> 0xFF6E4630.toInt()
        }
        inked(canvas, path, wood, 4.5f) {
            fill.color = withAlpha(Color.BLACK, 50)
            canvas.drawRect(1f, -len, 14f, 0f, fill)
            if (s == WizardSkin.AQUA) {
                // faixas de alga enroladas no cabo
                stroke.color = s.lining
                stroke.strokeWidth = 5f
                for (i in 0 until 4) {
                    val yy = -len * (0.25f + i * 0.14f)
                    canvas.drawLine(-8f, yy + 6f, 8f, yy - 6f, stroke)
                }
            }
        }
        // anel perto da mão
        inkRoundRect(canvas, -9f, -staffBack() - 10f, 9f, -staffBack() + 10f, 4f, if (s == WizardSkin.PURPLE) s.lining else s.trim)
        canvas.restore()

        val pulse = 0.75f + 0.25f * sin(clock * 4.2f)
        val g = ps.glow.coerceAtLeast(0f)
        softGlow(canvas, tipX, tipY, 46f + 24f * g, s.glow, (150f * g * pulse).toInt())

        canvas.save()
        canvas.translate(tipX, tipY)
        canvas.rotate(deg)
        when (s) {
            WizardSkin.RED -> {
                // rubi com chama viva
                val fl = sin(clock * 14f) * 3f
                fill.color = 0xFFFF8A1E.toInt()
                drawFlamePath(path, 0f, -14f, 22f + fl, fl)
                inked(canvas, path, 0xFFFF8A1E.toInt(), 4.5f) {
                    fill.color = 0xFFFFE07A.toInt()
                    drawFlamePath(path2, 0f, -10f, 12f + fl * 0.5f, -fl)
                    canvas.drawPath(path2, fill)
                }
                path.reset()
                path.moveTo(0f, -10f); path.lineTo(11f, 2f); path.lineTo(0f, 14f); path.lineTo(-11f, 2f); path.close()
                inked(canvas, path, s.main, 4f) {
                    fill.color = s.light
                    canvas.drawCircle(-4f, -1f, 5f, fill)
                }
            }
            WizardSkin.BLUE -> {
                // suporte em lua crescente + cristal flutuante
                stroke.color = s.ink
                stroke.strokeWidth = 12f
                rect.set(-22f, -58f, 22f, -6f)
                canvas.drawArc(rect, 10f, 160f, false, stroke)
                stroke.color = s.trim
                stroke.strokeWidth = 6f
                canvas.drawArc(rect, 10f, 160f, false, stroke)
                val hover = -36f + sin(clock * 2.6f) * 5f
                path.reset()
                path.moveTo(0f, hover - 22f); path.lineTo(12f, hover); path.lineTo(0f, hover + 16f); path.lineTo(-12f, hover); path.close()
                inked(canvas, path, 0xFF7BE8FF.toInt(), 4f) {
                    fill.color = Color.WHITE
                    path2.reset(); path2.moveTo(0f, hover - 22f); path2.lineTo(-12f, hover); path2.lineTo(0f, hover + 2f); path2.close()
                    canvas.drawPath(path2, fill)
                    fill.color = 0xFF2E8FE0.toInt()
                    path2.reset(); path2.moveTo(0f, hover + 2f); path2.lineTo(12f, hover); path2.lineTo(0f, hover + 16f); path2.close()
                    canvas.drawPath(path2, fill)
                }
            }
            WizardSkin.AQUA -> drawWaterOrb(canvas, s)
            WizardSkin.PURPLE -> {
                // espiral + orbe com redemoinho
                stroke.color = s.ink
                stroke.strokeWidth = 10f
                drawSpiral(canvas, 10f, 4f, 16f)
                stroke.color = 0xFF6E4630.toInt()
                stroke.strokeWidth = 5f
                drawSpiral(canvas, 10f, 4f, 16f)
                val oy = -22f + sin(clock * 3f) * 3f
                inkCircle(canvas, 0f, oy, 14f, s.lining, 4f)
                canvas.save()
                canvas.rotate(clock * 160f, 0f, oy)
                stroke.color = Color.WHITE
                stroke.strokeWidth = 3f
                rect.set(-8f, oy - 8f, 8f, oy + 8f)
                canvas.drawArc(rect, 0f, 200f, false, stroke)
                canvas.restore()
            }
        }
        canvas.restore()
        fill.color = withAlpha(Color.WHITE, (200 * pulse).toInt())
        drawSparkle(canvas, tipX + 10f, tipY - 16f, 6f + 4f * sin(clock * 7f))
    }

    /**
     * Ponta do cajado do Maré: garras de coral segurando um orbe de água viva, com nível de
     * água ondulando por dentro e uma bolha subindo. Brilha mais forte ao conjurar.
     */
    private fun drawWaterOrb(canvas: Canvas, s: WizardSkin) {
        val oy = -30f
        val r = 20f + 3f * conjureGlow
        // garras de coral
        stroke.color = s.ink
        stroke.strokeWidth = 11f
        path2.reset()
        path2.moveTo(-4f, 2f); path2.quadTo(-26f, -8f, -20f, oy + 2f)
        path2.moveTo(4f, 2f); path2.quadTo(26f, -8f, 20f, oy + 2f)
        canvas.drawPath(path2, stroke)
        stroke.color = 0xFFFF8F80.toInt()
        stroke.strokeWidth = 5f
        canvas.drawPath(path2, stroke)
        // orbe
        softGlow(canvas, 0f, oy, 40f + 30f * conjureGlow, s.glow, (110 + 140 * conjureGlow).toInt().coerceIn(0, 255))
        path.reset()
        path.addCircle(0f, oy, r, Path.Direction.CW)
        inked(canvas, path, withAlpha(0xFFBFF4FF.toInt(), 235), 4f) {
            // água dentro do orbe, com superfície ondulando
            fill.color = s.light
            path2.reset()
            val lvl = oy + 2f
            path2.moveTo(-r - 2f, lvl)
            path2.quadTo(-r * 0.5f, lvl - 6f * sin(clock * 4f), 0f, lvl)
            path2.quadTo(r * 0.5f, lvl + 6f * sin(clock * 4f), r + 2f, lvl)
            path2.lineTo(r + 2f, oy + r + 2f); path2.lineTo(-r - 2f, oy + r + 2f); path2.close()
            canvas.drawPath(path2, fill)
            fill.color = s.main
            canvas.drawCircle(4f, oy + r * 0.9f, r * 0.7f, fill)
            val bp = (clock * 0.8f) % 1f
            stroke.color = withAlpha(Color.WHITE, ((1f - bp) * 230).toInt())
            stroke.strokeWidth = 2.5f
            canvas.drawCircle(-5f + sin(clock * 6f) * 3f, oy + r * 0.6f - bp * r * 1.2f, 3.5f, stroke)
        }
        fill.color = withAlpha(Color.WHITE, 220)
        rect.set(-r * 0.6f, oy - r * 0.75f, -r * 0.05f, oy - r * 0.35f)
        canvas.drawOval(rect, fill)
    }

    private fun drawSpiral(canvas: Canvas, r0: Float, cx: Float, cy: Float) {
        path2.reset()
        var first = true
        var a = 0f
        while (a < 4.4f * PI.toFloat()) {
            val r = r0 * (1f - a / (5f * PI.toFloat()))
            val px = cx + cos(a) * r - 4f
            val py = -cy + sin(a) * r - 26f
            if (first) { path2.moveTo(0f, 0f); path2.lineTo(px, py); first = false } else path2.lineTo(px, py)
            a += 0.35f
        }
        canvas.drawPath(path2, stroke)
    }

    private fun drawPalmMagic(canvas: Canvas, a: Float) {
        val s = skin
        val cx = lHandX
        val cy = lHandY - 34f + sin(clock * 3f) * 5f
        softGlow(canvas, cx, cy, 44f * a, s.glow, (190 * a).toInt())
        when (s) {
            WizardSkin.RED -> {
                // bolinha de fogo pulando na mão
                val hop = abs(sin(clock * 6f)) * 18f
                val fl = sin(clock * 16f) * 2f
                drawFlamePath(path, cx, cy - hop + 8f, 20f * a + fl, fl)
                inked(canvas, path, 0xFFFF8A1E.toInt(), 4f) {
                    fill.color = 0xFFFFE07A.toInt()
                    drawFlamePath(path2, cx, cy - hop + 12f, 10f * a, -fl)
                    canvas.drawPath(path2, fill)
                }
            }
            WizardSkin.BLUE -> {
                // anel de runas girando
                canvas.save()
                canvas.translate(cx, cy)
                canvas.scale(1f, 0.45f)
                canvas.rotate(clock * 90f)
                stroke.color = withAlpha(s.glow, (230 * a).toInt())
                stroke.strokeWidth = 4f
                canvas.drawCircle(0f, 0f, 30f * a, stroke)
                for (i in 0 until 6) {
                    canvas.rotate(60f)
                    canvas.drawLine(0f, -30f * a, 0f, -40f * a, stroke)
                }
                canvas.restore()
                fill.color = withAlpha(Color.WHITE, (240 * a).toInt())
                drawSparkle(canvas, cx, cy - 4f, 10f * a)
            }
            WizardSkin.AQUA -> {
                // bolha d'água girando na palma, com gotas em órbita
                canvas.save()
                canvas.translate(cx, cy)
                val wob = sin(clock * 5f) * 0.08f
                canvas.scale(1f + wob, 1f - wob)
                inkCircle(canvas, 0f, 0f, 18f * a, withAlpha(s.light, 220), 3.5f)
                fill.color = withAlpha(Color.WHITE, (220 * a).toInt())
                canvas.drawCircle(-6f * a, -6f * a, 5f * a, fill)
                canvas.restore()
                for (i in 0 until 3) {
                    val ang = clock * 3f + i * 2.094f
                    dropPath(path2, cx + cos(ang) * 32f * a, cy + sin(ang) * 14f * a, 5f * a)
                    fill.color = withAlpha(s.glow, (230 * a).toInt())
                    canvas.drawPath(path2, fill)
                }
            }
            WizardSkin.PURPLE -> {
                // malabares com três orbes
                for (i in 0 until 3) {
                    val ph = (clock * 1.4f + i / 3f) % 1f
                    val ox = cx + (ph - 0.5f) * 56f
                    val oy = cy + 10f - sin(ph * PI.toFloat()) * 50f
                    inkCircle(canvas, ox, oy, 8f * a, if (i == 1) s.trim else s.lining, 3f)
                }
            }
        }
    }

    // ---------------------------------------------------------------- cabeça

    private fun drawHead(canvas: Canvas) {
        val s = skin
        val ps = pose
        val shake = sin(clock * 22f) * 2.2f * ps.laugh
        canvas.save()
        canvas.rotate(ps.headTilt + shake, 0f, -160f)

        drawBackHair(canvas)
        drawEars(canvas)

        path.reset()
        rect.set(-78f, -292f, 78f, -138f)
        path.addOval(rect, Path.Direction.CW)
        inked(canvas, path, s.skinTone, INK) {
            // sombra no lado direito / queixo e sombra do chapéu na testa
            fill.color = s.skinShade
            rect.set(-40f, -270f, 112f, -118f)
            path2.reset()
            path2.addOval(rect, Path.Direction.CW)
            rect.set(-96f, -310f, 62f, -150f)
            clipP.reset()
            clipP.addOval(rect, Path.Direction.CW)
            path2.op(clipP, Path.Op.DIFFERENCE)
            canvas.drawPath(path2, fill)
            fill.color = withAlpha(s.ink, 45)
            rect.set(-80f, -300f, 80f, -244f)
            canvas.drawOval(rect, fill)
        }

        // bochechas
        for (side in intArrayOf(-1, 1)) {
            canvas.save()
            canvas.translate(side * 48f, -180f)
            canvas.scale(20f, 13f)
            shaded.shader = blushShader
            canvas.drawCircle(0f, 0f, 1f, shaded)
            shaded.shader = null
            canvas.restore()
        }
        if (s == WizardSkin.RED) {
            // sardas
            fill.color = withAlpha(0xFFB5583A.toInt(), 170)
            for (side in intArrayOf(-1, 1)) {
                canvas.drawCircle(side * 44f, -186f, 2.6f, fill)
                canvas.drawCircle(side * 54f, -180f, 2.2f, fill)
                canvas.drawCircle(side * 46f, -174f, 2.4f, fill)
            }
        }

        drawEyes(canvas)
        drawNose(canvas)
        drawMouth(canvas)
        if (s == WizardSkin.BLUE) drawBeard(canvas)
        drawFrontHair(canvas)
        if (ps.sweat > 0.05f) drawSweat(canvas, ps.sweat)

        canvas.restore()

        canvas.save()
        canvas.rotate(ps.headTilt + shake * 0.6f + hatSway * 0.35f, 0f, -250f)
        drawHat(canvas)
        canvas.restore()
    }

    private fun drawEars(canvas: Canvas) {
        val s = skin
        for (side in intArrayOf(-1, 1)) {
            path.reset()
            if (s == WizardSkin.PURPLE) {
                // orelhas pontudas
                path.moveTo(side * 70f, -222f)
                path.quadTo(side * 104f, -226f, side * 120f, -234f)
                path.quadTo(side * 100f, -196f, side * 70f, -188f)
                path.close()
            } else if (s == WizardSkin.AQUA) {
                // orelhas em nadadeira (com raios)
                path.moveTo(side * 70f, -226f)
                path.quadTo(side * 100f, -246f, side * 116f, -236f)
                path.quadTo(side * 104f, -222f, side * 114f, -206f)
                path.quadTo(side * 98f, -200f, side * 108f, -186f)
                path.quadTo(side * 86f, -184f, side * 70f, -190f)
                path.close()
            } else {
                path.addCircle(side * 78f, -204f, 15f, Path.Direction.CW)
            }
            inked(canvas, path, if (s == WizardSkin.AQUA) s.lining else s.skinTone, 5f) {
                fill.color = if (s == WizardSkin.AQUA) withAlpha(s.hairShade, 150) else s.skinShade
                canvas.drawCircle(side * 82f, -206f, 7f, fill)
            }
        }
    }

    private fun drawBackHair(canvas: Canvas) {
        val s = skin
        when (s) {
            WizardSkin.RED -> {
                // tufos espetados saindo de baixo do chapéu
                for (side in intArrayOf(-1, 1)) {
                    path.reset()
                    path.moveTo(side * 60f, -270f)
                    path.lineTo(side * 108f, -262f)
                    path.lineTo(side * 82f, -244f)
                    path.lineTo(side * 112f, -226f)
                    path.lineTo(side * 80f, -216f)
                    path.lineTo(side * 98f, -196f)
                    path.lineTo(side * 66f, -204f)
                    path.close()
                    inked(canvas, path, s.hair, 5f) {
                        fill.color = s.hairShade
                        canvas.drawRect(side * 60f - 60f, -230f, side * 60f + 60f, -190f, fill)
                    }
                }
            }
            WizardSkin.BLUE -> {
                for (side in intArrayOf(-1, 1)) {
                    path.reset()
                    rect.set(side * 74f - 22f, -266f, side * 74f + 22f, -196f)
                    path.addOval(rect, Path.Direction.CW)
                    inked(canvas, path, s.hair, 5f) {
                        fill.color = s.hairShade
                        rect.set(side * 74f - 22f, -226f, side * 74f + 22f, -190f)
                        canvas.drawOval(rect, fill)
                    }
                }
            }
            WizardSkin.PURPLE -> {
                path.reset()
                rect.set(-96f, -284f, 96f, -176f)
                path.addRoundRect(rect, 60f, 60f, Path.Direction.CW)
                inked(canvas, path, s.hair, 5f)
            }
            WizardSkin.AQUA -> {
                // cabelo de espuma do mar: cachos em onda caindo pelos lados
                val sw = sin(clock * 2f) * 3f
                path.reset()
                path.moveTo(-84f, -276f)
                path.quadTo(-112f, -240f, -98f + sw, -206f)
                path.quadTo(-118f + sw, -188f, -100f + sw, -164f)
                path.quadTo(-84f, -176f, -74f, -190f)
                path.lineTo(74f, -190f)
                path.quadTo(84f, -176f, 100f - sw, -164f)
                path.quadTo(118f - sw, -188f, 98f - sw, -206f)
                path.quadTo(112f, -240f, 84f, -276f)
                path.close()
                inked(canvas, path, s.hair, 5f) {
                    fill.color = s.hairShade
                    canvas.drawRect(-130f, -200f, 130f, -150f, fill)
                }
            }
        }
    }

    private fun drawFrontHair(canvas: Canvas) {
        val s = skin
        when (s) {
            WizardSkin.RED -> {
                // franja espetada
                path.reset()
                path.moveTo(-62f, -270f)
                path.lineTo(-48f, -236f)
                path.lineTo(-30f, -258f)
                path.lineTo(-12f, -230f)
                path.lineTo(6f, -256f)
                path.lineTo(26f, -232f)
                path.lineTo(42f, -258f)
                path.lineTo(60f, -240f)
                path.lineTo(66f, -272f)
                path.close()
                inked(canvas, path, s.hair, 5f) {
                    fill.color = s.hairShade
                    canvas.drawRect(-70f, -252f, 70f, -220f, fill)
                }
            }
            WizardSkin.PURPLE -> {
                // franja em onda caindo de lado (misteriosa)
                path.reset()
                path.moveTo(-70f, -266f)
                path.quadTo(-30f, -244f, 10f, -250f)
                path.quadTo(46f, -256f, 72f, -226f)
                path.quadTo(70f, -250f, 56f, -270f)
                path.close()
                inked(canvas, path, s.hair, 5f) {
                    fill.color = s.light
                    rect.set(-10f, -266f, 40f, -254f)
                    canvas.drawOval(rect, fill)
                }
            }
            WizardSkin.AQUA -> {
                // franja em onda com crista enrolada
                path.reset()
                path.moveTo(-70f, -268f)
                path.quadTo(-62f, -236f, -36f, -240f)
                path.quadTo(-22f, -262f, 0f, -244f)
                path.quadTo(18f, -228f, 34f, -244f)
                path.quadTo(46f, -262f, 66f, -238f)
                path.quadTo(70f, -256f, 64f, -272f)
                path.close()
                inked(canvas, path, s.hair, 5f) {
                    fill.color = withAlpha(Color.WHITE, 120)
                    rect.set(-40f, -266f, 10f, -254f)
                    canvas.drawOval(rect, fill)
                }
            }
            else -> {}
        }
    }

    private fun drawBeard(canvas: Canvas) {
        val s = skin
        val ps = pose
        val jaw = ps.mouthOpen * 6f
        path.reset()
        path.moveTo(-50f, -164f)
        path.quadTo(-48f, -128f + jaw, -26f, -110f + jaw)
        path.quadTo(-10f, -98f + jaw, 0f, -80f + jaw)
        path.quadTo(10f, -98f + jaw, 26f, -110f + jaw)
        path.quadTo(48f, -128f + jaw, 50f, -164f)
        path.quadTo(30f, -146f, 16f, -150f)
        path.quadTo(0f, -140f + jaw, -16f, -150f)
        path.quadTo(-30f, -146f, -50f, -164f)
        path.close()
        inked(canvas, path, s.hair, 5f) {
            fill.color = s.hairShade
            rect.set(4f, -160f, 70f, -70f)
            canvas.drawOval(rect, fill)
        }
        stroke.color = s.hairShade
        stroke.strokeWidth = 3f
        path2.reset(); path2.moveTo(-18f, -128f + jaw); path2.quadTo(-12f, -112f + jaw, -6f, -100f + jaw); canvas.drawPath(path2, stroke)
        // bigode
        for (side in intArrayOf(-1, 1)) {
            path.reset()
            path.moveTo(0f, -178f)
            path.quadTo(side * 22f, -186f, side * 40f, -172f)
            path.quadTo(side * 30f, -170f, side * 26f, -166f)
            path.quadTo(side * 14f, -174f, 0f, -170f)
            path.close()
            inked(canvas, path, s.hair, 4f)
        }
    }

    private fun drawSweat(canvas: Canvas, a: Float) {
        val slide = (clock * 0.8f) % 1f
        val cx = 66f
        val cy = -246f + slide * 30f
        path.reset()
        path.moveTo(cx, cy - 16f)
        path.quadTo(cx + 12f, cy + 2f, cx, cy + 8f)
        path.quadTo(cx - 12f, cy + 2f, cx, cy - 16f)
        path.close()
        fill.color = withAlpha(0xFFBFEFFF.toInt(), (255 * a).toInt())
        canvas.drawPath(path, fill)
        stroke.color = withAlpha(skin.ink, (255 * a).toInt())
        stroke.strokeWidth = 3.5f
        canvas.drawPath(path, stroke)
        fill.color = withAlpha(Color.WHITE, (230 * a).toInt())
        canvas.drawCircle(cx - 3f, cy - 2f, 2.5f, fill)
    }

    private fun drawEyes(canvas: Canvas) {
        val s = skin
        val ps = pose
        val lx = ps.lookX.coerceIn(-1f, 1f) * 6f
        val ly = ps.lookY.coerceIn(-1f, 1f) * 5f
        val wide = ps.eyeWide
        val open = ps.eyeOpen.coerceIn(0f, 1f)
        val happy = ps.eyeHappy.coerceIn(0f, 1f)
        val lidAmt = max(ps.lid, ps.anger * 0.38f).coerceIn(0f, 0.75f)

        for (side in intArrayOf(-1, 1)) {
            val ex = side * 30f
            val ey = -206f
            if (happy > 0.5f) {
                stroke.color = s.ink
                stroke.strokeWidth = 7f
                path.reset()
                path.moveTo(ex - 14f, ey + 4f)
                path.quadTo(ex, ey - 16f, ex + 14f, ey + 4f)
                canvas.drawPath(path, stroke)
            } else if (open < 0.15f) {
                stroke.color = s.ink
                stroke.strokeWidth = 6f
                path.reset()
                path.moveTo(ex - 14f, ey)
                path.quadTo(ex, ey + 9f, ex + 14f, ey)
                canvas.drawPath(path, stroke)
            } else {
                val rx = 18f * wide
                val ry = 22f * wide * open
                path.reset()
                rect.set(ex - rx, ey - ry, ex + rx, ey + ry)
                path.addOval(rect, Path.Direction.CW)
                fill.shader = null
                fill.color = Color.WHITE
                canvas.drawPath(path, fill)
                canvas.save()
                canvas.clipPath(path)
                // íris grande colorida + pupila + brilhos (pupila menor quando assustado)
                val ir = 13f / max(1f, wide * 0.92f)
                val ix = ex + lx
                val iy = ey + ly + 2f
                fill.color = s.iris
                canvas.drawCircle(ix, iy, ir, fill)
                fill.color = shade(s.iris, 0.35f)
                rect.set(ix - ir, iy - ir, ix + ir, iy + ir)
                canvas.drawArc(rect, 200f, 140f, true, fill)
                fill.color = s.ink
                canvas.drawCircle(ix, iy, ir * 0.52f, fill)
                fill.color = Color.WHITE
                canvas.drawCircle(ix - ir * 0.35f, iy - ir * 0.4f, ir * 0.34f, fill)
                canvas.drawCircle(ix + ir * 0.38f, iy + ir * 0.38f, ir * 0.15f, fill)
                // pálpebra superior (calma, travessa ou brava): inclinada para o nariz quando bravo
                if (lidAmt > 0.02f) {
                    val inner = ps.anger * 12f - (-ps.brow).coerceAtLeast(0f) * 8f
                    val base = ey - ry + 2f * ry * lidAmt
                    path2.reset()
                    path2.moveTo(ex - rx - 4f, ey - ry - 6f)
                    path2.lineTo(ex + rx + 4f, ey - ry - 6f)
                    path2.lineTo(ex + rx + 4f, base + (if (side > 0) -inner else inner) * 0.5f)
                    path2.lineTo(ex - rx - 4f, base + (if (side > 0) inner else -inner) * 0.5f)
                    path2.close()
                    fill.color = s.skinTone
                    canvas.drawPath(path2, fill)
                    stroke.color = s.ink
                    stroke.strokeWidth = 4.5f
                    canvas.drawLine(ex - rx - 4f, base + (if (side > 0) inner else -inner) * 0.5f,
                        ex + rx + 4f, base + (if (side > 0) -inner else inner) * 0.5f, stroke)
                }
                canvas.restore()
                stroke.color = s.ink
                stroke.strokeWidth = 4.5f
                canvas.drawPath(path, stroke)
                // cílios no canto externo
                canvas.drawLine(ex + side * rx * 0.8f, ey - ry * 0.6f, ex + side * (rx + 7f), ey - ry * 0.8f - 2f, stroke)
            }

            // sobrancelhas grossas e expressivas
            val b = ps.brow
            val asym = if (side > 0) ps.smirk * 7f else 0f
            val by = ey - 34f - b.coerceAtLeast(0f) * 8f + ps.anger * 5f - asym
            val innerUp = -b.coerceAtMost(0f) * 8f - ps.anger * 12f
            stroke.color = browColor()
            stroke.strokeWidth = if (s == WizardSkin.RED) 10f else 8f
            val innerX = ex - side * 12f
            val outerX = ex + side * 14f
            path.reset()
            path.moveTo(innerX, by - innerUp + 2f)
            path.quadTo(ex, by - 6f - b.coerceAtLeast(0f) * 3f, outerX, by + 3f + innerUp * 0.4f)
            canvas.drawPath(path, stroke)
        }

        if (s == WizardSkin.BLUE) {
            // óculos redondos com reflexo
            for (side in intArrayOf(-1, 1)) {
                val ex = side * 30f
                fill.color = 0x33BFEFFF
                canvas.drawCircle(ex, -206f, 26f, fill)
                stroke.color = s.ink
                stroke.strokeWidth = 5f
                canvas.drawCircle(ex, -206f, 26f, stroke)
                stroke.color = withAlpha(Color.WHITE, 200)
                stroke.strokeWidth = 3.5f
                rect.set(ex - 19f, -225f, ex + 19f, -187f)
                canvas.drawArc(rect, 200f, 50f, false, stroke)
            }
            stroke.color = s.ink
            stroke.strokeWidth = 5f
            path.reset(); path.moveTo(-6f, -210f); path.quadTo(0f, -216f, 6f, -210f)
            canvas.drawPath(path, stroke)
            canvas.drawLine(-56f, -210f, -74f, -214f, stroke)
            canvas.drawLine(56f, -210f, 74f, -214f, stroke)
        }
    }

    private fun browColor(): Int = when (skin) {
        WizardSkin.RED -> 0xFF8A2A14.toInt()
        WizardSkin.BLUE -> 0xFF7F8CB0.toInt()
        WizardSkin.PURPLE -> 0xFF29133F.toInt()
        WizardSkin.AQUA -> 0xFF15707A.toInt()
    }

    private fun drawNose(canvas: Canvas) {
        val s = skin
        path.reset()
        when (s) {
            WizardSkin.RED -> path.addCircle(0f, -184f, 10f, Path.Direction.CW)
            WizardSkin.BLUE -> {
                path.moveTo(-4f, -200f)
                path.quadTo(16f, -184f, 10f, -176f)
                path.quadTo(0f, -172f, -8f, -178f)
                path.close()
            }
            WizardSkin.PURPLE -> {
                rect.set(-8f, -190f, 8f, -178f)
                path.addOval(rect, Path.Direction.CW)
            }
            WizardSkin.AQUA -> {
                rect.set(-9f, -192f, 9f, -176f)
                path.addOval(rect, Path.Direction.CW)
            }
        }
        inked(canvas, path, shade(s.skinTone, 0.06f), 4f) {
            fill.color = s.skinShade
            canvas.drawCircle(6f, -178f, 9f, fill)
        }
        fill.color = 0xAAFFFFFF.toInt()
        canvas.drawCircle(-3f, -188f, 3f, fill)
    }

    private fun drawMouth(canvas: Canvas) {
        val s = skin
        val ps = pose
        val my = -160f
        if (ps.mouthO > 0.4f) {
            val k = ps.mouthO
            path.reset()
            rect.set(-9f * k, my - 10f * k, 9f * k, my + 12f * k)
            path.addOval(rect, Path.Direction.CW)
            inked(canvas, path, MOUTH, 4.5f) {
                fill.color = TONGUE
                rect.set(-7f * k, my + 2f * k, 7f * k, my + 14f * k)
                canvas.drawOval(rect, fill)
            }
            return
        }
        var open = ps.mouthOpen + abs(sin(clock * 16f)) * 0.25f * ps.laugh
        // sorriso de dentes do Brasa
        if (s == WizardSkin.RED && ps.smile > 0.7f && open < 0.22f) open = 0.22f
        val sm = ps.smirk
        if (open > 0.15f) {
            val w = 20f + 3f * ps.smile
            val d = 8f + 16f * open
            val lift = (ps.smile - 0.4f) * 5f
            val lY = my - 3f - lift - sm * 2f
            val rY = my - 3f - lift + sm * 4f - (if (sm > 0f) sm * 7f else 0f)
            path.reset()
            path.moveTo(-w, lY)
            path.quadTo(0f, my + 1f - (if (ps.smile < 0f) -ps.smile * 6f else 0f), w, rY)
            path.quadTo(0f, my + d * 1.7f, -w, lY)
            path.close()
            inked(canvas, path, MOUTH, 4.5f) {
                fill.color = TONGUE
                rect.set(-w * 0.55f, my + d * 0.55f, w * 0.55f, my + d * 1.4f)
                canvas.drawOval(rect, fill)
                fill.color = Color.WHITE
                rect.set(-w, my - 12f, w, my + 3f)
                canvas.drawRect(rect, fill)
                if (s == WizardSkin.PURPLE) {
                    // dentinho de vampiro travesso
                    path2.reset()
                    path2.moveTo(w * 0.35f, my + 2f); path2.lineTo(w * 0.55f, my + 2f); path2.lineTo(w * 0.45f, my + 10f); path2.close()
                    canvas.drawPath(path2, fill)
                }
            }
        } else {
            val sm2 = ps.smile
            stroke.color = s.ink
            stroke.strokeWidth = 5f
            path.reset()
            val lY = my - 2f - 3f * sm2 + sm * 2f
            val rY = my - 2f - 3f * sm2 - sm * 7f
            path.moveTo(-16f, lY)
            path.quadTo(0f + sm * 4f, my - 2f + 16f * sm2, 16f, rY)
            canvas.drawPath(path, stroke)
            // covinhas
            stroke.strokeWidth = 3.5f
            if (sm2 > 0.6f) {
                canvas.drawLine(-18f, lY - 3f, -15f, lY + 3f, stroke)
                canvas.drawLine(18f, rY - 3f, 15f, rY + 3f, stroke)
            }
        }
    }

    // ---------------------------------------------------------------- chapéus

    private fun drawHat(canvas: Canvas) {
        when (skin) {
            WizardSkin.RED -> drawHatRed(canvas)
            WizardSkin.BLUE -> drawHatBlue(canvas)
            WizardSkin.PURPLE -> drawHatPurple(canvas)
            WizardSkin.AQUA -> drawHatAqua(canvas)
        }
    }

    /** Brasa: chapéu torto com dobra, faixa escura, fivela de chama e ponta em labareda. */
    private fun drawHatRed(canvas: Canvas) {
        val s = skin
        val ps = pose
        val bend = hatSway * 2.4f + ps.hatDroop * 40f
        val droop = ps.hatDroop * 50f
        // aba de trás
        path.reset()
        rect.set(-112f, -282f, 112f, -244f)
        path.addOval(rect, Path.Direction.CW)
        inked(canvas, path, s.dark)

        val kx = 0f + bend * 0.35f
        val ky = -366f + droop * 0.4f
        val tx = 62f + bend
        val ty = -392f + droop
        path.reset()
        path.moveTo(-70f, -262f)
        path.cubicTo(-74f, -300f, -46f, -346f, kx - 10f, ky)
        path.quadTo(kx + 20f, ky - 22f, tx, ty)
        path.quadTo(kx + 46f, ky + 14f, 42f + bend * 0.2f, -324f + droop * 0.2f)
        path.cubicTo(58f, -300f, 70f, -282f, 72f, -262f)
        path.quadTo(0f, -250f, -70f, -262f)
        path.close()
        inked(canvas, path, s.main) {
            fill.color = s.dark
            path2.reset()
            path2.moveTo(20f, -250f)
            path2.cubicTo(34f, -300f, 40f, -330f, kx + 6f, ky - 4f)
            path2.lineTo(160f, -420f)
            path2.lineTo(160f, -240f)
            path2.close()
            canvas.drawPath(path2, fill)
            fill.color = s.light
            path2.reset()
            path2.moveTo(-60f, -262f)
            path2.cubicTo(-62f, -296f, -44f, -332f, kx - 14f, ky + 4f)
            path2.lineTo(kx - 4f, ky + 12f)
            path2.cubicTo(-30f, -330f, -44f, -296f, -44f, -262f)
            path2.close()
            canvas.drawPath(path2, fill)
            // faixa
            fill.color = s.ink
            path2.reset()
            path2.moveTo(-90f, -292f); path2.quadTo(0f, -278f, 90f, -292f)
            path2.lineTo(90f, -268f); path2.quadTo(0f, -254f, -90f, -268f); path2.close()
            canvas.drawPath(path2, fill)
        }
        // vinco da dobra
        path2.reset(); path2.moveTo(kx - 10f, ky); path2.quadTo(kx + 10f, ky + 8f, kx + 26f, ky + 2f)
        inkLine(canvas, path2, 4f)
        // fivela em chama
        inkRoundRect(canvas, -16f, -292f, 16f, -264f, 6f, s.trim)
        fill.color = s.main
        drawFlame(canvas, 0f, -276f, 8f, 0f)

        // aba da frente
        path.reset()
        path.moveTo(-116f, -262f)
        path.quadTo(0f, -230f, 116f, -262f)
        path.quadTo(0f, -246f, -116f, -262f)
        path.close()
        inked(canvas, path, s.main, 5f)

        // ponta em labareda
        val fl = sin(clock * 12f) * 3f
        softGlow(canvas, tx, ty, 30f, s.glow, 160)
        drawFlamePath(path, tx + 4f, ty - 2f, 20f + fl, fl)
        inked(canvas, path, 0xFFFF8A1E.toInt(), 4f) {
            fill.color = 0xFFFFE07A.toInt()
            drawFlamePath(path2, tx + 4f, ty + 2f, 10f, -fl)
            canvas.drawPath(path2, fill)
        }
    }

    /** Cobalto: chapéu alto e elegante, faixa prateada com gema e lua crescente. */
    private fun drawHatBlue(canvas: Canvas) {
        val s = skin
        val ps = pose
        val bend = hatSway * 1.6f + ps.hatDroop * 46f
        val tx = -26f + bend
        val ty = -428f + ps.hatDroop * 70f
        path.reset()
        rect.set(-102f, -280f, 102f, -246f)
        path.addOval(rect, Path.Direction.CW)
        inked(canvas, path, s.dark)

        path.reset()
        path.moveTo(-64f, -262f)
        path.quadTo(-50f, -340f, tx - 4f, ty + 8f)
        path.quadTo(tx + 6f, ty - 10f, tx + 14f, ty + 4f)
        path.quadTo(36f, -330f, 66f, -262f)
        path.quadTo(0f, -252f, -64f, -262f)
        path.close()
        inked(canvas, path, s.main) {
            fill.color = s.dark
            path2.reset()
            path2.moveTo(16f, -250f)
            path2.quadTo(20f, -330f, tx + 8f, ty)
            path2.lineTo(140f, ty)
            path2.lineTo(140f, -240f)
            path2.close()
            canvas.drawPath(path2, fill)
            fill.color = s.light
            path2.reset()
            path2.moveTo(-54f, -262f)
            path2.quadTo(-42f, -330f, tx - 4f, ty + 14f)
            path2.quadTo(-30f, -330f, -38f, -262f)
            path2.close()
            canvas.drawPath(path2, fill)
            fill.color = s.trim
            path2.reset()
            path2.moveTo(-80f, -290f); path2.quadTo(0f, -280f, 80f, -290f)
            path2.lineTo(80f, -270f); path2.quadTo(0f, -258f, -80f, -270f); path2.close()
            canvas.drawPath(path2, fill)
            stroke.color = s.ink
            stroke.strokeWidth = 4f
            path2.reset(); path2.moveTo(-80f, -290f); path2.quadTo(0f, -280f, 80f, -290f); canvas.drawPath(path2, stroke)
            path2.reset(); path2.moveTo(-80f, -270f); path2.quadTo(0f, -258f, 80f, -270f); canvas.drawPath(path2, stroke)
        }
        // gema
        path.reset()
        path.moveTo(0f, -292f); path.lineTo(10f, -280f); path.lineTo(0f, -268f); path.lineTo(-10f, -280f); path.close()
        inked(canvas, path, 0xFF7BE8FF.toInt(), 3.5f)
        // lua crescente
        val tw = 0.5f + 0.5f * sin(clock * 2.6f)
        softGlow(canvas, -8f, -328f, 34f, s.glow, (60 + 60 * tw).toInt())
        path.reset()
        path.addCircle(-8f, -328f, 18f, Path.Direction.CW)
        path2.reset()
        path2.addCircle(0f, -334f, 15f, Path.Direction.CW)
        path.op(path2, Path.Op.DIFFERENCE)
        inked(canvas, path, s.trim, 4f)
        fill.color = s.trim
        drawSparkle(canvas, 18f, -350f, 6f + 2f * tw)

        path.reset()
        path.moveTo(-108f, -262f)
        path.quadTo(0f, -236f, 108f, -262f)
        path.quadTo(0f, -250f, -108f, -262f)
        path.close()
        inked(canvas, path, s.main, 5f)

        // estrelinha na ponta
        softGlow(canvas, tx + 6f, ty, 22f, s.glow, (140 + 100 * tw).toInt())
        path.reset()
        starPath(path, tx + 6f, ty - 2f, 12f, clock * 0.6f)
        inked(canvas, path, 0xFFFFF4C8.toInt(), 3.5f)
    }

    /**
     * Maré: chapéu cuja ponta é uma onda quebrando (crista enrolada com espuma), faixa de
     * pérolas, concha na frente e uma estrela-do-mar presa na aba.
     */
    private fun drawHatAqua(canvas: Canvas) {
        val s = skin
        val ps = pose
        val bend = hatSway * 1.8f + ps.hatDroop * 40f
        val droop = ps.hatDroop * 50f
        val swell = sin(clock * 1.8f) * 4f
        // aba de trás
        path.reset()
        rect.set(-110f, -282f, 110f, -244f)
        path.addOval(rect, Path.Direction.CW)
        inked(canvas, path, s.dark)

        // copa subindo e virando uma onda que quebra para a esquerda
        val cx = -6f + bend * 0.5f
        val cy = -396f + droop + swell
        path.reset()
        path.moveTo(-66f, -262f)
        path.cubicTo(-60f, -312f, -36f, -360f, cx + 4f, cy + 8f)
        path.cubicTo(cx + 22f, cy - 20f, cx - 30f, cy - 46f, cx - 52f, cy - 18f)
        path.quadTo(cx - 36f, cy - 30f, cx - 24f, cy - 18f)
        path.quadTo(cx - 14f, cy - 4f, cx - 32f, cy + 6f)
        path.quadTo(cx - 6f, cy + 20f, cx + 30f, cy + 22f)
        path.cubicTo(44f, -330f, 64f, -296f, 68f, -262f)
        path.quadTo(0f, -252f, -66f, -262f)
        path.close()
        inked(canvas, path, s.main) {
            fill.color = s.dark
            path2.reset()
            path2.moveTo(18f, -250f)
            path2.cubicTo(30f, -300f, 34f, -340f, cx + 20f, cy + 22f)
            path2.lineTo(160f, cy)
            path2.lineTo(160f, -240f)
            path2.close()
            canvas.drawPath(path2, fill)
            fill.color = s.light
            path2.reset()
            path2.moveTo(-56f, -262f)
            path2.cubicTo(-50f, -312f, -30f, -352f, cx, cy + 14f)
            path2.lineTo(cx + 10f, cy + 22f)
            path2.cubicTo(-20f, -340f, -36f, -300f, -38f, -262f)
            path2.close()
            canvas.drawPath(path2, fill)
            // faixa
            fill.color = s.dark
            path2.reset()
            path2.moveTo(-84f, -292f); path2.quadTo(0f, -280f, 84f, -292f)
            path2.lineTo(84f, -270f); path2.quadTo(0f, -258f, -84f, -270f); path2.close()
            canvas.drawPath(path2, fill)
        }
        // espuma na crista
        for (i in 0 until 4) {
            val fx = cx - 46f + i * 13f
            val fy = cy - 26f - (if (i % 2 == 0) 4f else 0f) + sin(clock * 3f + i) * 2f
            inkCircle(canvas, fx, fy, 7f - i * 0.6f, Color.WHITE, 3f)
        }
        // pérolas na faixa
        for (i in 0 until 7) {
            val px0 = -66f + i * 22f
            val py0 = -281f + abs(i - 3) * 1.6f
            inkCircle(canvas, px0, py0, 6f, s.trim, 2.5f)
        }
        // concha na frente da faixa
        path.reset()
        path.moveTo(-14f, -270f)
        path.quadTo(-16f, -300f, 0f, -302f)
        path.quadTo(16f, -300f, 14f, -270f)
        path.quadTo(0f, -264f, -14f, -270f)
        path.close()
        inked(canvas, path, 0xFFFFC2B8.toInt(), 3.5f) {
            stroke.color = withAlpha(s.ink, 120)
            stroke.strokeWidth = 2.5f
            canvas.drawLine(0f, -268f, 0f, -298f, stroke)
            canvas.drawLine(-6f, -268f, -9f, -294f, stroke)
            canvas.drawLine(6f, -268f, 9f, -294f, stroke)
        }
        // aba da frente
        path.reset()
        path.moveTo(-114f, -262f)
        path.quadTo(0f, -232f, 114f, -262f)
        path.quadTo(0f, -248f, -114f, -262f)
        path.close()
        inked(canvas, path, s.main, 5f)
        // estrela-do-mar presa na aba
        path.reset()
        starPath(path, 84f, -258f, 15f, 0.3f + sin(clock * 1.5f) * 0.08f)
        inked(canvas, path, 0xFFFFB067.toInt(), 3.5f)
        fill.color = withAlpha(Color.WHITE, 200)
        canvas.drawCircle(82f, -262f, 2.5f, fill)
        // brilho da crista
        val tw = 0.5f + 0.5f * sin(clock * 2.6f)
        fill.color = withAlpha(Color.WHITE, (150 + 100 * tw).toInt())
        drawSparkle(canvas, cx - 54f, cy - 34f, 6f + 3f * tw)
    }

    /** Arteiro: chapéu mole caindo de lado, remendo, faixa menta e guizo balançando. */
    private fun drawHatPurple(canvas: Canvas) {
        val s = skin
        val ps = pose
        val swing = sin(clock * 2.2f) * 10f + hatSway * 1.6f
        val droop = ps.hatDroop * 30f
        // aba ondulada de trás
        path.reset()
        rect.set(-120f, -286f, 120f, -242f)
        path.addOval(rect, Path.Direction.CW)
        inked(canvas, path, s.dark)

        val tipX = -132f + swing
        val tipY = -258f + droop + abs(swing) * 0.4f
        // ponta mole: tubo grosso que cai para o lado (desenhado antes da copa)
        path.reset()
        path.moveTo(16f, -352f)
        path.cubicTo(-50f, -400f, -128f, -380f, tipX, tipY)
        path.quadTo(tipX + 6f, tipY + 14f, tipX + 20f, tipY + 2f)
        path.cubicTo(-100f, -330f, -60f, -338f, -30f, -318f)
        path.close()
        inked(canvas, path, s.main) {
            fill.color = s.light
            path2.reset()
            path2.moveTo(10f, -360f)
            path2.cubicTo(-50f, -398f, -124f, -380f, tipX - 4f, tipY - 6f)
            path2.lineTo(tipX + 8f, tipY - 4f)
            path2.cubicTo(-110f, -362f, -46f, -382f, 10f, -346f)
            path2.close()
            canvas.drawPath(path2, fill)
            fill.color = s.dark
            rect.set(tipX - 20f, tipY - 30f, tipX + 40f, tipY + 20f)
            canvas.drawOval(rect, fill)
        }
        // copa arredondada
        path.reset()
        path.moveTo(-70f, -262f)
        path.cubicTo(-80f, -320f, -40f, -362f, 10f, -358f)
        path.cubicTo(56f, -352f, 78f, -300f, 72f, -262f)
        path.quadTo(0f, -250f, -70f, -262f)
        path.close()
        inked(canvas, path, s.main) {
            fill.color = s.dark
            path2.reset()
            path2.moveTo(10f, -250f)
            path2.cubicTo(30f, -296f, 40f, -320f, 30f, -334f)
            path2.lineTo(140f, -340f)
            path2.lineTo(140f, -240f)
            path2.close()
            canvas.drawPath(path2, fill)
            fill.color = s.trim
            path2.reset()
            path2.moveTo(-90f, -290f); path2.quadTo(0f, -278f, 90f, -290f)
            path2.lineTo(90f, -272f); path2.quadTo(0f, -258f, -90f, -272f); path2.close()
            canvas.drawPath(path2, fill)
            // remendo
            fill.color = s.lining
            canvas.save()
            canvas.rotate(-14f, 24f, -312f)
            rect.set(6f, -326f, 40f, -298f)
            canvas.drawRect(rect, fill)
            canvas.restore()
        }
        stroke.color = s.ink
        stroke.strokeWidth = 3f
        canvas.save()
        canvas.rotate(-14f, 24f, -312f)
        rect.set(6f, -326f, 40f, -298f)
        canvas.drawRect(rect, stroke)
        for (i in 0 until 3) canvas.drawLine(10f + i * 11f, -330f, 14f + i * 11f, -322f, stroke)
        canvas.restore()
        // olho estrelado bordado
        fill.color = s.trim
        drawStar(canvas, -30f, -318f, 9f, 0.1f)

        // aba da frente ondulada
        path.reset()
        path.moveTo(-124f, -264f)
        path.quadTo(-90f, -244f, -60f, -254f)
        path.quadTo(-30f, -236f, 0f, -248f)
        path.quadTo(30f, -236f, 60f, -254f)
        path.quadTo(90f, -244f, 124f, -264f)
        path.quadTo(0f, -252f, -124f, -264f)
        path.close()
        inked(canvas, path, s.main, 5f)

        // guizo na ponta
        val bx = tipX + 4f
        val by = tipY + 22f
        stroke.color = s.ink
        stroke.strokeWidth = 4f
        canvas.drawLine(tipX + 6f, tipY + 6f, bx, by - 10f, stroke)
        inkCircle(canvas, bx, by, 13f, s.trim, 4.5f)
        stroke.strokeWidth = 3.5f
        canvas.drawLine(bx - 8f, by + 2f, bx + 8f, by + 2f, stroke)
        fill.color = s.ink
        canvas.drawCircle(bx, by + 6f, 3f, fill)
        fill.color = 0xCCFFFFFF.toInt()
        canvas.drawCircle(bx - 4f, by - 5f, 3.5f, fill)
    }

    private fun drawZzz(canvas: Canvas, a: Float) {
        for (i in 0 until 3) {
            val ph = (clock * 0.45f + i / 3f) % 1f
            val zx = -90f - ph * 40f + sin(ph * 6f) * 10f
            val zy = -150f - ph * 120f
            textPaint.textSize = 24f + 18f * ph
            val al = (220 * a * (1f - ph)).toInt().coerceIn(0, 255)
            textPaint.style = Paint.Style.STROKE
            textPaint.strokeWidth = 6f
            textPaint.color = withAlpha(skin.ink, al)
            canvas.drawText("z", zx, zy, textPaint)
            textPaint.style = Paint.Style.FILL
            textPaint.color = withAlpha(0xFFE9DDFF.toInt(), al)
            canvas.drawText("z", zx, zy, textPaint)
        }
    }

    /** Efeitos ambientes de cada mago em volta do corpo. */
    private fun drawOrbitSparkles(canvas: Canvas) {
        val s = skin
        val boost = 1f + auraBoost
        when (s) {
            WizardSkin.RED -> for (i in 0 until 4) {
                // brasas subindo das bordas da nuvem
                val ph = (clock * 0.5f + i * 0.25f) % 1f
                val ex = (if (i % 2 == 0) -1f else 1f) * (110f - ph * 30f) + sin(clock * 3f + i) * 8f
                val ey = 10f - ph * 220f
                fill.color = withAlpha(s.sparks[i % s.sparks.size], ((1f - ph) * 220f * boost).toInt().coerceIn(0, 255))
                canvas.drawCircle(ex, ey, 5f * (1f - ph * 0.5f), fill)
            }
            WizardSkin.BLUE -> for (i in 0 until 4) {
                val ang = clock * 0.6f + i * 1.5708f
                val sx = cos(ang) * 160f
                val sy = -190f + sin(ang) * 70f
                val tw = 0.5f + 0.5f * sin(clock * 4f + i * 2f)
                val depth = if (sin(ang) < 0f) 0.45f else 1f
                fill.color = withAlpha(s.glow, ((90 + 140 * tw) * depth * boost).toInt().coerceIn(0, 255))
                drawSparkle(canvas, sx, sy, (8f + 5f * tw) * depth)
            }
            WizardSkin.AQUA -> for (i in 0 until 4) {
                // gotas em órbita lenta, como uma corrente de água em volta do mago
                val ang = clock * 0.9f + i * 1.5708f
                val dx = cos(ang) * 150f
                val dy = -170f + sin(ang) * 60f
                val depth = if (sin(ang) < 0f) 0.5f else 1f
                dropPath(path2, dx, dy, 7f * depth)
                fill.color = withAlpha(s.light, ((150 + 60 * sin(clock * 3f + i)) * depth * boost).toInt().coerceIn(0, 255))
                canvas.drawPath(path2, fill)
            }
            WizardSkin.PURPLE -> for (i in 0 until 3) {
                // bolhinhas travessas subindo em zigue-zague
                val ph = (clock * 0.35f + i / 3f) % 1f
                val bx = -120f + i * 120f + sin(clock * 2.5f + i * 2f) * 18f
                val by = -60f - ph * 280f
                stroke.color = withAlpha(if (i == 1) s.trim else s.lining, ((1f - ph) * 200f * boost).toInt().coerceIn(0, 255))
                stroke.strokeWidth = 3f
                canvas.drawCircle(bx, by, 7f + ph * 6f, stroke)
            }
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
        stroke.color = skin.ink
        stroke.strokeWidth = 4f * scale
        canvas.drawCircle(orbX, orbY, 24f * scale, stroke)
        fill.color = Color.WHITE
        canvas.drawCircle(orbX, orbY, 12f * scale, fill)
        drawSparkle(canvas, orbX, orbY, 30f * scale * (0.8f + 0.2f * sin(clock * 20f)))
    }

    private fun drawImpact(canvas: Canvas) {
        if (impactT < 0f) return
        val p = (impactT / 1.3f).coerceIn(0f, 1f)
        val col = impactColor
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
        if (p < 0.35f) {
            val f = 1f - p / 0.35f
            fill.color = withAlpha(col, (140 * f).toInt())
            canvas.drawCircle(impactX, impactY, 90f * scale * (0.6f + p), fill)
            fill.color = withAlpha(Color.WHITE, (200 * f).toInt())
            canvas.drawCircle(impactX, impactY, 40f * scale * (0.6f + p), fill)
        }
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
            val c = (al shl 24) or (pcol[i] and 0x00FFFFFF)
            when (pshape[i]) {
                0 -> { fill.color = c; drawSparkle(canvas, px[i], py[i], psize[i] * (0.5f + l * 0.5f)) }
                2 -> {
                    // brasa: pisca ao subir
                    fill.color = withAlpha(c, (al * (0.6f + 0.4f * sin(clock * 30f + i))).toInt())
                    canvas.drawCircle(px[i], py[i], psize[i] * 0.3f * (0.4f + l * 0.6f), fill)
                }
                3 -> {
                    stroke.color = c
                    stroke.strokeWidth = 2.5f * scale
                    canvas.drawCircle(px[i], py[i], psize[i] * 0.45f * (1.4f - l * 0.4f), stroke)
                }
                4 -> {
                    // gota d'água (lágrima) com brilho
                    val r = psize[i] * 0.32f * (0.6f + l * 0.4f)
                    dropPath(path2, px[i], py[i], r)
                    fill.color = c
                    canvas.drawPath(path2, fill)
                    fill.color = withAlpha(Color.WHITE, (al * 0.8f).toInt())
                    canvas.drawCircle(px[i] - r * 0.3f, py[i] - r * 0.1f, r * 0.28f, fill)
                }
                5 -> {
                    // fiapo de nuvem/poeira: cresce enquanto some, com contorno suave
                    val r = psize[i] * (1.3f - 0.5f * l.coerceIn(0f, 1f))
                    fill.color = c
                    canvas.drawCircle(px[i], py[i], r, fill)
                    stroke.shader = null
                    stroke.color = withAlpha(CLOUD_INK, (al * 0.3f).toInt())
                    stroke.strokeWidth = 2.5f * scale
                    canvas.drawCircle(px[i], py[i], r, stroke)
                }
                else -> { fill.color = c; canvas.drawCircle(px[i], py[i], psize[i] * 0.35f * l, fill) }
            }
        }
    }

    // ---------------------------------------------------------------- primitivas

    /** Gota d'água com centro do bojo em (cx, cy) e raio r (ponta para cima). */
    private fun dropPath(p: Path, cx: Float, cy: Float, r: Float) {
        p.reset()
        p.moveTo(cx, cy - r * 2.1f)
        p.cubicTo(cx + r * 0.4f, cy - r * 1.2f, cx + r, cy - r * 0.6f, cx + r, cy)
        p.arcTo(cx - r, cy - r, cx + r, cy + r, 0f, 180f, false)
        p.cubicTo(cx - r, cy - r * 0.6f, cx - r * 0.4f, cy - r * 1.2f, cx, cy - r * 2.1f)
        p.close()
    }

    private fun inkRoundRect(canvas: Canvas, l: Float, t: Float, r: Float, b: Float, rad: Float, color: Int) {
        path2.reset()
        rect.set(l, t, r, b)
        path2.addRoundRect(rect, rad, rad, Path.Direction.CW)
        fill.color = color
        canvas.drawPath(path2, fill)
        stroke.color = skin.ink
        stroke.strokeWidth = 3.5f
        canvas.drawPath(path2, stroke)
    }

    /** Monta em [path] uma labareda com base em (cx, cy) e altura h. */
    private fun drawFlamePath(p: Path, cx: Float, cy: Float, h: Float, flick: Float) {
        p.reset()
        p.moveTo(cx, cy + h * 0.45f)
        p.cubicTo(cx - h * 0.75f, cy + h * 0.4f, cx - h * 0.6f, cy - h * 0.3f, cx - h * 0.15f + flick * 0.3f, cy - h * 0.55f)
        p.quadTo(cx - h * 0.05f, cy - h * 0.2f, cx + h * 0.1f + flick, cy - h * 1.05f)
        p.cubicTo(cx + h * 0.55f, cy - h * 0.55f, cx + h * 0.8f, cy + h * 0.2f, cx, cy + h * 0.45f)
        p.close()
    }

    private fun drawFlame(canvas: Canvas, cx: Float, cy: Float, h: Float, seed: Float) {
        val fl = sin(clock * 9f + seed * 3f) * h * 0.12f
        path2.reset()
        path2.moveTo(cx, cy + h * 0.45f)
        path2.cubicTo(cx - h * 0.75f, cy + h * 0.4f, cx - h * 0.6f, cy - h * 0.3f, cx - h * 0.15f, cy - h * 0.55f)
        path2.quadTo(cx - h * 0.05f, cy - h * 0.2f, cx + h * 0.1f + fl, cy - h * 1.05f)
        path2.cubicTo(cx + h * 0.55f, cy - h * 0.55f, cx + h * 0.8f, cy + h * 0.2f, cx, cy + h * 0.45f)
        path2.close()
        canvas.drawPath(path2, fill)
    }

    private fun drawSparkle(canvas: Canvas, cx: Float, cy: Float, r: Float) {
        path2.reset()
        path2.moveTo(cx, cy - r)
        path2.lineTo(cx + r * 0.28f, cy - r * 0.28f)
        path2.lineTo(cx + r, cy)
        path2.lineTo(cx + r * 0.28f, cy + r * 0.28f)
        path2.lineTo(cx, cy + r)
        path2.lineTo(cx - r * 0.28f, cy + r * 0.28f)
        path2.lineTo(cx - r, cy)
        path2.lineTo(cx - r * 0.28f, cy - r * 0.28f)
        path2.close()
        canvas.drawPath(path2, fill)
    }

    private fun starPath(p: Path, cx: Float, cy: Float, r: Float, rot: Float) {
        for (i in 0 until 10) {
            val rad = if (i % 2 == 0) r else r * 0.45f
            val ang = rot + i * (PI.toFloat() / 5f) - PI.toFloat() / 2f
            val sx = cx + cos(ang) * rad
            val sy = cy + sin(ang) * rad
            if (i == 0) p.moveTo(sx, sy) else p.lineTo(sx, sy)
        }
        p.close()
    }

    private fun drawStar(canvas: Canvas, cx: Float, cy: Float, r: Float, rot: Float) {
        path2.reset()
        starPath(path2, cx, cy, r, rot)
        canvas.drawPath(path2, fill)
        stroke.color = skin.ink
        stroke.strokeWidth = 3f
        canvas.drawPath(path2, stroke)
    }

    private fun drawMoon(canvas: Canvas, cx: Float, cy: Float, r: Float, color: Int) {
        path2.reset()
        path2.addCircle(cx, cy, r, Path.Direction.CW)
        clipP.reset()
        clipP.addCircle(cx + r * 0.5f, cy - r * 0.3f, r * 0.85f, Path.Direction.CW)
        path2.op(clipP, Path.Op.DIFFERENCE)
        fill.color = color
        canvas.drawPath(path2, fill)
        stroke.color = skin.ink
        stroke.strokeWidth = 3f
        canvas.drawPath(path2, stroke)
    }

    private val glowShaders = HashMap<Int, Shader>()

    /** Brilho suave (degradê radial). */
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

    private val blushShader: Shader = RadialGradient(
        0f, 0f, 1f, intArrayOf(0x99FF6D86.toInt(), 0x00FF6D86), null, Shader.TileMode.CLAMP
    )

    private fun withAlpha(c: Int, a: Int): Int = (a.coerceIn(0, 255) shl 24) or (c and 0x00FFFFFF)
    private fun colorA(c: Int, a: Int): Int = withAlpha(c, ((c ushr 24) * a / 255))

    private fun shade(c: Int, k: Float): Int = Color.argb(
        Color.alpha(c), (Color.red(c) * (1f - k)).toInt(), (Color.green(c) * (1f - k)).toInt(), (Color.blue(c) * (1f - k)).toInt()
    )

    private fun smoothstep(a: Float, b: Float, v: Float): Float {
        val k = ((v - a) / (b - a)).coerceIn(0f, 1f)
        return k * k * (3f - 2f * k)
    }

    private companion object {
        const val ARM_LEN = 60f
        const val SHOULDER_X = 56f
        const val SHOULDER_Y = -140f
        const val HEAD_CY = -215f
        const val INK = 6f
        const val PATROL_SPEED = 210f   // unidades locais/s (× escala = px/s)
        const val BLINK_TIME = 0.15f
        const val REACT_END = 0.5f
        /** Construção com água: erguer o cajado (s) e duração total do gesto (s). */
        const val RAISE_TIME = 0.1f
        const val CONJURE_TIME = 0.62f
        const val LAUNCH_AT = 1.1f
        const val IMPACT_AT = 1.75f
        const val RETURN_AT = 2.15f

        /** Perdeu uma vida (1v1): fim de cada etapa da sequência, em segundos. */
        const val SHOCK_END = 0.34f
        const val FALL_END = 0.86f
        const val LAND_END = 1.18f
        const val FORM_START = 1.3f
        const val FORM_END = 1.95f
        const val CONJURE_END = 2.05f
        const val RISE_END = 2.55f
        val STAR_COLORS = intArrayOf(0xFFFFE27A.toInt(), 0xFFFFF4C2.toInt(), 0xFFFFC94D.toInt())

        const val CLOUD_INK = 0xFF7563B3.toInt()
        const val CLOUD_BACK = 0xFFE6DCFF.toInt()
        const val CLOUD_BACK_SHADE = 0xFFC8B6F2.toInt()
        const val CLOUD_SHADE = 0xFFE4DAFB.toInt()
        const val MOUTH = 0xFF5A1626.toInt()
        const val TONGUE = 0xFFFF7E95.toInt()

        private var cloudBack: Path? = null
        private var cloudFront: Path? = null

        /** Massa de trás da nuvem: união de círculos (calculada uma única vez). */
        fun cloudBackPath(): Path = cloudBack ?: union(
            floatArrayOf(-100f, 16f, 28f, -68f, -2f, 38f, -24f, -18f, 44f, 26f, -22f, 48f, 74f, -4f, 38f, 106f, 16f, 26f),
            -128f, -4f, 128f, 52f
        ).also { cloudBack = it }

        fun cloudFrontPath(): Path = cloudFront ?: union(
            floatArrayOf(-102f, 26f, 24f, -68f, 30f, 32f, -24f, 36f, 36f, 24f, 35f, 35f, 68f, 30f, 31f, 104f, 24f, 23f),
            -120f, 30f, 120f, 66f
        ).also { cloudFront = it }

        private fun union(circles: FloatArray, ol: Float, ot: Float, or: Float, ob: Float): Path {
            val p = Path()
            p.addOval(RectF(ol, ot, or, ob), Path.Direction.CW)
            val c = Path()
            var i = 0
            while (i < circles.size) {
                c.reset()
                c.addCircle(circles[i], circles[i + 1], circles[i + 2], Path.Direction.CW)
                p.op(c, Path.Op.UNION)
                i += 3
            }
            return p
        }
    }
}
