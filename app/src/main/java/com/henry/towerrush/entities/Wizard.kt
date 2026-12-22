package com.henry.towerrush.entities

import android.graphics.Bitmap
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
import com.henry.towerrush.media.aquatic.WaterBlockSkin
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
     *
     * [FINALE]: Duelo 1v1, vencedor: carrega energia no cajado e dispara o golpe final.
     * [KNOCKED]: Duelo 1v1, derrotado: atingido pelo golpe, perde a nuvem e cai para fora do mapa.
     */
    enum class Phase { HIDDEN, MASCOT, PRESENTING, CASTING, RETURNING, FALLEN, FINALE, KNOCKED }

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

    /** Nuvem equipada (cosmético). Trocar com o mago em cena faz a nuvem "nascer" com brilho. */
    var cloudStyle: CloudStyle = CloudStyle.CLASSIC
        set(value) {
            if (field != value) {
                swapFrom = field
                field = value
                if (phase != Phase.HIDDEN) { swapT = 0f; mountFx() }
            }
        }
    /** Troca de nuvem (só visual): a antiga encolhe e a nova cresce no lugar. -1 = inativa. */
    private var swapT = -1f
    private var swapFrom = CloudStyle.CLASSIC
    /** Nuvem a desenhar agora (a antiga, no começo da troca). */
    private val shownCloud: CloudStyle get() = if (swapT in 0f..CLOUD_SWAP_HALF) swapFrom else cloudStyle
    /** Efeito cosmético em volta do mago. */
    var auraStyle: AuraStyle = AuraStyle.NONE

    /** Brilho de "subir na nuvem" (s) — -1 = inativo. */
    private var mountT = -1f
    /** Arco-íris de vitória do Mago Arco-íris (s) — -1 = inativo. */
    private var rainbowArcT = -1f

    /** Efeito especial ao subir na nuvem (só as nuvens especiais têm um). */
    fun mountFx() {
        if (!cloudStyle.special) return
        mountT = 0f
        val cols = if (cloudStyle == CloudStyle.TIDAL) TIDAL_SPARKS else AURORA_SPARKS
        repeat(16) {
            val a = it * (2f * PI.toFloat() / 16f)
            spawn(x + cos(a) * 60f * scale, y + 20f * scale, cos(a) * 6f * scale, sin(a) * 2.2f * scale - 1.5f * scale, cols, 0)
        }
    }

    private fun victoryFx() {
        if (skin.look != WizardLook.RAINBOW) return
        rainbowArcT = 0f
        repeat(18) {
            val a = PI.toFloat() * (1f + it / 17f)
            spawn(x + cos(a) * 200f * scale, y - 200f * scale + sin(a) * 200f * scale, cos(a) * 2f * scale, -2f * scale, intArrayOf(skin.sparks[it % skin.sparks.size]), 0)
        }
    }

    /** Efeitos mágicos (não vocais) do personagem. */
    var soundListener: ((Wizard, WizardSfx) -> Unit)? = null
    /** Vocalizações do personagem (gritinhos, risadas...). */
    var voiceListener: ((Wizard, Voice) -> Unit)? = null

    /** Só o personagem, sem nuvem (exportar arte com fundo transparente). */
    internal var assetMode = false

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

    var homeX = 0f
        private set
    var homeY = 0f
        private set
    var homeScale = 1f
        private set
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
    internal var clock = Random.nextFloat() * 10f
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

    // ------------------------------------------------------------ finalização do duelo (1v1)
    private var finT = 0f
    private var finStage = 0
    private var finDir = 1f
    private var finTargetX = 0f
    private var finTargetY = 0f
    private var finStartX = 0f
    private var finStartY = 0f
    private var finX = 0f
    private var finY = 0f
    private val finTrailX = FloatArray(20)
    private val finTrailY = FloatArray(20)
    private var finTrailN = 0
    private var onFinaleImpact: (() -> Unit)? = null
    private var finImpactT = -1f
    private var finImpactX = 0f
    private var finImpactY = 0f
    // derrotado
    private var koT = 0f
    private var koStage = 0
    private var koDir = 1f
    private var koFloorY = 0f
    private var koDone = false
    private var onKnockedOut: (() -> Unit)? = null
    /** Rotação do corpo (graus) e opacidade do personagem (queda para fora do mapa). */
    private var spin = 0f
    private var spinVel = 0f
    private var bodyAlpha = 1f

    /** Vencedor carregando/disparando o golpe final, ou derrotado caindo. */
    val inFinale: Boolean get() = phase == Phase.FINALE || phase == Phase.KNOCKED
    /** O derrotado já saiu de cena (fim da queda). */
    val knockedOut: Boolean get() = phase == Phase.KNOCKED && koDone

    // ------------------------------------------------------------ pose (interpolada)
    internal class Pose {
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

    internal val pose = Pose()
    private val target = Pose()

    // geometria calculada por frame (coordenadas do corpo)
    internal var lHandX = 0f; private set
    internal var lHandY = 0f; private set
    internal var rHandX = 0f; private set
    internal var rHandY = 0f; private set
    internal var tipX = 0f; private set
    internal var tipY = 0f; private set
    internal var staffBotX = 0f; private set
    internal var staffBotY = 0f; private set
    internal var lArmAng = 0f; private set
    private var rArmAng = 0f
    internal var staffAng = 0f; private set
    private var bob = 0f
    private var jump = 0f
    internal var hatSway = 0f; private set
    private var hatVel = 0f
    private var cloudSquash = 0f
    internal var capeFlow = 0f; private set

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

    /** Floreio rápido do cajado ao colocar um bloco (só visual). */
    fun flourish() { flourishT = 0f; launchT = 0f }
    private var flourishT = -1f

    /** Tempo desde o último lançamento de magia (onda e faíscas do [WizardMagicFx]); -1 = nenhum. */
    private var launchT = -1f
    /** Força da magia em volta; muda aos poucos (apaga quando o mago é derrubado). */
    private var magicPower = 1f
    private val magicFrame = WizardMagicFx.Frame()

    /** Quanto o mago está conjurando agora (0..1): floreio, feitiço, construção com água, finalização. */
    internal val castAmount: Float
        get() {
            var c = 0f
            if (flourishT >= 0f) c = sin((flourishT / FLOURISH_TIME).coerceIn(0f, 1f) * PI.toFloat())
            if (phase == Phase.CASTING || phase == Phase.FINALE || conjureT >= 0f) c = maxOf(c, 1f)
            c = maxOf(c, ((pose.glow - 0.5f) / 1.1f).coerceIn(0f, 1f))
            return c
        }

    fun celebrate() = react(Action.CELEBRATE, 1.5f, Voice.APPROVE) { burst(x, y - 330f * scale, 14, 6f * scale); victoryFx() }
    fun expressSurprise() = react(Action.SURPRISED, 1.2f, Voice.SURPRISE) {}
    fun expressSad() = react(Action.SAD, 3.2f, Voice.LOSE) {}
    fun expressAngry(duration: Float = 2.6f) = react(Action.ANGRY, duration, Voice.GRUMBLE) {}
    fun taunt(duration: Float = 2.2f) = react(Action.TAUNT, duration, Voice.TAUNT) { burst(tipScreenX, tipScreenY, 8, 4f * scale) }
    /** Vitória: comemoração longa com grito. */
    fun celebrateLong(duration: Float = 4f) = react(Action.CELEBRATE, duration, Voice.CHEER) { burst(x, y - 330f * scale, 18, 7f * scale); victoryFx() }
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
        sfx(if (skin.look == WizardLook.AQUA) WizardSfx.AQUA_DROPS else WizardSfx.CLOUD_BREAK)
    }

    /** Topo da torre (tela) onde o mago vai pousar; chamado todo frame durante a queda. */
    fun updateLanding(x: Float, y: Float) {
        if (phase != Phase.FALLEN) return
        landX = x; landY = y
    }

    /**
     * Duelo 1v1, vencedor: para de passear, carrega energia no cajado e dispara o golpe final
     * (visual próprio de cada skin) em [targetX]/[targetY]. [onImpact] é chamado UMA vez, no
     * impacto. Sem como animar (mago fora de cena), o impacto acontece na hora.
     */
    fun finaleAttack(targetX: Float, targetY: Float, onImpact: () -> Unit) {
        if (!placed || phase == Phase.HIDDEN) { onImpact(); return }
        clearForFinale()
        phase = Phase.FINALE
        t = 0f
        finT = 0f
        finStage = 0
        finTargetX = targetX; finTargetY = targetY
        finDir = if (targetX >= x) 1f else -1f
        finTrailN = 0
        onFinaleImpact = onImpact
        pickAction(Action.FLOAT, 6f)
        voice(Voice.EFFORT)
        sfx(WizardSfx.FINALE_CHARGE)
    }

    /** Alvo do golpe (o rival pode se mexer um pouco enquanto a energia carrega). */
    fun retargetFinale(targetX: Float, targetY: Float) {
        if (phase != Phase.FINALE || finStage >= 2) return
        finTargetX = targetX; finTargetY = targetY
    }

    /** Duelo 1v1, derrotado: fica tenso esperando o golpe (sem passear). */
    fun braceForFinale() {
        if (!placed || phase == Phase.HIDDEN) return
        clearForFinale()
        if (phase != Phase.MASCOT && phase != Phase.RETURNING) { phase = Phase.RETURNING; t = 0f }
        pickAction(Action.WORRIED, 6f)
        voice(Voice.TENSION)
    }

    /**
     * Duelo 1v1, derrotado: atingido pelo golpe vindo de [fromX]. Reage ao impacto, a nuvem se
     * desfaz e ele cai girando para fora da área visível (abaixo de [floorY]), sumindo em
     * partículas. [onGone] é chamado UMA vez, quando ele sai de cena.
     */
    fun knockOut(fromX: Float, floorY: Float, onGone: () -> Unit) {
        if (!placed || phase == Phase.HIDDEN) { onGone(); return }
        if (phase == Phase.KNOCKED) return
        clearForFinale()
        phase = Phase.KNOCKED
        t = 0f
        koT = 0f
        koStage = 0
        koDone = false
        koDir = if (x >= fromX) 1f else -1f
        koFloorY = floorY
        oldCloudX = x; oldCloudY = y
        vx = koDir * 90f * scale; vy = -60f * scale
        spin = 0f; spinVel = 0f
        bodyAlpha = 1f
        onKnockedOut = onGone
        voice(Voice.HURT)
        burst(headScreenX, headScreenY, 14, 8f * scale)
    }

    /** Tela de resultado: o derrotado volta, com um "puf", para a faixa do resultado. */
    fun reappear() {
        if (phase != Phase.KNOCKED) return
        phase = Phase.MASCOT
        t = 0f
        koDone = false
        onKnockedOut = null
        spin = 0f; spinVel = 0f; bodyAlpha = 1f
        x = homeX; y = homeY; scale = homeScale
        vx = 0f; vy = 0f
        patrolTarget = x
        cloudPuffs(x, y - 120f * scale, 10)
        burst(x, y - 160f * scale, 12, 5f * scale)
        mountFx()
    }

    /** Cancela tudo que estiver em andamento antes da finalização (cartas, queda, conjuração). */
    private fun clearForFinale() {
        cancelConjure()
        if (phase == Phase.FALLEN) { onRecovered = null; fallT = 0f }
        currentCards = emptyList()
        onSpellComplete = null
        spellType = null
        hostileCast = false
        orbLaunched = false
        laughAfterImpact = -1f
        queuedVoice = null
        if (phase == Phase.PRESENTING || phase == Phase.CASTING || phase == Phase.FALLEN) {
            phase = Phase.RETURNING
            t = 0f
        }
    }

    /** Troca de skin na vitrine: reação de apresentação. */
    fun presentSkin() {
        if (phase == Phase.HIDDEN) return
        pickAction(Action.CELEBRATE, 1.4f)
        burst(x, y - 200f * scale, 26, 8f * scale)
        burst(tipScreenX, tipScreenY, 10, 6f * scale)
        voice(Voice.INTRO)
        victoryFx()
        mountFx()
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
        if (phase == Phase.FINALE || phase == Phase.KNOCKED) {
            // partida reiniciada/abandonada durante a finalização: volta ao normal sem callbacks
            onFinaleImpact = null
            onKnockedOut = null
            if (phase == Phase.KNOCKED) { x = homeX; y = homeY; scale = homeScale }
            spin = 0f; spinVel = 0f; bodyAlpha = 1f
            koDone = false
            phase = Phase.RETURNING
            t = 0f
            vx = 0f; vy = 0f
        }
        finImpactT = -1f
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
        if (flourishT >= 0f) { flourishT += dt; if (flourishT > FLOURISH_TIME) flourishT = -1f }
        if (launchT >= 0f) { launchT += dt; if (launchT > LAUNCH_FX_TIME) launchT = -1f }
        val magicGoal = if (phase == Phase.KNOCKED || phase == Phase.FALLEN) 0f else 1f - 0.45f * pose.hatDroop.coerceIn(0f, 1f)
        magicPower += (magicGoal - magicPower) * (dt * 5f).coerceAtMost(1f)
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
            Phase.FINALE -> updateFinale(dt)
            Phase.KNOCKED -> updateKnocked(dt)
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
        if (mountT >= 0f) { mountT += dt; if (mountT > MOUNT_TIME) mountT = -1f }
        if (swapT >= 0f) { swapT += dt; if (swapT > CLOUD_SWAP_HALF * 3f) swapT = -1f }
        if (rainbowArcT >= 0f) { rainbowArcT += dt; if (rainbowArcT > RAINBOW_ARC_TIME) rainbowArcT = -1f }
        if (finImpactT >= 0f) {
            finImpactT += dt
            if (finImpactT > FIN_IMPACT_LIFE) finImpactT = -1f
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
        val rate = when {
            conjureT >= 0f || phase == Phase.FALLEN || phase == Phase.KNOCKED -> 24f
            phase == Phase.FINALE -> 14f
            else -> 9f
        }
        pose.approach(target, 1f - exp(-rate * dt))
        computeGeometry()
        updateEmitters()
        updateParticles()
    }

    /** Pesos das ações espontâneas por personalidade. */
    private fun idleWeights(): Array<Pair<Action, Float>> = when (skin.look) {
        // Arco-íris: festeiro e sonhador — comemora, acena e brinca de magia o tempo todo
        WizardLook.RAINBOW -> arrayOf(
            Action.DRIFT to 2.2f, Action.LIE_DOWN to 1.2f, Action.SIT to 1.0f, Action.LOOK_AT_PLAYER to 1.6f,
            Action.LOOK_AROUND to 1.2f, Action.STAFF_FIDDLE to 1.3f, Action.MINI_MAGIC to 2.4f, Action.LAUGH to 1.8f,
            Action.ARM_WAVE to 1.8f, Action.CELEBRATE to 1.4f, Action.THINK to 0.4f, Action.FLOAT to 1.2f
        )
        WizardLook.RED -> arrayOf(
            Action.DRIFT to 3.0f, Action.LIE_DOWN to 0.7f, Action.SIT to 1.1f, Action.LOOK_AT_PLAYER to 1.4f,
            Action.LOOK_AROUND to 1.2f, Action.STAFF_FIDDLE to 1.6f, Action.MINI_MAGIC to 1.9f, Action.LAUGH to 1.6f,
            Action.ARM_WAVE to 1.8f, Action.CELEBRATE to 0.9f, Action.THINK to 0.3f, Action.FLOAT to 1.0f
        )
        WizardLook.BLUE -> arrayOf(
            Action.DRIFT to 1.6f, Action.LIE_DOWN to 1.0f, Action.SIT to 2.0f, Action.LOOK_AT_PLAYER to 1.4f,
            Action.LOOK_AROUND to 1.9f, Action.STAFF_FIDDLE to 1.8f, Action.MINI_MAGIC to 1.6f, Action.LAUGH to 0.5f,
            Action.ARM_WAVE to 0.6f, Action.CELEBRATE to 0.3f, Action.THINK to 2.4f, Action.FLOAT to 1.6f
        )
        WizardLook.PURPLE -> arrayOf(
            Action.DRIFT to 2.4f, Action.LIE_DOWN to 1.8f, Action.SIT to 1.4f, Action.LOOK_AT_PLAYER to 1.6f,
            Action.LOOK_AROUND to 1.5f, Action.STAFF_FIDDLE to 1.2f, Action.MINI_MAGIC to 2.3f, Action.LAUGH to 2.0f,
            Action.ARM_WAVE to 1.0f, Action.CELEBRATE to 0.5f, Action.THINK to 0.6f, Action.FLOAT to 1.0f
        )
        // Maré: sereno, flutua e brinca com a água; de vez em quando, uma onda de animação
        WizardLook.AQUA -> arrayOf(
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
        val pace = when (skin.look) { WizardLook.RED -> 0.8f; WizardLook.BLUE -> 1.2f; else -> 1f }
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
            launchT = 0f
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
        if (phase == Phase.KNOCKED) {
            moveKnocked(dt)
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
            Phase.FINALE -> {
                // para no lugar e sobe um pouco enquanto a energia cresce; recua no disparo
                val charge = smoothstep(0f, FIN_CHARGE_END, finT)
                val recoil = if (finStage >= 1) (1f - smoothstep(FIN_CHARGE_END, FIN_CHARGE_END + 0.45f, finT)) else 0f
                tx = x - finDir * recoil * 3f * scale
                ty = homeY - (34f * charge - 10f * recoil) * homeScale
                ts = homeScale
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
                    val amp = when (skin.look) { WizardLook.PURPLE -> 1.35f; WizardLook.BLUE -> 0.8f; else -> 1f }
                    ty += (sin(clock * 1.3f) * 7f * amp + sin(clock * 0.53f + 0.7f) * 5f - travel * 12f) * homeScale
                }
            }
        }
        val k = when (phase) { Phase.RETURNING -> 9f; Phase.FINALE -> 10f; else -> 14f }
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
        val personality = when (skin.look) { WizardLook.RED -> 1.25f; WizardLook.BLUE -> 0.8f; else -> 1f }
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
        when (skin.look) {
            WizardLook.RAINBOW -> { o.smile = 0.9f; o.eyeWide = 1.05f; o.lid = 0.1f }
            // Brasa: bravo e determinado, punho fechado para o lado (arte de referência)
            WizardLook.RED -> { o.anger = 0.12f; o.smile = 0.5f; o.eyeWide = 1.04f; o.lArm = 2.55f }
            WizardLook.BLUE -> { o.lid = 0.32f; o.smile = 0.55f }
            WizardLook.PURPLE -> { o.smirk = 0.8f; o.smile = 0.7f; o.lid = 0.26f }
            WizardLook.AQUA -> { o.lid = 0.18f; o.smile = 0.65f }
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
            Phase.FINALE -> applyFinalePose(o)
            Phase.KNOCKED -> applyKnockedPose(o)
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
                if (skin.look == WizardLook.RED) { o.lArm = 1.95f - 3.9f * env * 0.55f }
                if (skin.look == WizardLook.PURPLE) o.headTilt = sin(clock * 3f) * 6f * env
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
                if (skin.look == WizardLook.PURPLE) o.smirk = 1f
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
                if (skin.look == WizardLook.RED) { o.bodyDy -= abs(sin(actionT * 9f)) * 8f * env; o.mouthOpen = 0.4f * env }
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

    // ================================================================ finalização do duelo (1v1)

    /** Vencedor: carga → disparo → voo do projétil → impacto → comemoração. */
    private fun updateFinale(dt: Float) {
        finT += dt
        if (finStage == 0 && finT >= FIN_CHARGE_END) {
            // dispara: o golpe sai da ponta do cajado
            finStage = 1
            finStartX = tipScreenX; finStartY = tipScreenY
            finX = finStartX; finY = finStartY
            finTrailN = 0
            launchT = 0f
            sfx(WizardSfx.FINALE_LAUNCH)
            voice(Voice.CAST)
            burst(tipScreenX, tipScreenY, 24, 11f * scale)
        }
        if (finStage == 1) {
            val p = ((finT - FIN_CHARGE_END) / (FIN_FLIGHT_END - FIN_CHARGE_END)).coerceIn(0f, 1f)
            finalePosition(p)
            for (i in finTrailX.size - 1 downTo 1) { finTrailX[i] = finTrailX[i - 1]; finTrailY[i] = finTrailY[i - 1] }
            finTrailX[0] = finX; finTrailY[0] = finY
            if (finTrailN < finTrailX.size) finTrailN++
            if (finT >= FIN_FLIGHT_END) {
                finStage = 2
                finImpactT = 0f
                finImpactX = finTargetX; finImpactY = finTargetY
                impactParticles(finImpactX, finImpactY)
                sfx(if (skin.look == WizardLook.AQUA) WizardSfx.FINALE_WAVE else WizardSfx.FINALE_IMPACT)
                val cb = onFinaleImpact
                onFinaleImpact = null
                cb?.invoke()
            }
        }
        if (finStage == 2 && finT >= FIN_CELEBRATE_AT) {
            phase = Phase.MASCOT
            t = 0f
            vx = 0f
            patrolTarget = x
            pickAction(Action.CELEBRATE, 3.5f)
            voice(Voice.CHEER)
            burst(x, y - 330f * scale, 18, 7f * scale)
        }
    }

    /** Trajetória do golpe (0..1): acelera ao sair do cajado; cada skin tem o seu caminho. */
    private fun finalePosition(p: Float) {
        val e = p * (0.35f + 0.65f * p)
        val sx = finStartX; val sy = finStartY
        val ex = finTargetX; val ey = finTargetY
        val lift = when (skin.look) { WizardLook.AQUA -> -40f; WizardLook.PURPLE -> 180f; else -> 230f } * scale
        val cx = (sx + ex) * 0.5f
        val cy = minOf(sy, ey) - lift
        val a = 1f - e
        finX = a * a * sx + 2f * a * e * cx + e * e * ex
        finY = a * a * sy + 2f * a * e * cy + e * e * ey
        if (skin.look == WizardLook.PURPLE) {
            // travesso: o golpe vai ziguezagueando até o alvo
            finY += sin(p * 3f * PI.toFloat()) * 46f * scale * (1f - p)
        }
    }

    private fun applyFinalePose(o: Pose) {
        val q = smoothstep(0f, FIN_CHARGE_END, finT)
        o.lid = 0f; o.smirk = 0f
        when (finStage) {
            0 -> {
                // concentração: cajado bem alto, a outra mão ajudando a juntar a energia
                o.rArm = -1.3f; o.staff = -1.52f; o.lArm = -2.45f + 0.2f * q; o.palmMagic = 1f
                o.glow = 1.2f + 1.4f * q; o.anger = 0.3f + 0.45f * q; o.brow = 0.2f
                o.smile = 0.35f - 0.3f * q; o.mouthOpen = 0.12f + 0.4f * q; o.eyeWide = 1.05f + 0.12f * q
                o.shiver = 0.15f + 0.75f * q; o.bodyDy = -4f
                o.lookX = finDir * 0.85f; o.lookY = 0.1f
            }
            1 -> {
                // disparo: corpo inteiro empurra o golpe na direção do rival
                if (finDir > 0f) { o.rArm = -0.25f; o.staff = -0.6f; o.lArm = 2.6f }
                else { o.rArm = -2.85f; o.staff = -2.6f; o.lArm = 0.55f }
                o.lean = 8f * finDir; o.anger = 0.7f; o.mouthOpen = 0.9f; o.smile = 0.2f
                o.glow = 2f; o.eyeWide = 1.15f
                val dx = finX - headScreenX
                val dy = finY - headScreenY
                val d = hypot(dx, dy).coerceAtLeast(1f)
                o.lookX = dx / d; o.lookY = dy / d
            }
            else -> {
                // acertou: punho erguido e sorrisão
                o.bounce = 0.6f; o.lArm = -2.3f; o.rArm = -0.75f; o.staff = -1.05f
                o.eyeHappy = 1f; o.smile = 1f; o.mouthOpen = 0.8f; o.glow = 1.3f
            }
        }
    }

    private fun emitFinaleParticles() {
        val s = scale
        val colors = skin.sparks
        if (finStage == 0) {
            // energia convergindo para a ponta do cajado, cada vez mais rápida
            val q = (finT / FIN_CHARGE_END).coerceIn(0f, 1f)
            repeat(if (q > 0.5f) 2 else 1) {
                val a = Random.nextFloat() * 2f * PI.toFloat()
                val r = (170f - 40f * q) * s
                val sp = (3.2f + 3f * q) * s
                spawn(tipScreenX + cos(a) * r, tipScreenY + sin(a) * r, -cos(a) * sp, -sin(a) * sp, colors,
                    if (skin.look == WizardLook.AQUA && it == 0) 3 else -1)
            }
            if (skin.look == WizardLook.RED && Random.nextInt(3) == 0)
                spawn(x + (Random.nextFloat() - 0.5f) * 220f * s, y + 10f * s, 0f, -2.6f * s, colors, 2)
        } else if (finStage == 1) {
            // rastro de cada golpe
            when (skin.look) {
                WizardLook.RAINBOW -> {
                    // cometa arco-íris: faíscas de todas as cores no rastro
                    spawn(finX, finY, (Random.nextFloat() - 0.5f) * 3f * s, (Random.nextFloat() - 0.5f) * 3f * s, colors, 0)
                    if (Random.nextInt(2) == 0) spawn(finX, finY, -finDir * 2f * s, -0.6f * s, colors, 1)
                }
                WizardLook.RED -> repeat(2) { spawn(finX, finY, (Random.nextFloat() - 0.5f) * 2f * s, (Random.nextFloat() - 0.2f) * -2f * s, colors, 2) }
                WizardLook.BLUE -> spawn(finX + (Random.nextFloat() - 0.5f) * 30f * s, finY + (Random.nextFloat() - 0.5f) * 30f * s, 0f, 0.6f * s, colors, 0)
                WizardLook.PURPLE -> spawn(finX, finY, (Random.nextFloat() - 0.5f) * 2f * s, -1f * s, colors, 3)
                WizardLook.AQUA -> {
                    spawn(finX - finDir * 60f * s, finY - 40f * s, -finDir * 1.5f * s, -2.5f * s, colors, 4)
                    if (Random.nextInt(2) == 0) spawn(finX, finY + 20f * s, 0f, -1.4f * s, colors, 3)
                }
            }
        }
    }

    /** Partículas temáticas do impacto (lançadas pelo vencedor sobre o derrotado). */
    private fun impactParticles(cx: Float, cy: Float) {
        val s = scale
        burst(cx, cy, 30, 13f * s)
        when (skin.look) {
            WizardLook.RAINBOW -> {
                // explosão em anéis coloridos + nuvenzinhas rosadas
                repeat(24) {
                    val a = it * (2f * PI.toFloat() / 24f)
                    val v = (7f + (it % 3) * 2f) * s
                    spawn(cx, cy, cos(a) * v, sin(a) * v, intArrayOf(skin.sparks[it % skin.sparks.size]), 0)
                }
                repeat(5) { spawnPuff(cx, cy, (Random.nextFloat() - 0.5f) * 6f * s, (Random.nextFloat() - 0.6f) * 4f * s, 0xFFFFE1F6.toInt(), (22f + Random.nextFloat() * 18f) * s) }
            }
            WizardLook.RED -> repeat(18) {
                val a = Random.nextFloat() * 2f * PI.toFloat()
                spawn(cx, cy, cos(a) * 7f * s, sin(a) * 5f * s - 3f * s, skin.sparks, 2)
            }
            WizardLook.BLUE -> repeat(14) {
                val a = it * (PI.toFloat() / 7f)
                spawn(cx, cy, cos(a) * 9f * s, sin(a) * 9f * s, skin.sparks, 0)
            }
            WizardLook.PURPLE -> {
                repeat(12) { spawn(cx, cy, (Random.nextFloat() - 0.5f) * 10f * s, (Random.nextFloat() - 0.7f) * 9f * s, skin.sparks, 3) }
                repeat(6) { spawnPuff(cx, cy, (Random.nextFloat() - 0.5f) * 6f * s, (Random.nextFloat() - 0.5f) * 4f * s, 0xFFE3C8FF.toInt(), (24f + Random.nextFloat() * 18f) * s) }
            }
            WizardLook.AQUA -> {
                repeat(22) {
                    val a = -PI.toFloat() * (0.1f + 0.8f * Random.nextFloat())
                    val v = (5f + Random.nextFloat() * 7f) * s
                    spawn(cx, cy + 20f * s, cos(a) * v, sin(a) * v, skin.sparks, 4)
                }
                repeat(6) { spawnPuff(cx + (Random.nextFloat() - 0.5f) * 120f * s, cy + 30f * s, (Random.nextFloat() - 0.5f) * 4f * s, -1f * s, 0xFFE8FBFF.toInt(), (22f + Random.nextFloat() * 16f) * s) }
            }
        }
    }

    /** Carga: aura crescendo atrás do mago e energia girando na ponta do cajado. */
    private fun drawFinaleCharge(canvas: Canvas, behind: Boolean) {
        if (phase != Phase.FINALE) return
        val s = scale
        if (finStage == 0) {
            val q = (finT / FIN_CHARGE_END).coerceIn(0f, 1f)
            val pulse = 0.85f + 0.15f * sin(clock * (10f + 14f * q))
            if (behind) {
                softGlow(canvas, x, y - 190f * s, (260f + 180f * q) * s * pulse, skin.glow, (60 + 150 * q).toInt())
                return
            }
            val cx = tipScreenX; val cy = tipScreenY
            softGlow(canvas, cx, cy, (50f + 110f * q) * s * pulse, skin.glow, 235)
            stroke.shader = null
            for (i in 0 until 2) {
                val r = (78f - 34f * q + i * 26f) * s * (1f + 0.08f * sin(clock * 12f + i))
                stroke.color = withAlpha(skin.sparks[i % skin.sparks.size], (120 + 120 * q).toInt())
                stroke.strokeWidth = (4f + 3f * q) * s
                rect.set(cx - r, cy - r, cx + r, cy + r)
                val rot = clock * (if (i == 0) 260f else -340f)
                canvas.drawArc(rect, rot, 220f, false, stroke)
            }
            // faíscas elétricas de energia acumulada
            if (q > 0.35f) {
                stroke.color = withAlpha(Color.WHITE, (230 * q).toInt())
                stroke.strokeWidth = 3f * s
                val seed = (clock * 18f).toInt()
                for (k in 0 until 3) {
                    val a = ((seed * 37 + k * 71) % 360) * (PI.toFloat() / 180f)
                    var px0 = cx; var py0 = cy
                    for (seg in 1..3) {
                        val rr = (20f + seg * 22f) * s
                        val jit = (((seed + seg * 13 + k * 5) % 7) - 3) * 0.12f
                        val px1 = cx + cos(a + jit) * rr
                        val py1 = cy + sin(a + jit) * rr
                        canvas.drawLine(px0, py0, px1, py1, stroke)
                        px0 = px1; py0 = py1
                    }
                }
            }
            fill.color = withAlpha(Color.WHITE, 245)
            canvas.drawCircle(cx, cy, (10f + 24f * q) * s * pulse, fill)
            // raios no fim da carga: o golpe está pronto
            if (q > 0.7f) {
                val k = (q - 0.7f) / 0.3f
                stroke.color = withAlpha(skin.glow, (200 * k).toInt())
                stroke.strokeWidth = 4f * s
                for (i in 0 until 8) {
                    val a = clock * 3f + i * (PI.toFloat() / 4f)
                    canvas.drawLine(cx + cos(a) * 40f * s, cy + sin(a) * 40f * s, cx + cos(a) * (40f + 90f * k) * s, cy + sin(a) * (40f + 90f * k) * s, stroke)
                }
            }
        } else if (!behind && finStage == 1 && finT < FIN_CHARGE_END + 0.18f) {
            // clarão de disparo na ponta do cajado
            val k = 1f - (finT - FIN_CHARGE_END) / 0.18f
            softGlow(canvas, finStartX, finStartY, 150f * s * (1.4f - k * 0.4f), Color.WHITE, (230 * k).toInt())
        }
    }

    /** O golpe em voo: cada skin tem a sua forma. */
    private fun drawFinaleProjectile(canvas: Canvas) {
        if (phase != Phase.FINALE || finStage != 1) return
        val s = scale
        val col = skin.glow
        // rastro luminoso
        for (i in finTrailN - 1 downTo 1) {
            val k = 1f - i / finTrailN.toFloat()
            fill.color = withAlpha(if (i % 2 == 0) col else skin.sparks[0], (170 * k).toInt())
            canvas.drawCircle(finTrailX[i], finTrailY[i], (if (skin.look == WizardLook.AQUA) 30f else 26f) * s * k, fill)
        }
        val dx = if (finTrailN > 1) finX - finTrailX[1] else finDir
        val dy = if (finTrailN > 1) finY - finTrailY[1] else 0f
        val ang = atan2(dy, dx) * 180f / PI.toFloat()
        when (skin.look) {
            WizardLook.RAINBOW -> {
                // cometa arco-íris: anéis de cor em volta de uma estrela branca
                softGlow(canvas, finX, finY, 160f * s, 0xFFFFC2F0.toInt(), 235)
                val cols = skin.sparks
                for (i in cols.indices.reversed()) {
                    fill.color = cols[i]
                    canvas.drawCircle(finX, finY, (26f + i * 9f) * s, fill)
                }
                fill.color = Color.WHITE
                drawStar(canvas, finX, finY, 34f * s, clock * 6f)
            }
            WizardLook.RED -> {
                // bola de fogo com chamas apontando para trás
                softGlow(canvas, finX, finY, 150f * s, 0xFFFF7A2E.toInt(), 235)
                canvas.save()
                canvas.rotate(ang - 90f, finX, finY)
                fill.color = 0xFFFF5A3C.toInt()
                drawFlame(canvas, finX, finY - 70f * s, 190f * s, 0f)
                fill.color = 0xFFFFB13B.toInt()
                drawFlame(canvas, finX, finY - 50f * s, 140f * s, 1f)
                fill.color = 0xFFFFF3B0.toInt()
                drawFlame(canvas, finX, finY - 30f * s, 80f * s, 2f)
                canvas.restore()
                fill.color = Color.WHITE
                canvas.drawCircle(finX, finY, 26f * s, fill)
            }
            WizardLook.BLUE -> {
                // cometa de cristal: estrela girando com cristais em órbita
                softGlow(canvas, finX, finY, 140f * s, 0xFF7BE8FF.toInt(), 235)
                fill.color = 0xFFE4F8FF.toInt()
                drawStar(canvas, finX, finY, 52f * s, clock * 9f)
                fill.color = Color.WHITE
                canvas.drawCircle(finX, finY, 16f * s, fill)
                fill.color = 0xFFA8EEFF.toInt()
                for (i in 0 until 5) {
                    val a = clock * 7f + i * (2f * PI.toFloat() / 5f)
                    drawSparkle(canvas, finX + cos(a) * 74f * s, finY + sin(a) * 74f * s, 16f * s)
                }
            }
            WizardLook.PURPLE -> {
                // orbe travesso: espirais girando e um brilho que muda de cor
                softGlow(canvas, finX, finY, 140f * s, 0xFFFF8CE6.toInt(), 235)
                stroke.shader = null
                for (i in 0 until 3) {
                    stroke.color = withAlpha(skin.sparks[i], 235)
                    stroke.strokeWidth = 7f * s
                    val r = (34f + i * 16f) * s
                    rect.set(finX - r, finY - r, finX + r, finY + r)
                    canvas.drawArc(rect, clock * (420f + i * 90f) * (if (i % 2 == 0) 1f else -1f), 200f, false, stroke)
                }
                fill.color = if (sin(clock * 16f) > 0f) 0xFF7CFFCB.toInt() else 0xFFFF8CE6.toInt()
                canvas.drawCircle(finX, finY, 24f * s, fill)
                fill.color = Color.WHITE
                canvas.drawCircle(finX - 7f * s, finY - 7f * s, 9f * s, fill)
            }
            WizardLook.AQUA -> {
                // grande onda: crista de água com espuma, sempre "de pé" e virada para o alvo
                softGlow(canvas, finX, finY, 170f * s, 0xFF6FE6FF.toInt(), 220)
                canvas.save()
                canvas.translate(finX, finY)
                canvas.scale(finDir * s, s)
                path2.reset()
                path2.moveTo(-240f, 60f)
                path2.cubicTo(-160f, -20f, -50f, -130f, 50f, -100f)
                path2.cubicTo(120f, -80f, 120f, -10f, 70f, 10f)
                path2.cubicTo(60f, -30f, 20f, -40f, 0f, -20f)
                path2.quadTo(-40f, 30f, 20f, 60f)
                path2.close()
                fill.color = 0xF01C8FD6.toInt()
                canvas.drawPath(path2, fill)
                stroke.shader = null
                stroke.color = 0xFF0A2140.toInt()
                stroke.strokeWidth = 5f
                canvas.drawPath(path2, stroke)
                // faixa clara interna
                stroke.color = 0xCC5ACCF5.toInt()
                stroke.strokeWidth = 16f
                path.reset()
                path.moveTo(-180f, 30f)
                path.cubicTo(-110f, -30f, -30f, -90f, 40f, -78f)
                canvas.drawPath(path, stroke)
                // espuma na crista
                fill.color = Color.WHITE
                for (i in 0 until 7) {
                    val k = i / 6f
                    val fx = -150f + 230f * k
                    val fy = -40f - 70f * sin(k * PI.toFloat() * 0.9f) + sin(clock * 14f + i) * 5f
                    canvas.drawCircle(fx, fy, 13f + 6f * sin(clock * 9f + i * 1.7f), fill)
                }
                canvas.restore()
            }
        }
    }

    /** Explosão temática no rival + "K.O.!". */
    private fun drawFinaleImpact(canvas: Canvas) {
        if (finImpactT < 0f) return
        val s = scale
        val p = (finImpactT / FIN_IMPACT_LIFE).coerceIn(0f, 1f)
        val e = 1f - (1f - p) * (1f - p)
        val cx = finImpactX; val cy = finImpactY
        val col = skin.glow
        // clarão inicial
        if (p < 0.22f) {
            val k = 1f - p / 0.22f
            softGlow(canvas, cx, cy, 260f * s * (0.6f + p * 2f), Color.WHITE, (255 * k).toInt())
        }
        // ondas de choque
        stroke.shader = null
        stroke.color = withAlpha(col, ((1f - p) * 235).toInt())
        stroke.strokeWidth = 22f * s * (1f - p) + 1f
        canvas.drawCircle(cx, cy, (60f + 420f * e) * s, stroke)
        if (p > 0.08f) {
            val p2 = ((p - 0.08f) / 0.92f)
            stroke.color = withAlpha(Color.WHITE, ((1f - p2) * 200).toInt())
            stroke.strokeWidth = 10f * s * (1f - p2) + 1f
            canvas.drawCircle(cx, cy, (40f + 300f * (1f - (1f - p2) * (1f - p2))) * s, stroke)
        }
        val a = ((1f - p) * 255).toInt()
        when (skin.look) {
            WizardLook.RAINBOW -> {
                // arco-íris se abrindo sobre o alvo
                stroke.strokeWidth = 12f * s * (1f - p) + 1f
                val cols = skin.sparks
                for (i in cols.indices) {
                    stroke.color = withAlpha(cols[i], a)
                    val r = (60f + 200f * e + i * 14f) * s
                    rect.set(cx - r, cy - r, cx + r, cy + r)
                    canvas.drawArc(rect, 180f, 180f, false, stroke)
                }
            }
            WizardLook.RED -> for (i in 0 until 7) {
                // bolhas de fogo se expandindo
                val ang = i * 0.9f
                val d = 90f * e * s * (0.6f + (i % 3) * 0.3f)
                val r = (60f + 50f * (i % 2)) * s * (0.5f + e)
                softGlow(canvas, cx + cos(ang) * d, cy + sin(ang) * d * 0.7f, r, if (i % 2 == 0) 0xFFFF7A2E.toInt() else 0xFFFFD34A.toInt(), a)
            }
            WizardLook.BLUE -> {
                // espinhos de cristal irradiando
                stroke.color = withAlpha(0xFFE4F8FF.toInt(), a)
                stroke.strokeWidth = 9f * s * (1f - p) + 1f
                for (i in 0 until 10) {
                    val ang = i * (PI.toFloat() / 5f) + 0.2f
                    val r0 = 40f * s
                    val r1 = (80f + 240f * e) * s * (if (i % 2 == 0) 1f else 0.7f)
                    canvas.drawLine(cx + cos(ang) * r0, cy + sin(ang) * r0, cx + cos(ang) * r1, cy + sin(ang) * r1, stroke)
                }
                fill.color = withAlpha(Color.WHITE, a)
                drawStar(canvas, cx, cy, 70f * s * (1f - p * 0.5f), p * 4f)
            }
            WizardLook.PURPLE -> {
                // redemoinho de magia travessa
                stroke.strokeWidth = 8f * s * (1f - p) + 1f
                for (i in 0 until 3) {
                    stroke.color = withAlpha(skin.sparks[i], a)
                    val r = (50f + 120f * e + i * 30f) * s
                    rect.set(cx - r, cy - r, cx + r, cy + r)
                    canvas.drawArc(rect, p * 720f + i * 120f, 160f, false, stroke)
                }
            }
            WizardLook.AQUA -> {
                // coroa de água: gotas subindo em leque
                fill.color = withAlpha(0xFF6FE6FF.toInt(), a)
                for (i in 0 until 11) {
                    val k = i / 10f
                    val ang = PI.toFloat() * (1.1f + 0.8f * k)
                    val d = (60f + 260f * e) * s
                    val gx = cx + cos(ang) * d
                    val gy = cy + 30f * s + sin(ang) * d * 1.1f + 260f * s * p * p
                    dropPath(path2, gx, gy, 16f * s * (1f - p * 0.5f))
                    canvas.drawPath(path2, fill)
                }
                rect.set(cx - 240f * s * e, cy + 20f * s, cx + 240f * s * e, cy + 70f * s)
                stroke.color = withAlpha(Color.WHITE, a)
                stroke.strokeWidth = 7f * s
                canvas.drawOval(rect, stroke)
            }
        }
        // K.O.!
        val tp = (finImpactT / 0.18f).coerceIn(0f, 1f)
        val pop = 0.4f + 0.75f * easeOutBack(tp)
        val ta = if (p < 0.7f) 255 else ((1f - (p - 0.7f) / 0.3f) * 255f).toInt()
        canvas.save()
        canvas.scale(pop, pop, cx, cy - 180f * s)
        canvas.rotate(-8f, cx, cy - 180f * s)
        textPaint.textSize = 120f * s
        textPaint.color = withAlpha(0xFF1D0A45.toInt(), ta)
        canvas.drawText("K.O.!", cx + 6f * s, cy - 150f * s + 8f * s, textPaint)
        textPaint.color = withAlpha(0xFFFFE27A.toInt(), ta)
        canvas.drawText("K.O.!", cx, cy - 150f * s, textPaint)
        canvas.restore()
    }

    /** Derrotado: reação ao golpe → nuvem se desfaz → queda girando para fora do mapa. */
    private fun updateKnocked(dt: Float) {
        koT += dt
        if (koStage == 0 && koT >= KO_HIT_END) {
            koStage = 1
            sfx(if (skin.look == WizardLook.AQUA) WizardSfx.AQUA_DROPS else WizardSfx.CLOUD_BREAK)
            sfx(WizardSfx.KO_FALL)
            voice(Voice.LOSE)
            cloudPuffs(oldCloudX, oldCloudY, 18)
            vx = koDir * 250f * scale
            vy = -540f * scale
            spinVel = koDir * (380f + Random.nextFloat() * 120f)
        }
        val gone = y - 500f * scale > koFloorY
        if (!koDone && (gone || koT > KO_MAX)) {
            koDone = true
            if (!gone) {
                // ainda visível no fim do tempo: some num "puf" de fumaça e brilho
                cloudPuffs(x, y - 160f * scale, 12)
                burst(x, y - 160f * scale, 16, 7f * scale)
            }
            val cb = onKnockedOut
            onKnockedOut = null
            cb?.invoke()
        }
    }

    private fun moveKnocked(dt: Float) {
        if (koDone) return
        if (koStage == 0) {
            // tranco do golpe: empurrado para trás, tremendo
            val q = (koT / KO_HIT_END).coerceIn(0f, 1f)
            x += vx * dt
            vx *= exp(-5f * dt)
            y = oldCloudY - sin(q * PI.toFloat()) * 26f * scale + sin(clock * 70f) * 3f * scale
            vy = 0f
        } else {
            vy += KO_GRAVITY * scale * dt
            x += vx * dt
            y += vy * dt
            spin += spinVel * dt
        }
        // vai se desfazendo enquanto cai; se o tempo acabar ainda na tela, termina de sumir
        bodyAlpha = (1f - 0.3f * smoothstep(0.9f, 1.9f, koT)) * (1f - smoothstep(KO_MAX - 0.6f, KO_MAX, koT))
        secondaryMotion(dt)
    }

    private fun applyKnockedPose(o: Pose) {
        o.lid = 0f; o.smirk = 0f; o.anger = 0f
        if (koStage == 0) {
            o.eyeWide = 1.5f; o.brow = 1f; o.mouthO = 1f; o.smile = 0f
            o.lArm = -2.6f; o.rArm = -0.45f; o.staff = -0.9f; o.hatDroop = 0.8f
            o.tilt = -14f * koDir; o.bodyDy = -8f; o.glow = 0.2f; o.lookX = -koDir * 0.8f; o.lookY = 0f
        } else {
            o.eyeWide = 1.4f; o.brow = 1f; o.mouthOpen = 0.9f; o.mouthO = 0.6f; o.smile = -0.4f
            o.lArm = -2.1f + sin(clock * 20f) * 0.8f
            o.rArm = -0.9f + sin(clock * 17f + 1f) * 0.7f
            o.staff = -1f + sin(clock * 13f) * 0.5f
            o.flail = 1f; o.hatDroop = 1f; o.glow = 0.2f; o.lookX = 0f; o.lookY = -0.6f
        }
    }

    private fun emitKnockedParticles() {
        if (koDone) return
        val s = scale
        if (koStage == 0) {
            if (Random.nextInt(2) == 0) spawn(headScreenX + (Random.nextFloat() - 0.5f) * 80f * s, headScreenY, 0f, -2f * s, STAR_COLORS, 0)
            return
        }
        // rastro de fumaça e magia se desfazendo
        if (Random.nextInt(2) == 0)
            spawnPuff(x + (Random.nextFloat() - 0.5f) * 80f * s, y - (100f + Random.nextFloat() * 160f) * s,
                0f, -0.8f * s, 0xFFD9D0EE.toInt(), (14f + Random.nextFloat() * 12f) * s)
        if (Random.nextInt(2) == 0)
            spawn(x + (Random.nextFloat() - 0.5f) * 200f * s, y - Random.nextFloat() * 300f * s, 0f, -1.6f * s, skin.sparks, 0)
    }

    // ================================================================ queda e volta (1v1)

    /** Avança a sequência e dispara sons/partículas na virada de cada etapa. */
    private fun updateFall(dt: Float) {
        fallT += dt
        val ft = fallT
        val aqua = skin.look == WizardLook.AQUA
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
        mountFx()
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
        val aqua = skin.look == WizardLook.AQUA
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
        if (skin.look == WizardLook.AQUA) repeat(n / 2) {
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
        if (assetMode) return
        val ps = pose
        if (phase == Phase.KNOCKED) {
            // a nuvem do derrotado treme com o golpe e se desfaz onde estava (ele cai sem ela)
            val fade = 1f - smoothstep(KO_HIT_END - 0.05f, KO_HIT_END + 0.4f, koT)
            if (fade <= 0.01f) return
            val shake = sin(clock * 60f) * 10f * (1f - fade * 0.3f)
            val grow = 1f + 0.5f * (1f - fade)
            canvas.save()
            canvas.translate((oldCloudX - x) / scale + shake, (oldCloudY - y) / scale + 30f * (1f - fade))
            canvas.scale(grow, grow * (0.65f + 0.35f * fade))
            canvas.saveLayerAlpha(-260f, -140f, 260f, 260f, (255 * fade).toInt())
            if (front) drawCloudFront(canvas) else drawCloudBack(canvas)
            canvas.restore()
            canvas.restore()
            return
        }
        if (phase != Phase.FALLEN) {
            canvas.save()
            canvas.translate(0f, bob * 0.55f)
            canvas.scale(1f + 0.45f * ps.lie - cloudSquash, 1f + cloudSquash)
            if (swapT >= 0f) {
                val k = if (swapT <= CLOUD_SWAP_HALF) 1f - 0.75f * smoothstep(0f, CLOUD_SWAP_HALF, swapT)
                else 0.25f + 0.75f * easeOutBack(((swapT - CLOUD_SWAP_HALF) / (CLOUD_SWAP_HALF * 2f)).coerceIn(0f, 1f))
                canvas.scale(k, k, 0f, 40f)
            }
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
            canvas.saveLayerAlpha(-260f, -140f, 260f, 260f, (255 * fade).toInt())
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
            canvas.saveLayerAlpha(-260f, -140f, 260f, 260f, (255 * smoothstep(0f, 0.35f, form)).toInt())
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

    private fun staffLen(): Float = when (skin.look) { WizardLook.RED -> 118f; WizardLook.BLUE -> 168f; else -> 150f }
    private fun staffBack(): Float = when (skin.look) { WizardLook.RED -> 34f; WizardLook.BLUE -> 92f; else -> 70f }

    private fun computeGeometry() {
        val ps = pose
        bob = sin(clock * 2.2f) * 7f
        jump = abs(sin(clock * 8.5f)) * 26f * ps.bounce + abs(sin(clock * 15f)) * 6f * ps.laugh
        if (ps.lie > 0.3f) bob *= 1f - ps.lie
        if (phase == Phase.FALLEN && fallT < CONJURE_END) bob = 0f
        if (phase == Phase.KNOCKED) bob = 0f

        lArmAng = ps.lArm + sin(clock * 9f) * 0.38f * ps.wave + sin(clock * 1.3f) * 0.04f
        // arte nova: em repouso o cajado fica erguido ao lado do chapéu, como na referência
        val rest = if (newArt) (1f - abs(ps.rArm - 1.15f) / 0.5f).coerceIn(0f, 1f) else 0f
        rArmAng = ps.rArm - 0.95f * rest + sin(clock * 5f + 1f) * 0.22f * ps.fiddle + sin(clock * 1.1f) * 0.03f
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
        // magos desenhados pela ilustração: poderes saem do cajado e da mão livre da imagem
        WizardSprites.spec(skin.id)?.let { sp ->
            if (WizardSprites.tip(skin.id, clock, pose, castAmount, mapPts)) { tipX = mapPts[0]; tipY = mapPts[1] }
            lHandX = WizardSprites.bodyX(sp, sp.fistX); lHandY = WizardSprites.bodyY(sp, sp.fistY) + 26f
        }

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
        if (phase == Phase.FINALE) emitFinaleParticles()
        if (phase == Phase.KNOCKED) emitKnockedParticles()
        val colors = skin.sparks
        val idleRate = if (auraBoost > 0.5f) 9 else 18
        if (phase == Phase.MASCOT && Random.nextInt(idleRate) == 0) {
            emit(tipScreenX, tipScreenY, colors, 2.5f)
        }
        // Brasa solta brasas da varinha; Arteiro, bolhinhas da nuvem
        if (phase != Phase.HIDDEN && skin.look == WizardLook.RED && Random.nextInt(14) == 0) {
            spawn(tipScreenX + (Random.nextFloat() - 0.5f) * 14f * scale, tipScreenY, (Random.nextFloat() - 0.5f) * 1.2f * scale, -2.2f * scale, colors, 2)
        }
        if (phase != Phase.HIDDEN && skin.look == WizardLook.PURPLE && Random.nextInt(24) == 0) {
            spawn(x + (Random.nextFloat() - 0.5f) * 200f * scale, y + 10f * scale, (Random.nextFloat() - 0.5f) * 0.8f * scale, -1.4f * scale, colors, 3)
        }
        if (phase != Phase.HIDDEN && skin.look == WizardLook.AQUA) {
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

    private fun defaultShape(): Int = when (skin.look) {
        WizardLook.RAINBOW -> if (Random.nextInt(3) == 0) 1 else 0
        WizardLook.RED -> if (Random.nextInt(3) == 0) 0 else 2
        WizardLook.BLUE -> if (Random.nextInt(4) == 0) 1 else 0
        WizardLook.PURPLE -> if (Random.nextInt(3) == 0) 3 else 0
        WizardLook.AQUA -> when (Random.nextInt(3)) { 0 -> 3; 1 -> 4; else -> 0 }  // bolhas, gotas e brilhos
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
        if (phase != Phase.HIDDEN && placed && !(phase == Phase.KNOCKED && (koDone || bodyAlpha <= 0.01f))) {
            drawGatherCircle(canvas)
            drawFinaleCharge(canvas, behind = true)
            if (bodyAlpha < 0.99f) {
                // camada do tamanho da tela: uma caixa em volta do mago cortaria a magia
                canvas.saveLayerAlpha(null, (255 * bodyAlpha).toInt())
                drawCharacter(canvas)
                canvas.restore()
            } else {
                drawCharacter(canvas)
            }
            drawFinaleCharge(canvas, behind = false)
        }
        drawOrb(canvas)
        drawImpact(canvas)
        drawFinaleProjectile(canvas)
        drawParticles(canvas)
        drawFinaleImpact(canvas)
    }

    /** Só a nuvem animada, centrada na origem (cards da aba Nuvens). */
    fun drawCloudOnly(canvas: Canvas) {
        canvas.save()
        canvas.translate(0f, sin(clock * 1.7f) * 5f - 36f)
        drawCloudBack(canvas)
        drawCloudFront(canvas)
        drawMountRing(canvas)
        canvas.restore()
    }

    /** Só o efeito animado, centrado na origem (cards da aba Cometas). */
    fun drawAuraOnly(canvas: Canvas) {
        canvas.save()
        canvas.translate(0f, 180f)
        drawAura(canvas, behind = true, size = CARD_AURA_SIZE)
        drawAura(canvas, behind = false, size = CARD_AURA_SIZE)
        canvas.restore()
    }

    private fun drawCharacter(canvas: Canvas) {
        val ps = pose
        canvas.save()
        canvas.translate(x, y)
        canvas.scale(scale, scale)

        // aura própria (sempre sutil; forte na vitrine)
        val pulse = 0.8f + 0.2f * sin(clock * 2.1f)
        val auraA = ((22f + 158f * auraBoost) * pulse + 50f * (ps.glow - 0.35f).coerceAtLeast(0f)).toInt().coerceIn(0, 200)
        softGlow(canvas, 0f, -190f, 250f + 40f * auraBoost, skin.glow, auraA)

        drawSummonRing(canvas)
        drawRainbowArc(canvas)
        drawAuraFit(canvas, behind = true)
        drawCloudLayer(canvas, front = false)
        drawMagic(canvas, front = false)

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

        drawMagic(canvas, front = true)
        if (ps.zzz > 0.05f) drawZzz(canvas, ps.zzz)
        if (!WizardMagicFx.has(skin.id)) drawOrbitSparkles(canvas)
        drawAuraFit(canvas, behind = false)
        drawMountRing(canvas)
        canvas.restore()
    }

    /**
     * Magia em volta do mago, fora do corpo e da nuvem: acompanha o flutuar e o pulo, mas não gira
     * nem se deforma com o personagem. A ponta do cajado vem da pose atual.
     */
    private fun drawMagic(canvas: Canvas, front: Boolean) {
        val f = magicFrame
        val lift = bob + pose.bodyDy + 34f * pose.sit - jump
        mapPts[0] = tipX; mapPts[1] = tipY
        localBodyMatrix().mapPoints(mapPts)
        f.tipX = mapPts[0]; f.tipY = mapPts[1] - lift
        f.clock = clock; f.power = magicPower; f.ribbons = 1f - smoothstep(0.1f, 0.6f, pose.lie); f.cast = castAmount
        f.launch = if (launchT >= 0f) launchT / LAUNCH_FX_TIME else -1f
        f.drag = (pose.tilt / 14f).coerceIn(-1.5f, 1.5f)
        canvas.save()
        canvas.translate(0f, lift)
        if (front) WizardMagicFx.drawFront(canvas, skin.id, f) else WizardMagicFx.drawBack(canvas, skin.id, f)
        canvas.restore()
    }

    private val localMatrix = Matrix()
    private fun localBodyMatrix(): Matrix {
        val ps = pose
        localMatrix.reset()
        localMatrix.setTranslate(0f, bob + ps.bodyDy + 34f * ps.sit - jump)
        localMatrix.preTranslate(100f * ps.lie, -48f * ps.lie)
        localMatrix.preRotate(-80f * ps.lie + ps.tilt, 0f, -10f)
        if (spin != 0f) localMatrix.preRotate(spin, 0f, -170f)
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

    /** Com os magos ilustrados a nuvem fica maior, no tamanho do desenho. */
    private val cloudK: Float get() = if (WizardSprites.spec(skin.id) != null) 1.3f else 1f
    /** ...e um pouco mais baixa, para os pés da ilustração pisarem nela sem sumir. */
    private val cloudDy: Float get() = if (WizardSprites.spec(skin.id) != null) 34f else 0f

    private fun drawCloudBack(canvas: Canvas) {
        canvas.save(); canvas.translate(0f, cloudDy); canvas.scale(cloudK, cloudK, 0f, 10f)
        drawCloudBackShape(canvas)
        canvas.restore()
    }

    private fun drawCloudFront(canvas: Canvas) {
        canvas.save(); canvas.translate(0f, cloudDy); canvas.scale(cloudK, cloudK, 0f, 10f)
        drawCloudFrontShape(canvas)
        canvas.restore()
    }

    private fun drawCloudBackShape(canvas: Canvas) {
        if (shownCloud == CloudStyle.AURORA) { drawAuroraBack(canvas); return }
        if (shownCloud == CloudStyle.TIDAL) { drawTidalBack(canvas); return }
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

    private fun drawCloudFrontShape(canvas: Canvas) {
        if (shownCloud == CloudStyle.TIDAL) { drawTidalFront(canvas); return }
        if (shownCloud == CloudStyle.AURORA) {
            drawAuroraFront(canvas)
            if (skin.look == WizardLook.AQUA) drawCloudWater(canvas)
            return
        }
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
        rect.set(-96f, -12f, -44f, 40f); canvas.drawArc(rect, 200f, 70f, false, stroke)
        rect.set(-56f, -30f, 8f, 34f); canvas.drawArc(rect, 205f, 70f, false, stroke)
        rect.set(-2f, -26f, 58f, 34f); canvas.drawArc(rect, 215f, 55f, false, stroke)

        for (i in 0 until 3) {
            val tw = 0.5f + 0.5f * sin(clock * 3.3f + i * 2.1f)
            fill.color = withAlpha(skin.sparks[i % skin.sparks.size], (220 * tw).toInt())
            drawSparkle(canvas, -70f + i * 70f + sin(clock + i) * 6f, 26f + (i % 2) * 12f, 5f + 4f * tw)
        }
        if (skin.look == WizardLook.AQUA) drawCloudWater(canvas)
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

    private val art = WizardArt(this)
    /** Arte atual dos 8 magos (2D com volume, ver [HeroArt]); [WizardArt] ficou como reserva. */
    private val hero = HeroArt(this)
    /** Todos os magos usam a arte nova em estilo rabisco (ver [WizardArt]). */
    private val newArt: Boolean get() = true

    private fun drawBody(canvas: Canvas) {
        if (WizardSprites.draw(canvas, skin.id, clock, pose, castAmount)) return
        hero.drawBody(canvas); return
        if (newArt) { art.drawBody(canvas); return }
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
        when (s.look) {
            WizardLook.RAINBOW -> {
                // barra em nuvenzinhas
                path.quadTo(-130f + fl, 6f, -104f + fl * 0.85f, -10f)
                path.quadTo(-92f + fl * 0.8f, 6f, -76f + fl * 0.7f, -10f)
                path.quadTo(-66f + fl * 0.65f, 4f, -60f + fl * 0.6f, -18f)
            }
            WizardLook.RED -> {
                // barra em labaredas
                path.lineTo(-104f + fl, -34f + wave * 0.5f)
                path.lineTo(-84f + fl * 0.8f, -12f)
                path.lineTo(-60f + fl * 0.6f, -30f)
            }
            WizardLook.BLUE -> path.quadTo(-100f + fl, -4f, -60f + fl * 0.5f, -16f)
            WizardLook.PURPLE -> {
                path.quadTo(-118f + fl, 2f, -96f + fl * 0.8f, -14f)
                path.quadTo(-80f + fl * 0.7f, 0f, -60f + fl * 0.6f, -18f)
            }
            WizardLook.AQUA -> {
                // barra em ondas que "quebram" para fora
                path.quadTo(-140f + fl, 4f, -112f + fl * 0.9f, -8f + wave * 0.4f)
                path.quadTo(-100f + fl * 0.8f, -26f, -86f + fl * 0.8f, -10f)
                path.quadTo(-74f + fl * 0.7f, 4f, -60f + fl * 0.6f, -16f)
            }
        }
        path.lineTo(60f + fl * 0.6f, -18f)
        when (s.look) {
            WizardLook.RAINBOW -> {
                path.quadTo(66f + fl * 0.65f, 4f, 76f + fl * 0.7f, -10f)
                path.quadTo(92f + fl * 0.8f, 6f, 104f + fl * 0.85f, -10f)
                path.quadTo(130f + fl, 6f, 134f + fl - wave, -18f)
            }
            WizardLook.RED -> {
                path.lineTo(84f + fl * 0.8f, -12f)
                path.lineTo(104f + fl, -34f - wave * 0.5f)
            }
            WizardLook.BLUE -> path.quadTo(100f + fl, -4f, 134f + fl - wave, -18f)
            WizardLook.PURPLE -> {
                path.quadTo(80f + fl * 0.7f, 0f, 96f + fl * 0.8f, -14f)
                path.quadTo(118f + fl, 2f, 134f + fl - wave, -18f)
            }
            WizardLook.AQUA -> {
                path.quadTo(74f + fl * 0.7f, 4f, 86f + fl * 0.8f, -10f)
                path.quadTo(100f + fl * 0.8f, -26f, 112f + fl * 0.9f, -8f - wave * 0.4f)
                path.quadTo(140f + fl, 4f, 134f + fl - wave, -18f)
            }
        }
        path.lineTo(134f + fl - wave, -18f)
        path.cubicTo(128f + fl * 0.6f, -70f, 96f, -120f, 46f, -156f)
        path.close()
        inked(canvas, path, if (s.look == WizardLook.RAINBOW) 0xFFF1E4FF.toInt() else s.lining) {
            if (s.look == WizardLook.RAINBOW) rainbowFabric(canvas, -150f, -170f, 150f, 10f, 120)
            // lado de dentro em sombra
            fill.color = withAlpha(s.ink, 60)
            rect.set(-30f, -170f, 170f, 10f)
            canvas.drawOval(rect, fill)
        }

        if (s.look == WizardLook.RED) {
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
        val (c1, c2) = when (s.look) {
            WizardLook.RAINBOW -> 0xFFFF8FD0.toInt() to 0xFFFFFFFF.toInt()
            WizardLook.RED -> s.ink to s.lining
            WizardLook.BLUE -> 0xFFE4EEFF.toInt() to 0xFFE4EEFF.toInt()
            WizardLook.PURPLE -> s.ink to s.lining
            WizardLook.AQUA -> s.trim to s.lining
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
        val shoe = when (s.look) {
            WizardLook.RAINBOW -> 0xFF5B3FC4.toInt()
            WizardLook.RED -> 0xFF5A2A1E.toInt()
            WizardLook.BLUE -> 0xFF1F2F70.toInt()
            WizardLook.PURPLE -> 0xFF3B1866.toInt()
            WizardLook.AQUA -> 0xFF0D4F7E.toInt()
        }
        path.reset()
        when (s.look) {
            WizardLook.BLUE -> {
                // botinha arredondada
                rect.set(cx - 22f + side * 4f, cy - 14f, cx + 22f + side * 4f, cy + 10f)
                path.addRoundRect(rect, 12f, 12f, Path.Direction.CW)
            }
            WizardLook.AQUA -> {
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
                val reach = if (s.look == WizardLook.PURPLE) 40f else 30f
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
        if (s.look == WizardLook.PURPLE) {
            fill.color = colorA(s.trim, al)
            canvas.drawCircle(cx + side * 40f, cy - 24f, 5f, fill)
            canvas.drawCircle(cx + side * 40f, cy - 24f, 5f, stroke.apply { strokeWidth = 3f })
        } else if (s.look == WizardLook.RED) {
            fill.color = colorA(s.trim, al)
            rect.set(cx - 6f, cy - 9f, cx + 6f, cy + 1f)
            canvas.drawRoundRect(rect, 2f, 2f, fill)
        }
    }

    private fun drawDanglingFeet(canvas: Canvas, a: Float) {
        if (WizardSprites.spec(skin.id) != null) return
        hero.drawDanglingFeet(canvas, a); return
        if (newArt) { art.drawDanglingFeet(canvas, a); return }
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
        when (s.look) {
            WizardLook.RAINBOW -> {
                // barra em nuvem: gomos redondos
                val xs = floatArrayOf(104f, 70f, 35f, 0f, -35f, -70f, -104f)
                for (i in 1 until xs.size) {
                    val mx = (xs[i - 1] + xs[i]) / 2f
                    path.quadTo(mx, 2f, xs[i], -30f)
                }
            }
            WizardLook.RED -> {
                // barra em chamas (zigue-zague arredondado)
                val xs = floatArrayOf(104f, 70f, 36f, 0f, -36f, -70f, -104f)
                for (i in 1 until xs.size) {
                    val mx = (xs[i - 1] + xs[i]) / 2f
                    path.quadTo(mx + 6f, -12f, xs[i], -32f + (if (i % 2 == 0) 0f else 4f))
                }
            }
            WizardLook.BLUE -> path.quadTo(0f, -12f, -104f, -36f)
            WizardLook.PURPLE -> {
                val xs = floatArrayOf(104f, 62f, 21f, -21f, -62f, -104f)
                for (i in 1 until xs.size) {
                    val mx = (xs[i - 1] + xs[i]) / 2f
                    path.quadTo(mx, -6f, xs[i], -30f)
                }
            }
            WizardLook.AQUA -> {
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
            if (s.look == WizardLook.RAINBOW) rainbowFabric(canvas, -130f, -170f, 130f, 0f, 255)
            // sombra do lado direito + luz na borda esquerda
            fill.color = if (s.look == WizardLook.RAINBOW) withAlpha(s.dark, 90) else s.dark
            path2.reset()
            path2.moveTo(30f, -160f)
            path2.quadTo(54f, -90f, 46f, -10f)
            path2.lineTo(130f, -10f)
            path2.lineTo(130f, -160f)
            path2.close()
            canvas.drawPath(path2, fill)
            fill.color = if (s.look == WizardLook.RAINBOW) withAlpha(Color.WHITE, 90) else s.light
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
        when (s.look) {
            WizardLook.RAINBOW -> {
                // faixa de nuvem na cintura + arco-íris bordado + estrelinhas
                val cols = s.sparks
                stroke.strokeWidth = 5f
                for (i in cols.indices) {
                    stroke.color = cols[i]
                    val r = 34f - i * 5f
                    rect.set(-58f - r, -58f - r, -58f + r, -58f + r)
                    canvas.drawArc(rect, 200f, 140f, false, stroke)
                }
                fill.color = s.lining
                drawStar(canvas, 56f, -74f, 11f, 0.2f)
                drawStar(canvas, 30f, -48f, 7f, -0.3f)
                for (i in 0 until 6) {
                    val cx = -50f + i * 20f
                    inkCircle(canvas, cx, -99f + (i % 2) * 2f, 11f, if (i % 2 == 0) Color.WHITE else 0xFFFFE1F6.toInt(), 3f)
                }
            }
            WizardLook.RED -> {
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
            WizardLook.BLUE -> {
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
            WizardLook.PURPLE -> {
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
            WizardLook.AQUA -> {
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
        when (s.look) {
            WizardLook.RAINBOW -> {
                // gola de nuvem fofa, cada gomo com um toque de cor
                for (i in 0 until 6) {
                    val cx = -50f + i * 20f
                    val cy = -150f + abs(i - 2.5f) * 2.4f
                    path.reset()
                    path.addCircle(cx, cy, 14f, Path.Direction.CW)
                    inked(canvas, path, Color.WHITE, 4f) {
                        fill.color = withAlpha(s.sparks[i], 90)
                        canvas.drawCircle(cx + 3f, cy + 5f, 11f, fill)
                    }
                }
            }
            WizardLook.RED -> {
                for (side in intArrayOf(-1, 1)) {
                    path.reset()
                    path.moveTo(side * 8f, -150f)
                    path.lineTo(side * 84f, -178f)
                    path.quadTo(side * 66f, -156f, side * 48f, -146f)
                    path.close()
                    inked(canvas, path, s.lining, 5f)
                }
            }
            WizardLook.BLUE -> {
                path.reset()
                rect.set(-62f, -172f, 62f, -138f)
                path.addOval(rect, Path.Direction.CW)
                inked(canvas, path, s.trim, 5f) {
                    fill.color = s.lining
                    rect.set(-62f, -156f, 62f, -130f)
                    canvas.drawOval(rect, fill)
                }
            }
            WizardLook.PURPLE -> {
                for (i in 0 until 7) {
                    val cx = -54f + i * 18f
                    val cy = -152f + abs(i - 3) * 2f
                    path.reset()
                    path.addCircle(cx, cy, 13f, Path.Direction.CW)
                    inked(canvas, path, if (i % 2 == 0) s.lining else s.trim, 4f)
                }
            }
            WizardLook.AQUA -> {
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
        stroke.color = if (s.look == WizardLook.PURPLE) s.lining else s.trim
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
        when (s.look) {
            WizardLook.PURPLE -> {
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
                val w = if (s.look == WizardLook.RED) 6.5f else 5.5f
                rect.set(-w, -len, w, 0f)
                path.addRoundRect(rect, w, w, Path.Direction.CW)
            }
        }
        val wood = when (s.look) {
            WizardLook.RED -> 0xFF3A1F1A.toInt()
            WizardLook.BLUE -> 0xFFE4EEFF.toInt()
            WizardLook.AQUA -> 0xFFF6E7C8.toInt()   // madeira clara de praia
            WizardLook.RAINBOW -> Color.WHITE        // cabo de cristal branco com fitas coloridas
            else -> 0xFF6E4630.toInt()
        }
        inked(canvas, path, wood, 4.5f) {
            fill.color = withAlpha(Color.BLACK, 50)
            canvas.drawRect(1f, -len, 14f, 0f, fill)
            if (s.look == WizardLook.RAINBOW) {
                stroke.strokeWidth = 6f
                for (i in 0 until 9) {
                    stroke.color = s.sparks[i % s.sparks.size]
                    val yy = -len * (0.12f + i * 0.09f)
                    canvas.drawLine(-8f, yy + 7f, 8f, yy - 7f, stroke)
                }
            }
            if (s.look == WizardLook.AQUA) {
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
        inkRoundRect(canvas, -9f, -staffBack() - 10f, 9f, -staffBack() + 10f, 4f, if (s.look == WizardLook.PURPLE) s.lining else s.trim)
        canvas.restore()

        val pulse = 0.75f + 0.25f * sin(clock * 4.2f)
        val g = ps.glow.coerceAtLeast(0f)
        softGlow(canvas, tipX, tipY, 46f + 24f * g, s.glow, (150f * g * pulse).toInt())

        canvas.save()
        canvas.translate(tipX, tipY)
        canvas.rotate(deg)
        when (s.look) {
            WizardLook.RAINBOW -> {
                // prisma-estrela com anel arco-íris girando em volta
                val oy = -30f + sin(clock * 2.8f) * 4f
                canvas.save()
                canvas.rotate(clock * 120f, 0f, oy)
                stroke.strokeWidth = 5f
                val cols = s.sparks
                for (i in cols.indices) {
                    stroke.color = cols[i]
                    rect.set(-28f, oy - 28f, 28f, oy + 28f)
                    canvas.drawArc(rect, i * 60f, 50f, false, stroke)
                }
                canvas.restore()
                path.reset()
                for (i in 0 until 10) {
                    val r = if (i % 2 == 0) 20f else 9f
                    val ang = -PI.toFloat() / 2f + i * PI.toFloat() / 5f + sin(clock * 1.5f) * 0.2f
                    val px2 = cos(ang) * r
                    val py2 = oy + sin(ang) * r
                    if (i == 0) path.moveTo(px2, py2) else path.lineTo(px2, py2)
                }
                path.close()
                inked(canvas, path, s.lining, 4f) {
                    fill.color = Color.WHITE
                    canvas.drawCircle(-4f, oy - 5f, 5f, fill)
                }
            }
            WizardLook.RED -> {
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
            WizardLook.BLUE -> {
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
            WizardLook.AQUA -> drawWaterOrb(canvas, s)
            WizardLook.PURPLE -> {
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

    internal fun drawPalmMagic(canvas: Canvas, a: Float) {
        val s = skin
        val cx = lHandX
        val cy = lHandY - 34f + sin(clock * 3f) * 5f
        softGlow(canvas, cx, cy, 44f * a, s.glow, (190 * a).toInt())
        when (s.look) {
            WizardLook.RAINBOW -> {
                // mini arco-íris pulsando na palma
                val k = (0.85f + 0.15f * sin(clock * 5f)) * a
                stroke.strokeWidth = 4.5f
                val cols = s.sparks
                for (i in cols.indices) {
                    stroke.color = withAlpha(cols[i], (240 * a).toInt())
                    val r = (30f - i * 4.5f) * k
                    rect.set(cx - r, cy + 6f - r, cx + r, cy + 6f + r)
                    canvas.drawArc(rect, 180f, 180f, false, stroke)
                }
                fill.color = withAlpha(Color.WHITE, (240 * a).toInt())
                drawSparkle(canvas, cx + 22f * k, cy - 16f * k, 8f * a)
            }
            WizardLook.RED -> {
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
            WizardLook.BLUE -> {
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
            WizardLook.AQUA -> {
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
            WizardLook.PURPLE -> {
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
        if (s.look == WizardLook.RED) {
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
        if (s.look == WizardLook.BLUE) drawBeard(canvas)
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
            if (s.look == WizardLook.PURPLE) {
                // orelhas pontudas
                path.moveTo(side * 70f, -222f)
                path.quadTo(side * 104f, -226f, side * 120f, -234f)
                path.quadTo(side * 100f, -196f, side * 70f, -188f)
                path.close()
            } else if (s.look == WizardLook.AQUA) {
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
            inked(canvas, path, if (s.look == WizardLook.AQUA) s.lining else s.skinTone, 5f) {
                fill.color = if (s.look == WizardLook.AQUA) withAlpha(s.hairShade, 150) else s.skinShade
                canvas.drawCircle(side * 82f, -206f, 7f, fill)
            }
        }
    }

    private fun drawBackHair(canvas: Canvas) {
        val s = skin
        when (s.look) {
            WizardLook.RAINBOW -> {
                // cabelo de algodão-doce: cachos redondos pelos lados
                for (side in intArrayOf(-1, 1)) {
                    for (j in 0 until 3) {
                        val cx = side * (76f + j * 8f)
                        val cy = -262f + j * 28f
                        path.reset()
                        path.addCircle(cx, cy, 24f - j * 2f, Path.Direction.CW)
                        inked(canvas, path, s.hair, 5f) {
                            fill.color = s.hairShade
                            canvas.drawCircle(cx + side * 6f, cy + 10f, 16f, fill)
                        }
                    }
                }
            }
            WizardLook.RED -> {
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
            WizardLook.BLUE -> {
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
            WizardLook.PURPLE -> {
                path.reset()
                rect.set(-96f, -284f, 96f, -176f)
                path.addRoundRect(rect, 60f, 60f, Path.Direction.CW)
                inked(canvas, path, s.hair, 5f)
            }
            WizardLook.AQUA -> {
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
        when (s.look) {
            WizardLook.RAINBOW -> {
                // franja de cachinhos com mecha colorida
                for (i in 0 until 5) {
                    val cx = -52f + i * 26f
                    val cy = -258f + (i % 2) * 6f
                    path.reset()
                    path.addCircle(cx, cy, 17f, Path.Direction.CW)
                    inked(canvas, path, if (i == 3) 0xFFB8E4FF.toInt() else s.hair, 4.5f) {
                        fill.color = withAlpha(Color.WHITE, 110)
                        canvas.drawCircle(cx - 5f, cy - 6f, 6f, fill)
                    }
                }
            }
            WizardLook.RED -> {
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
            WizardLook.PURPLE -> {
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
            WizardLook.AQUA -> {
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

    internal fun drawSweat(canvas: Canvas, a: Float) {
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
            stroke.strokeWidth = if (s.look == WizardLook.RED) 10f else 8f
            val innerX = ex - side * 12f
            val outerX = ex + side * 14f
            path.reset()
            path.moveTo(innerX, by - innerUp + 2f)
            path.quadTo(ex, by - 6f - b.coerceAtLeast(0f) * 3f, outerX, by + 3f + innerUp * 0.4f)
            canvas.drawPath(path, stroke)
        }

        if (s.look == WizardLook.BLUE) {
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

    private fun browColor(): Int = when (skin.look) {
        WizardLook.RAINBOW -> 0xFFC77DDB.toInt()
        WizardLook.RED -> 0xFF8A2A14.toInt()
        WizardLook.BLUE -> 0xFF7F8CB0.toInt()
        WizardLook.PURPLE -> 0xFF29133F.toInt()
        WizardLook.AQUA -> 0xFF15707A.toInt()
    }

    private fun drawNose(canvas: Canvas) {
        val s = skin
        path.reset()
        when (s.look) {
            WizardLook.RAINBOW -> {
                rect.set(-8f, -190f, 8f, -178f)
                path.addOval(rect, Path.Direction.CW)
            }
            WizardLook.RED -> path.addCircle(0f, -184f, 10f, Path.Direction.CW)
            WizardLook.BLUE -> {
                path.moveTo(-4f, -200f)
                path.quadTo(16f, -184f, 10f, -176f)
                path.quadTo(0f, -172f, -8f, -178f)
                path.close()
            }
            WizardLook.PURPLE -> {
                rect.set(-8f, -190f, 8f, -178f)
                path.addOval(rect, Path.Direction.CW)
            }
            WizardLook.AQUA -> {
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
        if (s.look == WizardLook.RED && ps.smile > 0.7f && open < 0.22f) open = 0.22f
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
                if (s.look == WizardLook.PURPLE) {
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
        when (skin.look) {
            WizardLook.RAINBOW -> drawHatRainbow(canvas)
            WizardLook.RED -> drawHatRed(canvas)
            WizardLook.BLUE -> drawHatBlue(canvas)
            WizardLook.PURPLE -> drawHatPurple(canvas)
            WizardLook.AQUA -> drawHatAqua(canvas)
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
    // ---------------------------------------------------------------- Arco-íris

    /** Tecido arco-íris (diagonal, cores suavizadas), desenhado dentro de um recorte. */
    private fun rainbowFabric(canvas: Canvas, l: Float, t: Float, r: Float, b: Float, alpha: Int) {
        val c = skin.sparks
        val cols = IntArray(c.size) { withAlpha(mixColor(c[it], Color.WHITE, 0.22f), alpha) }
        fill.color = Color.BLACK
        fill.shader = LinearGradient(l, t, r * 0.4f, b, cols, null, Shader.TileMode.CLAMP)
        canvas.drawRect(l, t, r, b, fill)
        fill.shader = null
    }

    private fun mixColor(a: Int, b: Int, k: Float): Int = Color.argb(
        255,
        (Color.red(a) + (Color.red(b) - Color.red(a)) * k).toInt(),
        (Color.green(a) + (Color.green(b) - Color.green(a)) * k).toInt(),
        (Color.blue(a) + (Color.blue(b) - Color.blue(a)) * k).toInt()
    )

    /** Chapéu do Arco-íris: cone com faixas coloridas, nuvenzinha e estrela na ponta. */
    private fun drawHatRainbow(canvas: Canvas) {
        val s = skin
        val ps = pose
        val swing = sin(clock * 2.0f) * 8f + hatSway * 1.4f
        val droop = ps.hatDroop * 26f
        // aba de trás
        path.reset()
        rect.set(-124f, -288f, 124f, -242f)
        path.addOval(rect, Path.Direction.CW)
        inked(canvas, path, s.dark)

        val tipX = 22f + swing
        val tipY = -430f + droop
        path.reset()
        path.moveTo(-74f, -262f)
        path.cubicTo(-66f, -330f, -20f, -390f, tipX, tipY)
        path.cubicTo(30f + swing * 0.5f, -380f, 70f, -320f, 76f, -262f)
        path.quadTo(0f, -250f, -74f, -262f)
        path.close()
        inked(canvas, path, Color.WHITE) {
            // faixas do arco-íris, levemente inclinadas
            val cols = s.sparks
            val top = tipY - 10f
            val bot = -250f
            val step = (bot - top) / cols.size
            for (i in cols.indices) {
                fill.color = mixColor(cols[i], Color.WHITE, 0.12f)
                path2.reset()
                val y0 = top + i * step
                path2.moveTo(-140f, y0 + 10f)
                path2.lineTo(140f, y0 - 10f)
                path2.lineTo(140f, y0 + step - 10f)
                path2.lineTo(-140f, y0 + step + 10f)
                path2.close()
                canvas.drawPath(path2, fill)
            }
            // brilho na lateral
            fill.color = withAlpha(Color.WHITE, 90)
            rect.set(-60f, -380f, -24f, -270f)
            canvas.drawOval(rect, fill)
        }
        // faixa dourada com estrelas
        path.reset()
        path.moveTo(-90f, -292f); path.quadTo(0f, -280f, 90f, -292f)
        path.lineTo(90f, -272f); path.quadTo(0f, -258f, -90f, -272f); path.close()
        inked(canvas, path, s.lining, 4f)
        fill.color = Color.WHITE
        drawStar(canvas, -40f, -279f, 7f, 0.2f)
        drawStar(canvas, 40f, -279f, 7f, -0.2f)
        drawStar(canvas, 0f, -276f, 9f, 0f)

        // aba da frente
        path.reset()
        path.moveTo(-126f, -264f)
        path.quadTo(-60f, -240f, 0f, -246f)
        path.quadTo(60f, -240f, 126f, -264f)
        path.quadTo(0f, -252f, -126f, -264f)
        path.close()
        inked(canvas, path, s.dark, 5f)

        // nuvenzinha na ponta com estrela pulando
        for (i in 0 until 3) {
            val cx = tipX - 16f + i * 16f
            val cy = tipY + 4f - (if (i == 1) 8f else 0f)
            path.reset()
            path.addCircle(cx, cy, if (i == 1) 15f else 11f, Path.Direction.CW)
            inked(canvas, path, Color.WHITE, 4f)
        }
        val hop = abs(sin(clock * 3.2f)) * 12f
        path.reset()
        for (i in 0 until 10) {
            val r = if (i % 2 == 0) 15f else 6.5f
            val ang = -PI.toFloat() / 2f + i * PI.toFloat() / 5f
            val px2 = tipX + cos(ang) * r
            val py2 = tipY - 26f - hop + sin(ang) * r
            if (i == 0) path.moveTo(px2, py2) else path.lineTo(px2, py2)
        }
        path.close()
        inked(canvas, path, s.lining, 4f)
        fill.color = withAlpha(Color.WHITE, (160 + 90 * sin(clock * 5f)).toInt().coerceIn(0, 255))
        drawSparkle(canvas, tipX + 22f, tipY - 40f - hop, 6f)
    }

    /** Vitória do Arco-íris: um arco-íris se abre atrás do mago e some devagar. */
    private fun drawRainbowArc(canvas: Canvas) {
        if (rainbowArcT < 0f) return
        val p = rainbowArcT / RAINBOW_ARC_TIME
        val grow = smoothstep(0f, 0.3f, p)
        val a = (1f - smoothstep(0.6f, 1f, p)) * 0.9f
        val cols = skin.sparks
        stroke.shader = null
        stroke.strokeWidth = 16f
        for (i in cols.indices) {
            stroke.color = withAlpha(cols[i], (230 * a).toInt())
            val r = (250f - i * 16f) * (0.4f + 0.6f * grow)
            rect.set(-r, -170f - r, r, -170f + r)
            canvas.drawArc(rect, 180f, 180f * grow, false, stroke)
        }
        // nuvenzinhas nas pontas
        for (side in intArrayOf(-1, 1)) {
            val cx = side * 205f * (0.4f + 0.6f * grow)
            for (j in 0 until 3) {
                fill.color = withAlpha(Color.WHITE, (240 * a).toInt())
                canvas.drawCircle(cx + (j - 1) * 22f, -170f - (if (j == 1) 12f else 0f), if (j == 1) 22f else 17f, fill)
            }
        }
    }

    // ---------------------------------------------------------------- Nuvem Rosa e Roxa

    private fun drawAuroraBack(canvas: Canvas) {
        // halo pulsante (suave) sob a nuvem
        val pulse = 0.7f + 0.3f * sin(clock * 2.2f)
        canvas.save()
        canvas.scale(1f, 0.42f)
        softGlow(canvas, 0f, 110f, 210f, 0xFFFF8FD0.toInt(), (120 * pulse).toInt())
        softGlow(canvas, 0f, 120f, 150f, 0xFFB98CFF.toInt(), (110 * pulse).toInt())
        canvas.restore()

        // rastros luminosos que escorrem para trás
        stroke.shader = null
        for (i in 0 until 4) {
            val ph = (clock * 0.45f + i * 0.25f) % 1f
            val side = if (i % 2 == 0) -1f else 1f
            val sx = side * (110f + ph * 70f)
            val sy = 50f + i * 8f + ph * 30f
            stroke.color = withAlpha(if (i % 2 == 0) 0xFFFFC2EC.toInt() else 0xFFD9B8FF.toInt(), (170 * (1f - ph)).toInt())
            stroke.strokeWidth = 5f * (1f - ph * 0.6f)
            canvas.drawLine(sx, sy, sx + side * 46f * (1f - ph), sy + 4f, stroke)
        }

        val back = cloudBackPath()
        fill.color = Color.BLACK
        fill.shader = LinearGradient(-150f, 0f, 150f, 0f, 0xFFD98CF0.toInt(), 0xFF9B6CEB.toInt(), Shader.TileMode.CLAMP)
        canvas.drawPath(back, fill)
        fill.shader = null
        stroke.color = AURORA_INK
        stroke.strokeWidth = 5f
        canvas.drawPath(back, stroke)
        for (i in 0 until 2) {
            val side = if (i == 0) -1f else 1f
            val wob = sin(clock * 1.8f + i * 2f) * 5f
            rect.set(side * 128f - 20f + wob, 30f + wob * 0.4f, side * 128f + 20f + wob, 44f + wob * 0.4f)
            fill.color = if (i == 0) 0xFFF3A6E4.toInt() else 0xFFC7A2FF.toInt()
            canvas.drawOval(rect, fill)
            stroke.strokeWidth = 3.5f
            canvas.drawOval(rect, stroke)
        }
    }

    private fun drawAuroraFront(canvas: Canvas) {
        val front = cloudFrontPath()
        val pulse = 0.5f + 0.5f * sin(clock * 2.2f)
        fill.color = Color.BLACK
        fill.shader = LinearGradient(-160f, -10f, 160f, 90f,
            intArrayOf(0xFFFFC9EC.toInt(), 0xFFF3A6E4.toInt(), 0xFFC7A2FF.toInt(), 0xFFA98BFF.toInt()), null, Shader.TileMode.CLAMP)
        canvas.drawPath(front, fill)
        fill.shader = null
        canvas.save()
        canvas.clipPath(front)
        // sombra lilás embaixo + luz que pulsa por dentro
        fill.color = withAlpha(0xFF8A5BD6.toInt(), 110)
        rect.set(-150f, 36f, 150f, 104f)
        canvas.drawOval(rect, fill)
        fill.color = Color.BLACK
        fill.shader = RadialGradient(-30f + sin(clock * 0.8f) * 40f, 20f, 120f,
            withAlpha(Color.WHITE, (70 + 60 * pulse).toInt()), 0x00FFFFFF, Shader.TileMode.CLAMP)
        rect.set(-170f, -60f, 170f, 120f)
        canvas.drawRect(rect, fill)
        fill.shader = null
        canvas.restore()
        // borda mágica: contorno + fio de luz branca
        stroke.color = AURORA_INK
        stroke.strokeWidth = 5f
        canvas.drawPath(front, stroke)
        stroke.color = withAlpha(Color.WHITE, (120 + 80 * pulse).toInt())
        stroke.strokeWidth = 2.5f
        canvas.drawPath(front, stroke)

        // brilhos nos gomos
        stroke.color = Color.WHITE
        stroke.strokeWidth = 5f
        rect.set(-96f, -12f, -44f, 40f); canvas.drawArc(rect, 200f, 70f, false, stroke)
        rect.set(-56f, -30f, 8f, 34f); canvas.drawArc(rect, 205f, 70f, false, stroke)
        rect.set(-2f, -26f, 58f, 34f); canvas.drawArc(rect, 215f, 55f, false, stroke)

        // partículas brilhantes ao redor (procedurais: não gastam o pool)
        for (i in 0 until 7) {
            val ang = clock * (0.6f + (i % 3) * 0.15f) + i * 0.897f
            val px2 = cos(ang) * (150f + (i % 2) * 22f)
            val py2 = 40f + sin(ang) * 46f
            val tw = 0.5f + 0.5f * sin(clock * 3.6f + i * 1.7f)
            fill.color = withAlpha(AURORA_SPARKS[i % AURORA_SPARKS.size], (90 + 150 * tw).toInt())
            drawSparkle(canvas, px2, py2, 4f + 5f * tw)
        }
    }

    // ---------------------------------------------------------------- Nuvem Azul e Roxa (pacote do Maré)

    private val waveFill = FloatArray((WAVE_COLS + 1) * 2 * 3)
    private val waveCrest = FloatArray((WAVE_COLS + 1) * 2 * 4)

    /** Onda (volume e crista de 3 px) em malha, para a água em camadas dentro da nuvem. */
    private fun waveMesh(base: Float, amp: Float, speed: Float, phase: Float) {
        val row = (WAVE_COLS + 1) * 2
        for (i in 0..WAVE_COLS) {
            val wx = -180f + i * 12f
            val y = base + sin(phase + wx * 0.045f + clock * speed) * amp
            val k = i * 2
            for (j in 0..2) waveFill[row * j + k] = wx
            for (j in 0..3) waveCrest[row * j + k] = wx
            waveFill[k + 1] = y - 0.6f; waveFill[row + k + 1] = y + 0.6f; waveFill[row * 2 + k + 1] = 160f
            waveCrest[k + 1] = y - 2.1f; waveCrest[row + k + 1] = y - 0.9f
            waveCrest[row * 2 + k + 1] = y + 0.9f; waveCrest[row * 3 + k + 1] = y + 2.1f
        }
    }

    private fun drawTidalBack(canvas: Canvas) {
        val pulse = 0.7f + 0.3f * sin(clock * 2f)
        canvas.save()
        canvas.scale(1f, 0.42f)
        softGlow(canvas, -40f, 115f, 200f, 0xFF3FC7F0.toInt(), (125 * pulse).toInt())
        softGlow(canvas, 50f, 120f, 190f, 0xFF8A5CFF.toInt(), (125 * pulse).toInt())
        canvas.restore()

        // fios de água que escorrem para os lados
        stroke.shader = null
        for (i in 0 until 4) {
            val ph = (clock * 0.4f + i * 0.25f) % 1f
            val side = if (i % 2 == 0) -1f else 1f
            val sx = side * (108f + ph * 74f)
            val sy = 48f + i * 8f + sin(ph * 6.28f) * 9f
            stroke.color = withAlpha(if (i % 2 == 0) 0xFF7DF2FF.toInt() else 0xFFB79CFF.toInt(), (190 * (1f - ph)).toInt())
            stroke.strokeWidth = 6f * (1f - ph * 0.6f)
            path2.reset()
            path2.moveTo(sx, sy)
            path2.quadTo(sx + side * 24f, sy - 12f * (1f - ph), sx + side * 50f * (1f - ph), sy + 5f)
            canvas.drawPath(path2, stroke)
        }

        val back = cloudBackPath()
        fill.color = Color.BLACK
        fill.shader = TIDAL_BACK
        canvas.drawPath(back, fill)
        fill.shader = null
        stroke.color = TIDAL_INK
        stroke.strokeWidth = 5f
        canvas.drawPath(back, stroke)
        for (i in 0 until 2) {
            val side = if (i == 0) -1f else 1f
            val wob = sin(clock * 1.8f + i * 2f) * 5f
            rect.set(side * 128f - 20f + wob, 30f + wob * 0.4f, side * 128f + 20f + wob, 44f + wob * 0.4f)
            fill.color = if (i == 0) 0xFF6FDCFF.toInt() else 0xFFA58BFF.toInt()
            canvas.drawOval(rect, fill)
            stroke.strokeWidth = 3.5f
            canvas.drawOval(rect, stroke)
        }
    }

    private fun drawTidalFront(canvas: Canvas) {
        val front = cloudFrontPath()
        val pulse = 0.5f + 0.5f * sin(clock * 2f)
        fill.color = Color.BLACK
        fill.shader = TIDAL_FRONT
        canvas.drawPath(front, fill)
        fill.shader = null
        canvas.save()
        canvas.clipPath(front)
        // três camadas de ondas em velocidades diferentes, com crista clara
        for (i in 0 until 3) {
            waveMesh(26f + i * 19f, 6f - i, if (i % 2 == 0) 2.2f + i * 0.4f else -2.6f, i * 2.1f)
            spritePaint.color = Color.WHITE
            canvas.drawBitmapMesh(TIDAL_WAVES[i], WAVE_COLS, 2, waveFill, 0, null, 0, spritePaint)
            spritePaint.alpha = 170 - i * 40
            canvas.drawBitmapMesh(TIDAL_CREST, WAVE_COLS, 3, waveCrest, 0, null, 0, spritePaint)
        }
        // bolhas subindo por dentro
        for (i in 0 until 5) {
            val ph = (clock * 0.35f + i * 0.21f) % 1f
            stroke.color = withAlpha(Color.WHITE, (200 * sin(ph * PI.toFloat())).toInt())
            stroke.strokeWidth = 2.5f
            canvas.drawCircle(-88f + i * 44f + sin(clock * 2f + i) * 5f, 78f - ph * 74f, 3.5f + i % 3 * 2f, stroke)
        }
        canvas.restore()
        stroke.color = TIDAL_INK
        stroke.strokeWidth = 5f
        canvas.drawPath(front, stroke)
        stroke.color = withAlpha(0xFF9FF4FF.toInt(), (130 + 90 * pulse).toInt())
        stroke.strokeWidth = 2.5f
        canvas.drawPath(front, stroke)

        stroke.color = Color.WHITE
        stroke.strokeWidth = 5f
        rect.set(-96f, -12f, -44f, 40f); canvas.drawArc(rect, 200f, 70f, false, stroke)
        rect.set(-56f, -30f, 8f, 34f); canvas.drawArc(rect, 205f, 70f, false, stroke)
        rect.set(-2f, -26f, 58f, 34f); canvas.drawArc(rect, 215f, 55f, false, stroke)

        // gotas que saltam e partículas brilhantes ao redor
        for (i in 0 until 4) {
            val ph = (clock * 0.5f + i * 0.27f) % 1f
            val side = if (i % 2 == 0) -1f else 1f
            val gx = side * (70f + i * 12f + ph * 46f)
            val gy = 22f - sin(ph * PI.toFloat()) * 44f + ph * 30f
            fill.color = withAlpha(if (i % 2 == 0) 0xFF8DF0FF.toInt() else 0xFFB79CFF.toInt(), (255 * sin(ph * PI.toFloat())).toInt())
            drawDrop(canvas, gx, gy, 5f + i % 2 * 2f)
        }
        for (i in 0 until 8) {
            val ang = clock * (0.6f + (i % 3) * 0.15f) + i * 0.785f
            val tw = 0.5f + 0.5f * sin(clock * 3.6f + i * 1.7f)
            fill.color = withAlpha(TIDAL_SPARKS[i % TIDAL_SPARKS.size], (90 + 150 * tw).toInt())
            drawSparkle(canvas, cos(ang) * (152f + (i % 2) * 22f), 40f + sin(ang) * 46f, 4f + 5f * tw)
        }
    }

    /** Anel de luz ao "subir" numa nuvem especial. */
    private fun drawMountRing(canvas: Canvas) {
        if (mountT < 0f || !cloudStyle.special) return
        val tidal = cloudStyle == CloudStyle.TIDAL
        val p = mountT / MOUNT_TIME
        val a = ((1f - p) * 230).toInt()
        canvas.save()
        canvas.scale(1f, 0.36f)
        stroke.shader = null
        stroke.color = withAlpha(if (tidal) 0xFF5FE6FF.toInt() else 0xFFFF8FD0.toInt(), a)
        stroke.strokeWidth = 14f * (1f - p) + 2f
        canvas.drawCircle(0f, 120f, 90f + 220f * p, stroke)
        stroke.color = withAlpha(if (tidal) 0xFF9B7BFF.toInt() else 0xFFC7A2FF.toInt(), a)
        stroke.strokeWidth = 8f * (1f - p) + 1f
        canvas.drawCircle(0f, 120f, 60f + 160f * p, stroke)
        canvas.restore()
        softGlow(canvas, 0f, 40f, 180f, if (tidal) 0xFF9FE8FF.toInt() else 0xFFFFC2EC.toInt(), (160 * (1f - p)).toInt())
    }

    // ---------------------------------------------------------------- auras (cosmético)

    /** [size] amplia só as partículas (nos cards elas precisam ser maiores para aparecer). */
    /** Aura do cometa em volta do mago; com a ilustração a órbita abre para não sumir atrás dela. */
    private fun drawAuraFit(canvas: Canvas, behind: Boolean) {
        if (WizardSprites.spec(skin.id) == null) { drawAura(canvas, behind); return }
        canvas.save()
        canvas.scale(1.4f, 1.25f, 0f, -190f)
        drawAura(canvas, behind, 1.6f)
        canvas.restore()
    }

    private fun drawAura(canvas: Canvas, behind: Boolean, size: Float = 1f) {
        when (auraStyle) {
            AuraStyle.NONE -> {}
            AuraStyle.STARS -> for (i in 0 until 5) {
                // estrelas douradas girando em volta (as de trás passam atrás do mago)
                val ang = clock * 0.9f + i * 1.2566f
                val back = sin(ang) < 0f
                if (back != behind) continue
                val sx = cos(ang) * 175f
                val sy = -170f + sin(ang) * 70f
                val tw = 0.6f + 0.4f * sin(clock * 5f + i)
                val a = ((if (back) 150 else 255) * (0.5f + 0.5f * tw)).toInt()
                val r = (if (back) 9f else 14f) * tw * size
                path2.reset()
                starPath(path2, sx, sy, r, clock * 2f + i)
                fill.color = withAlpha(0xFFFFE27A.toInt(), a)
                canvas.drawPath(path2, fill)
                // contorno fino e proporcional: um grosso esconderia o dourado
                stroke.shader = null
                stroke.color = withAlpha(0xFFB8701A.toInt(), a)
                stroke.strokeWidth = r * 0.13f
                canvas.drawPath(path2, stroke)
            }
            AuraStyle.PETALS -> if (!behind) for (i in 0 until 6) {
                // pétalas caindo devagar, balançando
                val ph = (clock * 0.22f + i / 6f) % 1f
                val px2 = -150f + i * 60f + sin(clock * 1.8f + i * 1.3f) * 26f
                val py2 = -420f + ph * 470f
                val a = sin(ph * PI.toFloat())
                canvas.save()
                canvas.rotate(sin(clock * 2f + i) * 40f + i * 30f, px2, py2)
                fill.color = withAlpha(PETAL_COLORS[i % PETAL_COLORS.size], (220 * a).toInt())
                rect.set(px2 - 7f * size, py2 - 11f * size, px2 + 7f * size, py2 + 11f * size)
                canvas.drawOval(rect, fill)
                stroke.shader = null
                stroke.color = withAlpha(0xFF9C3D7A.toInt(), (200 * a).toInt())
                stroke.strokeWidth = 2.2f * size
                canvas.drawOval(rect, stroke)
                canvas.restore()
            }
            AuraStyle.TIDAL -> for (i in 0 until 2) {
                // dois cometas de água em órbita: cauda longa do ciano ao roxo, soltando gotas
                val ang = clock * 1.25f + i * PI.toFloat()
                for (k in TIDAL_TAIL - 1 downTo 0) {
                    val a2 = ang - k * 0.075f
                    if ((sin(a2) < 0f) != behind) continue
                    val f = 1f - k / TIDAL_TAIL.toFloat()
                    val sx = cos(a2) * 188f
                    val sy = -180f + sin(a2) * 84f + sin(clock * 5f + k * 0.55f) * 4f * (1f - f)
                    val c = lerpTidal(1f - f)
                    val dim = if (behind) 0.55f else 1f
                    fill.color = withAlpha(c, (70 * f * dim).toInt())
                    canvas.drawCircle(sx, sy, 19f * f * size, fill)
                    fill.color = withAlpha(c, (235 * f * dim).toInt())
                    canvas.drawCircle(sx, sy, 10.5f * f * size, fill)
                    if (k % 5 == 3) {
                        val ph = (clock * 1.1f + k * 0.13f + i * 0.5f) % 1f
                        fill.color = withAlpha(0xFFA6F5FF.toInt(), (210 * (1f - ph) * dim).toInt())
                        drawDrop(canvas, sx, sy + 34f * ph, 4.5f * (1f - ph * 0.5f) * size)
                    }
                }
                if ((sin(ang) < 0f) == behind) {
                    val hx = cos(ang) * 188f
                    val hy = -180f + sin(ang) * 84f
                    softGlow(canvas, hx, hy, 46f * size, 0xFF5FE6FF.toInt(), if (behind) 110 else 200)
                    fill.color = withAlpha(Color.WHITE, if (behind) 170 else 255)
                    canvas.drawCircle(hx, hy, 8f * size, fill)
                    drawSparkle(canvas, hx, hy, (17f + 4f * sin(clock * 7f + i)) * size)
                }
            }
            AuraStyle.COMETS -> for (i in 0 until 3) {
                // cometas em órbita com cauda
                val ang = clock * 1.3f + i * 2.094f
                val back = sin(ang) < 0f
                if (back != behind) continue
                for (k in 0 until 8) {
                    val a2 = ang - k * 0.07f
                    val sx = cos(a2) * 185f
                    val sy = -180f + sin(a2) * 80f
                    fill.color = withAlpha(if (k == 0) Color.WHITE else skin.glow, ((if (back) 120 else 220) * (1f - k / 8f)).toInt())
                    canvas.drawCircle(sx, sy, (if (k == 0) 9f else 7f - k * 0.7f) * (if (back) 0.7f else 1f) * size, fill)
                }
            }
        }
    }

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
        when (s.look) {
            WizardLook.RAINBOW -> for (i in 0 until 6) {
                // estrelinhas de todas as cores em órbita, com rastro
                val ang = clock * 0.8f + i * 1.0472f
                val depth = if (sin(ang) < 0f) 0.5f else 1f
                for (k in 0 until 3) {
                    val a2 = ang - k * 0.12f
                    val sx = cos(a2) * 165f
                    val sy = -185f + sin(a2) * 66f
                    fill.color = withAlpha(s.sparks[i], ((200 - k * 70) * depth * boost).toInt().coerceIn(0, 255))
                    if (k == 0) drawSparkle(canvas, sx, sy, 9f * depth) else canvas.drawCircle(sx, sy, (4f - k) * depth, fill)
                }
            }
            WizardLook.RED -> for (i in 0 until 4) {
                // brasas subindo das bordas da nuvem
                val ph = (clock * 0.5f + i * 0.25f) % 1f
                val ex = (if (i % 2 == 0) -1f else 1f) * (110f - ph * 30f) + sin(clock * 3f + i) * 8f
                val ey = 10f - ph * 220f
                fill.color = withAlpha(s.sparks[i % s.sparks.size], ((1f - ph) * 220f * boost).toInt().coerceIn(0, 255))
                canvas.drawCircle(ex, ey, 5f * (1f - ph * 0.5f), fill)
            }
            WizardLook.BLUE -> for (i in 0 until 4) {
                val ang = clock * 0.6f + i * 1.5708f
                val sx = cos(ang) * 160f
                val sy = -190f + sin(ang) * 70f
                val tw = 0.5f + 0.5f * sin(clock * 4f + i * 2f)
                val depth = if (sin(ang) < 0f) 0.45f else 1f
                fill.color = withAlpha(s.glow, ((90 + 140 * tw) * depth * boost).toInt().coerceIn(0, 255))
                drawSparkle(canvas, sx, sy, (8f + 5f * tw) * depth)
            }
            WizardLook.AQUA -> for (i in 0 until 4) {
                // gotas em órbita lenta, como uma corrente de água em volta do mago
                val ang = clock * 0.9f + i * 1.5708f
                val dx = cos(ang) * 150f
                val dy = -170f + sin(ang) * 60f
                val depth = if (sin(ang) < 0f) 0.5f else 1f
                dropPath(path2, dx, dy, 7f * depth)
                fill.color = withAlpha(s.light, ((150 + 60 * sin(clock * 3f + i)) * depth * boost).toInt().coerceIn(0, 255))
                canvas.drawPath(path2, fill)
            }
            WizardLook.PURPLE -> for (i in 0 until 3) {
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
    /** Ciano → azul → roxo, ao longo da cauda do cometa de água (0..1). */
    private fun lerpTidal(k: Float): Int {
        val a = if (k < 0.5f) 0xFF6FF0FF.toInt() else 0xFF4A8CFF.toInt()
        val b = if (k < 0.5f) 0xFF4A8CFF.toInt() else 0xFFA05CFF.toInt()
        val t = (if (k < 0.5f) k else k - 0.5f) * 2f
        return Color.rgb(
            (Color.red(a) + (Color.red(b) - Color.red(a)) * t).toInt(),
            (Color.green(a) + (Color.green(b) - Color.green(a)) * t).toInt(),
            (Color.blue(a) + (Color.blue(b) - Color.blue(a)) * t).toInt()
        )
    }

    private val spriteDst = RectF()
    private val spritePaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private fun tinted(): Paint = spritePaint.also { it.color = fill.color }

    /** Gotinha pronta, tingida com a cor do pincel (mesma forma de [dropPath]). */
    private fun drawDrop(canvas: Canvas, cx: Float, cy: Float, r: Float) {
        if (r <= 0f) return
        spriteDst.set(cx - r * 1.2f, cy - r * 2.4f, cx + r * 1.2f, cy + r * 1.2f)
        canvas.drawBitmap(DROP, null, spriteDst, tinted())
    }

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
        if (r <= 0f) return
        if (r <= 24f && fill.shader == null) {
            // os brilhos pequenos são uma imagem pronta, tingida com a cor do pincel
            val o = r * SPRITE_PAD
            spriteDst.set(cx - o, cy - o, cx + o, cy + o)
            canvas.drawBitmap(SPARKLE, null, spriteDst, tinted())
            return
        }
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
    private val GLOW_R = 256f

    /** Brilho suave (degradê radial). */
    internal fun softGlow(canvas: Canvas, cx: Float, cy: Float, r: Float, color: Int, alpha: Int) {
        if (r <= 0.5f || alpha <= 0) return
        val rgb = color and 0x00FFFFFF
        val sh = glowShaders.getOrPut(rgb) {
            // raio real (não 1) — degradê de raio unitário ampliado vira anéis na GPU
            RadialGradient(
                0f, 0f, GLOW_R,
                intArrayOf(0xFF000000.toInt() or rgb, 0xAA000000.toInt() or rgb, 0x44000000 or rgb, 0x10000000 or rgb, rgb),
                floatArrayOf(0f, 0.25f, 0.55f, 0.8f, 1f), Shader.TileMode.CLAMP
            )
        }
        canvas.save()
        canvas.translate(cx, cy)
        canvas.scale(r / GLOW_R, r / GLOW_R)
        shaded.shader = sh
        shaded.alpha = alpha.coerceIn(0, 255)
        shaded.isDither = true
        canvas.drawCircle(0f, 0f, GLOW_R, shaded)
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
        const val FLOURISH_TIME = 0.55f
        const val LAUNCH_FX_TIME = 0.9f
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
        /** Finalização (1v1): carga do golpe, voo do projétil e vida do impacto, em segundos. */
        const val FIN_CHARGE_END = 1.35f
        const val FIN_FLIGHT_END = 1.95f
        const val FIN_CELEBRATE_AT = 2.35f
        const val FIN_IMPACT_LIFE = 1.25f
        /** Derrotado: reação ao golpe e tempo máximo até sair de cena. */
        const val KO_HIT_END = 0.3f
        const val KO_MAX = 2.6f
        const val KO_GRAVITY = 2600f
        val STAR_COLORS = intArrayOf(0xFFFFE27A.toInt(), 0xFFFFF4C2.toInt(), 0xFFFFC94D.toInt())

        const val CLOUD_INK = 0xFF7563B3.toInt()
        const val MOUNT_TIME = 0.9f
        const val CLOUD_SWAP_HALF = 0.16f
        const val CARD_AURA_SIZE = 2.6f
        const val RAINBOW_ARC_TIME = 2.2f
        const val AURORA_INK = 0xFF6A3596.toInt()
        val AURORA_SPARKS = intArrayOf(0xFFFFC2EC.toInt(), 0xFFE0B8FF.toInt(), 0xFFFFFFFF.toInt(), 0xFFFF8FD0.toInt(), 0xFFB98CFF.toInt())
        val TIDAL_SPARKS = intArrayOf(0xFF9FF4FF.toInt(), 0xFFC3B0FF.toInt(), 0xFFFFFFFF.toInt(), 0xFF4FD2FF.toInt(), 0xFF9B7BFF.toInt())
        const val WAVE_COLS = 30
        val TIDAL_WAVES = arrayOf(
            WaterBlockSkin.band(0x8840C8FF.toInt(), false), WaterBlockSkin.band(0x884C7CF5.toInt(), false),
            WaterBlockSkin.band(0x997446E0.toInt(), false)
        )
        val TIDAL_CREST = WaterBlockSkin.band(0xFFC9FBFF.toInt(), true)

        const val SPRITE_PAD = 1.1f
        /** Só o contorno (alfa): a cor vem do pincel. */
        val SPARKLE: Bitmap = Bitmap.createBitmap(64, 64, Bitmap.Config.ALPHA_8).also { b ->
            val r = 32f / SPRITE_PAD
            val p = Path()
            for (i in 0 until 8) {
                val d = if (i % 2 == 0) r else r * 0.28f * 1.41421f
                val a = i * PI.toFloat() / 4f
                val x = 32f + sin(a) * d; val y = 32f - cos(a) * d
                if (i == 0) p.moveTo(x, y) else p.lineTo(x, y)
            }
            p.close()
            Canvas(b).drawPath(p, Paint(Paint.ANTI_ALIAS_FLAG))
        }
        val DROP: Bitmap = Bitmap.createBitmap(48, 72, Bitmap.Config.ALPHA_8).also { b ->
            val r = 20f; val x = 24f; val y = 48f
            val p = Path()
            p.moveTo(x, y - r * 2.1f)
            p.cubicTo(x + r * 0.4f, y - r * 1.2f, x + r, y - r * 0.6f, x + r, y)
            p.arcTo(x - r, y - r, x + r, y + r, 0f, 180f, false)
            p.cubicTo(x - r, y - r * 0.6f, x - r * 0.4f, y - r * 1.2f, x, y - r * 2.1f)
            p.close()
            Canvas(b).drawPath(p, Paint(Paint.ANTI_ALIAS_FLAG))
        }
        val TIDAL_INK = 0xFF1B1F6B.toInt()
        const val TIDAL_TAIL = 20
        val TIDAL_BACK: Shader = LinearGradient(-150f, 0f, 150f, 0f, 0xFF3FA9F0.toInt(), 0xFF6A48D8.toInt(), Shader.TileMode.CLAMP)
        val TIDAL_FRONT: Shader = LinearGradient(-160f, -10f, 160f, 90f,
            intArrayOf(0xFFB5F6FF.toInt(), 0xFF6FCBFF.toInt(), 0xFF8E8CFF.toInt(), 0xFFA06BFF.toInt()), null, Shader.TileMode.CLAMP)
        val PETAL_COLORS = intArrayOf(0xFFFF9EC7.toInt(), 0xFFFFC7DD.toInt(), 0xFFFFE3EE.toInt())
        const val CLOUD_BACK = 0xFFE6DCFF.toInt()
        const val CLOUD_BACK_SHADE = 0xFFC8B6F2.toInt()
        const val CLOUD_SHADE = 0xFFE4DAFB.toInt()
        const val MOUTH = 0xFF5A1626.toInt()
        const val TONGUE = 0xFFFF7E95.toInt()

        private var cloudBack: Path? = null
        private var cloudFront: Path? = null

        /** Massa de trás da nuvem: união de círculos (calculada uma única vez). */
        fun cloudBackPath(): Path = cloudBack ?: union(
            floatArrayOf(-96f, 10f, 30f, -58f, -12f, 40f, -6f, -24f, 46f, 46f, -14f, 42f, 92f, 8f, 30f),
            -122f, -2f, 122f, 50f
        ).also { cloudBack = it }

        fun cloudFrontPath(): Path = cloudFront ?: union(
            floatArrayOf(-104f, 30f, 26f, -70f, 14f, 38f, -24f, 2f, 46f, 28f, 4f, 44f, 72f, 16f, 36f, 106f, 32f, 24f),
            -124f, 28f, 124f, 68f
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
