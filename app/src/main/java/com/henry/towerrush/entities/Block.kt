package com.henry.towerrush.entities

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import android.os.SystemClock
import com.henry.towerrush.media.aquatic.WaterBlockSkin
import com.henry.towerrush.ui.ColorUtils
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.sin

/**
 * Prisma isométrico com três faces visíveis (topo, esquerda, direita), no estilo da referência.
 * Integra a skin aquática oficial (WaterBlockSkin) escalada perfeitamente ao tamanho dos demais blocos.
 */
class Block(
    var x: Float,
    var y: Float,
    var width: Float,
    val height: Float,
    val color: Int,
    val depth: Float = IsoProjection.depth,
    val isAquatic: Boolean = false
) {
    /** 0..255 – usado nos pedaços cortados que caem. */
    var alpha: Int = 255

    /** Marca (uptimeMillis) do encaixe; 0 = sem animação. */
    var landedAtMs: Long = 0L

    /**
     * Construção com água (mago Maré). Máquina de estados SÓ DE DESENHO — posição, tamanho e
     * colisão do bloco são sempre os do sistema normal:
     *
     *   NONE ──beginWaterMold()──▶ MOLD ──scheduleWaterForm()──▶ AWAITING ──(tempo)──▶ FORMING ──(tempo)──▶ NONE
     *
     * MOLD: o bloco em movimento é um "molde de água" translúcido (nunca aparece sólido antes da magia).
     * AWAITING: encaixado, esperando o fluxo chegar. FORMING: a água se transforma no bloco.
     * Só é possível agendar a partir de MOLD: um segundo agendamento é ignorado (nada de criação dupla).
     */
    enum class WaterPhase { NONE, MOLD, AWAITING, FORMING }

    @Volatile var waterPhase: WaterPhase = WaterPhase.NONE
        private set
    @Volatile private var waterArriveMs = 0L
    @Volatile private var waterSolidMs = 0L

    /** O bloco ainda não é sólido (molde/água)? */
    val isWaterBuilding: Boolean get() = waterPhase != WaterPhase.NONE

    fun beginWaterMold() {
        if (waterPhase == WaterPhase.NONE) waterPhase = WaterPhase.MOLD
    }

    /** Agenda a materialização (uptimeMillis). Retorna false se não estava em MOLD (já agendado/sólido). */
    fun scheduleWaterForm(arriveMs: Long, solidMs: Long): Boolean {
        if (waterPhase != WaterPhase.MOLD) return false
        waterArriveMs = arriveMs
        waterSolidMs = maxOf(solidMs, arriveMs + 1L)
        waterPhase = WaterPhase.AWAITING
        return true
    }

    /** Fica sólido imediatamente (cancelamento, nova partida, mago ausente). */
    fun finishWaterBuild() {
        waterPhase = WaterPhase.NONE
    }

    /** Avança a fase pelo relógio; devolve o progresso da forma (0..1) ou -1 se não está formando. */
    private fun advanceWater(now: Long): Float {
        when (waterPhase) {
            WaterPhase.AWAITING -> if (now >= waterArriveMs) waterPhase = WaterPhase.FORMING else return -1f
            WaterPhase.NONE, WaterPhase.MOLD -> return -1f
            WaterPhase.FORMING -> {}
        }
        val k = (now - waterArriveMs).toFloat() / (waterSolidMs - waterArriveMs)
        if (k >= 1f) { waterPhase = WaterPhase.NONE; return -1f }
        return k.coerceAtLeast(0f)
    }

    /** Semente estável por bloco (a fase da água não pode depender da posição, que muda). */
    private val seed = nextSeed++

    // posição do vértice esquerdo da face superior, em coordenadas de mundo/tela
    val ax: Float get() = IsoProjection.ox + x * IsoProjection.ux
    val ay: Float get() = y - (x - IsoProjection.xRef) * IsoProjection.uy
    val minY: Float get() = ay - width * IsoProjection.uy
    val maxY: Float get() = ay + depth * IsoProjection.uy + height
    val maxX: Float get() = ax + (width + depth) * IsoProjection.ux

    private var builtWidth = -1f
    private var builtVersion = -1
    private var lx = 0f
    private var ly = 0f
    private var dxp = 0f
    private var dyp = 0f

    private val topPath = Path()
    private val leftPath = Path()
    private val rightPath = Path()
    private val shadowPath = Path()
    // estilo cartoon: silhueta com contorno, chanfro no topo, faixas de sombra e brilho
    private val outlinePath = Path()
    private val bevelPath = Path()
    private val leftBand = Path()
    private val rightBand = Path()
    private val glossPath = Path()
    private val inkPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeJoin = Paint.Join.ROUND; strokeCap = Paint.Cap.ROUND
    }
    private val flat = Paint(Paint.ANTI_ALIAS_FLAG)
    private var bevelColor = 0
    private var bandLeft = 0
    private var bandRight = 0
    private val waterSkin = WaterBlockSkin(slope = IsoProjection.uy / IsoProjection.ux)

    private val topPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val leftPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rightPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = 0x90FFFFFF.toInt()
        strokeWidth = max(1.5f, height * 0.018f)
        strokeCap = Paint.Cap.ROUND
    }
    private val cornerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = 0x44FFFFFF
        strokeWidth = max(1.2f, height * 0.012f)
        strokeCap = Paint.Cap.ROUND
    }

    /** Escreve os 4 vértices da face superior (A, B, C, D) em [out] (8 floats, coordenadas de mundo). */
    fun topVertices(out: FloatArray) {
        val a = ax
        val b = ay
        val u = IsoProjection.ux
        val v = IsoProjection.uy
        val l1 = width * u
        val l2 = width * v
        val d1 = depth * u
        val d2 = depth * v
        out[0] = a; out[1] = b
        out[2] = a + l1; out[3] = b - l2
        out[4] = a + l1 + d1; out[5] = b - l2 + d2
        out[6] = a + d1; out[7] = b + d2
    }

    private fun rebuild() {
        builtWidth = width
        builtVersion = IsoProjection.version
        val h = height
        lx = width * IsoProjection.ux
        ly = width * IsoProjection.uy
        dxp = depth * IsoProjection.ux
        dyp = depth * IsoProjection.uy

        topPath.reset()
        topPath.moveTo(0f, 0f); topPath.lineTo(lx, -ly)
        topPath.lineTo(lx + dxp, -ly + dyp); topPath.lineTo(dxp, dyp); topPath.close()

        leftPath.reset()
        leftPath.moveTo(0f, 0f); leftPath.lineTo(dxp, dyp)
        leftPath.lineTo(dxp, dyp + h); leftPath.lineTo(0f, h); leftPath.close()

        rightPath.reset()
        rightPath.moveTo(dxp, dyp); rightPath.lineTo(lx + dxp, -ly + dyp)
        rightPath.lineTo(lx + dxp, -ly + dyp + h); rightPath.lineTo(dxp, dyp + h); rightPath.close()

        outlinePath.reset()
        outlinePath.moveTo(0f, 0f); outlinePath.lineTo(lx, -ly); outlinePath.lineTo(lx + dxp, -ly + dyp)
        outlinePath.lineTo(lx + dxp, -ly + dyp + h); outlinePath.lineTo(dxp, dyp + h); outlinePath.lineTo(0f, h)
        outlinePath.close()

        // chanfro: o topo recuado para dentro (moldura clara em volta)
        val m = (h * 0.14f).coerceAtMost(minOf(width, depth) * 0.22f)
        bevelPath.reset()
        // vértices do topo: A(0,0) B(lx,-ly) C(lx+dxp,-ly+dyp) D(dxp,dyp); recua cada um para o centro
        val cx = (lx + dxp) * 0.5f; val cy = (-ly + dyp) * 0.5f
        fun ins(vx: Float, vy: Float, k: Float) = floatArrayOf(vx + (cx - vx) * k, vy + (cy - vy) * k)
        val kx = (m / maxOf(1f, minOf(width, depth) * 0.5f)).coerceIn(0.08f, 0.35f)
        val a = ins(0f, 0f, kx); val b = ins(lx, -ly, kx); val c = ins(lx + dxp, -ly + dyp, kx); val d = ins(dxp, dyp, kx)
        bevelPath.moveTo(a[0], a[1]); bevelPath.lineTo(b[0], b[1]); bevelPath.lineTo(c[0], c[1]); bevelPath.lineTo(d[0], d[1]); bevelPath.close()

        // faixa de sombra na base das faces laterais (corte duro, estilo cel)
        val bh = h * 0.26f
        leftBand.reset()
        leftBand.moveTo(0f, h - bh); leftBand.lineTo(dxp, dyp + h - bh); leftBand.lineTo(dxp, dyp + h); leftBand.lineTo(0f, h); leftBand.close()
        rightBand.reset()
        rightBand.moveTo(dxp, dyp + h - bh); rightBand.lineTo(lx + dxp, -ly + dyp + h - bh)
        rightBand.lineTo(lx + dxp, -ly + dyp + h); rightBand.lineTo(dxp, dyp + h); rightBand.close()

        // brilho vertical na face esquerda, perto da quina da frente
        val g0 = 0.10f; val g1 = 0.16f
        glossPath.reset()
        glossPath.moveTo(dxp * g0, dyp * g0 + h * 0.14f); glossPath.lineTo(dxp * g1, dyp * g1 + h * 0.14f)
        glossPath.lineTo(dxp * g1, dyp * g1 + h * 0.52f); glossPath.lineTo(dxp * g0, dyp * g0 + h * 0.52f); glossPath.close()
        val r = (h * 0.035f).coerceAtLeast(1.5f)
        glossPath.addCircle(dxp * (g0 + g1) * 0.5f, dyp * (g0 + g1) * 0.5f + h * 0.62f, r, Path.Direction.CW)

        bevelColor = ColorUtils.lighten(color, 0.42f)
        bandLeft = ColorUtils.darken(color, 0.12f)
        bandRight = ColorUtils.darken(color, 0.36f)
        inkPaint.color = ColorUtils.darken(color, 0.62f)
        inkPaint.strokeWidth = (h * 0.045f).coerceIn(2f, 6f)

        topPaint.shader = LinearGradient(
            0f, 0f, lx + dxp, -ly + dyp,
            ColorUtils.lighten(color, 0.24f), ColorUtils.lighten(color, 0.08f), Shader.TileMode.CLAMP
        )
        leftPaint.shader = LinearGradient(
            0f, 0f, 0f, dyp + h,
            ColorUtils.lighten(color, 0.04f), ColorUtils.darken(color, 0.06f), Shader.TileMode.CLAMP
        )
        rightPaint.shader = LinearGradient(
            0f, -ly + dyp, 0f, dyp + h,
            ColorUtils.darken(color, 0.14f), ColorUtils.darken(color, 0.26f), Shader.TileMode.CLAMP
        )
    }

    private fun squash(): Float {
        if (landedAtMs == 0L) return 0f
        val t = (SystemClock.uptimeMillis() - landedAtMs) / 1000f
        if (t > 0.6f) { landedAtMs = 0L; return 0f }
        return 0.10f * exp(-6f * t) * cos(16f * t)
    }

    fun draw(canvas: Canvas) {
        if (builtWidth != width || builtVersion != IsoProjection.version) rebuild()
        if (waterPhase != WaterPhase.NONE) {
            val now = SystemClock.uptimeMillis()
            val k = advanceWater(now)
            when {
                k >= 0f -> { drawWaterForming(canvas, k, now); return }
                waterPhase != WaterPhase.NONE -> { drawWaterMold(canvas, now, if (waterPhase == WaterPhase.AWAITING) 1f else 0f); return }
            }
        }
        drawSolid(canvas)
    }

    private val formClip = Path()
    private val levelPath = Path()
    private val surfPath = Path()
    private val waterFill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val waterLine = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val topV = FloatArray(8)

    /**
     * Linha do nível da água nas duas faces laterais (relativa ao vértice esquerdo do topo).
     * [f] = enchimento das laterais (0 = vazio, 1 = cheio). A linha acompanha as arestas
     * inclinadas das faces, então a água "mora" dentro do bloco, em perspectiva correta.
     * Escreve a linha em [surfPath] e o volume abaixo dela em [levelPath].
     */
    private fun buildLevel(f: Float, amp: Float, t: Float) {
        val hl = height * (1f - f.coerceIn(0f, 1f))
        val n = 8
        surfPath.reset()
        levelPath.reset()
        // face esquerda: (0,0) → (dxp,dyp); face direita: (dxp,dyp) → (lx+dxp, dyp-ly)
        for (i in 0..2 * n) {
            val xx: Float
            val yy: Float
            if (i <= n) {
                val u = i / n.toFloat()
                xx = dxp * u; yy = dyp * u
            } else {
                val u = (i - n) / n.toFloat()
                xx = dxp + lx * u; yy = dyp - ly * u
            }
            val edge = if (i == 0 || i == 2 * n) 0f else 1f
            val wv = sin(xx * 0.045f + t * 7.5f) * amp + sin(xx * 0.11f - t * 11f) * amp * 0.45f
            val y = yy + hl + wv * edge
            if (i == 0) { surfPath.moveTo(xx, y); levelPath.moveTo(xx, y) } else { surfPath.lineTo(xx, y); levelPath.lineTo(xx, y) }
        }
        levelPath.lineTo(lx + dxp, dyp - ly + height + 2f)
        levelPath.lineTo(dxp, dyp + height + 2f)
        levelPath.lineTo(0f, height + 2f)
        levelPath.close()
    }

    private fun clipToSilhouette(canvas: Canvas) {
        formClip.reset()
        formClip.addPath(leftPath); formClip.addPath(rightPath); formClip.addPath(topPath)
        canvas.clipPath(formClip)
    }

    /**
     * Molde de água: o bloco ainda não existe como sólido. Faces de "vidro" translúcido com a
     * água balançando lá dentro. [charged] (0..1) = já encaixado, esperando o fluxo (brilha mais).
     */
    private fun drawWaterMold(canvas: Canvas, now: Long, charged: Float) {
        val t = ((now + seed * 137L) % 100_000L) / 1000f
        val layered = alpha < 255
        if (layered) canvas.saveLayerAlpha(ax - 6f, minY - 6f, maxX + 6f, maxY + 6f, alpha)
        canvas.save()
        canvas.translate(ax, ay)
        val pulse = 0.5f + 0.5f * sin(t * 9f)
        // vidro
        waterFill.shader = null
        waterFill.color = ColorUtils.withAlpha(0xFF8FE9FF.toInt(), 46 + (30 * charged).toInt())
        canvas.drawPath(leftPath, waterFill)
        waterFill.color = ColorUtils.withAlpha(0xFF5CC8EC.toInt(), 52 + (30 * charged).toInt())
        canvas.drawPath(rightPath, waterFill)
        waterFill.color = ColorUtils.withAlpha(0xFFD4F8FF.toInt(), 58 + (40 * charged).toInt())
        canvas.drawPath(topPath, waterFill)
        // água balançando no fundo do molde
        canvas.save()
        clipToSilhouette(canvas)
        buildLevel(0.34f + 0.04f * charged, height * 0.05f, t)
        waterFill.color = ColorUtils.withAlpha(0xFF2EA8E6.toInt(), 120 + (40 * charged).toInt())
        canvas.drawPath(levelPath, waterFill)
        waterLine.strokeWidth = max(2f, height * 0.03f)
        waterLine.color = ColorUtils.withAlpha(Color.WHITE, 170)
        canvas.drawPath(surfPath, waterLine)
        // bolhas subindo
        for (i in 0 until 4) {
            val pr = (t * 0.7f + i * 0.27f + seed * 0.13f) % 1f
            val u = (i + 0.5f) / 4f
            val bx = (lx + dxp) * u
            val baseY = if (bx < dxp) dyp * (bx / dxp.coerceAtLeast(1f)) else dyp - ly * ((bx - dxp) / lx.coerceAtLeast(1f))
            val by = baseY + height * (0.95f - pr * 0.55f)
            waterLine.strokeWidth = max(1.2f, height * 0.012f)
            waterLine.color = ColorUtils.withAlpha(Color.WHITE, (sin(pr * PI_F) * 200f).toInt())
            canvas.drawCircle(bx, by, height * (0.025f + 0.02f * (i % 2)), waterLine)
        }
        canvas.restore()
        // contorno luminoso (marca exatamente onde o bloco vai surgir)
        waterLine.strokeWidth = max(2f, height * 0.028f)
        waterLine.color = ColorUtils.withAlpha(0xFFBFF6FF.toInt(), 170 + (60 * charged * pulse).toInt())
        canvas.drawPath(topPath, waterLine)
        canvas.drawLine(0f, 0f, 0f, height, waterLine)
        canvas.drawLine(dxp, dyp, dxp, dyp + height, waterLine)
        canvas.drawLine(lx + dxp, dyp - ly, lx + dxp, dyp - ly + height, waterLine)
        canvas.drawLine(0f, height, dxp, dyp + height, waterLine)
        canvas.drawLine(dxp, dyp + height, lx + dxp, dyp - ly + height, waterLine)
        canvas.restore()
        if (layered) canvas.restore()
    }

    /**
     * Materialização (k 0..1): a água que chegou enche o molde (acompanhando as faces) e o bloco
     * sólido surge por baixo dela; no fim o véu de água escorre e só resta o bloco.
     */
    private fun drawWaterForming(canvas: Canvas, k: Float, now: Long) {
        val t = ((now + seed * 137L) % 100_000L) / 1000f
        val fillK = (k / 0.55f).coerceIn(0f, 1f)
        val f = 0.38f + 0.87f * (1f - (1f - fillK) * (1f - fillK))     // até 1.25: transborda para o topo
        val sk = ((k - 0.2f) / 0.8f).coerceIn(0f, 1f)
        val sf = sk * sk * (3f - 2f * sk) * 1.25f                     // nível do sólido (atrás da água)

        // 1) sólido revelado de baixo para cima
        canvas.save()
        canvas.translate(ax, ay)
        if (sf > 0f) {
            canvas.save()
            buildLevel(sf, height * 0.04f * (1f - k), t)
            formClip.reset()
            formClip.addPath(levelPath)
            if (sf >= 1f) formClip.addPath(topPath)
            canvas.clipPath(formClip)
            canvas.translate(-ax, -ay)
            drawSolid(canvas)
            canvas.restore()
        }
        // 2) água enchendo o molde
        canvas.save()
        clipToSilhouette(canvas)
        val veil = (1f - k)
        waterFill.shader = null
        waterFill.color = ColorUtils.withAlpha(0xFF8FE9FF.toInt(), (60 * veil).toInt())
        canvas.drawPath(leftPath, waterFill)
        canvas.drawPath(rightPath, waterFill)
        canvas.drawPath(topPath, waterFill)
        buildLevel(f, height * 0.07f * (1f - fillK * 0.7f), t)
        waterFill.color = ColorUtils.withAlpha(0xFF2EA8E6.toInt(), (165 * veil).toInt())
        canvas.drawPath(levelPath, waterFill)
        if (f > 1f) {
            // a água cobre o topo e vira a face superior
            waterFill.color = ColorUtils.withAlpha(0xFF9BEEFF.toInt(), (190 * ((f - 1f) / 0.25f) * veil).toInt())
            canvas.drawPath(topPath, waterFill)
        }
        if (f < 1f) {
            waterLine.strokeWidth = max(2.5f, height * 0.04f)
            waterLine.color = ColorUtils.withAlpha(Color.WHITE, (230 * veil).toInt())
            canvas.drawPath(surfPath, waterLine)
        }
        // brilho de "condensação" percorrendo o bloco
        val sweep = (k * 1.4f).coerceIn(0f, 1f)
        waterLine.strokeWidth = max(3f, height * 0.06f)
        waterLine.color = ColorUtils.withAlpha(Color.WHITE, (120 * sin(sweep * PI_F)).toInt())
        val sx = (lx + dxp) * sweep
        canvas.drawLine(sx - height * 0.3f, -ly - height, sx + height * 0.3f, dyp + height * 2f, waterLine)
        canvas.restore()
        // 3) contorno do molde se apagando
        waterLine.strokeWidth = max(2f, height * 0.028f)
        waterLine.color = ColorUtils.withAlpha(0xFFBFF6FF.toInt(), (220 * veil).toInt())
        canvas.drawPath(topPath, waterLine)
        canvas.restore()
    }

    private fun drawSolid(canvas: Canvas) {
        val layered = alpha < 255
        val px = ax
        val py = ay
        if (layered) {
            canvas.saveLayerAlpha(px - 8f, minY - 8f, maxX + 8f, maxY + 8f, alpha)
        }
        canvas.save()
        val sq = squash()
        if (sq != 0f) canvas.scale(1f + sq * 0.3f, 1f - sq, px + (lx + dxp) * 0.5f, py + dyp + height)

        if (isAquatic) {
            drawAquaticSkin(canvas)
        } else {
            canvas.translate(px, py)
            drawCartoon(canvas)
        }
        canvas.restore()
        if (layered) canvas.restore()
    }

    /** Bloco no estilo cartoon da arte nova (mesma geometria de sempre). */
    private fun drawCartoon(canvas: Canvas) {
        canvas.drawPath(leftPath, leftPaint)
        canvas.drawPath(rightPath, rightPaint)
        flat.shader = null
        flat.color = bandLeft; canvas.drawPath(leftBand, flat)
        flat.color = bandRight; canvas.drawPath(rightBand, flat)
        // topo: moldura clara (chanfro) e miolo em degradê
        flat.color = bevelColor; canvas.drawPath(topPath, flat)
        canvas.drawPath(bevelPath, topPaint)
        // brilho na face esquerda
        flat.color = 0x80FFFFFF.toInt(); canvas.drawPath(glossPath, flat)
        // luz nas arestas de cima
        canvas.drawLine(0f, 0f, lx, -ly, rimPaint)
        canvas.drawLine(0f, 0f, dxp, dyp, rimPaint)
        // tinta: arestas internas finas, silhueta grossa
        val w = inkPaint.strokeWidth
        inkPaint.strokeWidth = w * 0.55f
        canvas.drawLine(dxp, dyp, dxp, dyp + height, inkPaint)
        canvas.drawLine(dxp, dyp, lx + dxp, -ly + dyp, inkPaint)
        canvas.drawLine(0f, 0f, dxp, dyp, inkPaint)
        inkPaint.strokeWidth = w
        canvas.drawPath(outlinePath, inkPaint)
    }

    /**
     * Skin aquática encaixada na geometria EXATA deste bloco.
     *
     * Na projeção do jogo a face ESQUERDA visível corre ao longo da PROFUNDIDADE (desce para a
     * direita) e a face DIREITA ao longo da LARGURA (sobe para a direita). A skin chama esses
     * lados de "w" (esquerda) e "d" (direita); antes a largura ia para a face esquerda e o
     * desenho saía espelhado — num bloco cortado o recorte aparecia "ao contrário".
     * A escala é fixa pela altura (ondas/bolhas do mesmo tamanho em todo bloco, cortado ou não).
     */
    private fun drawAquaticSkin(canvas: Canvas) {
        val skin = waterSkin
        val scale = height / skin.heightUnits
        if (scale <= 0f) return
        val k = IsoProjection.ux / (skin.cosT * scale)   // px horizontais → unidades da skin
        topVertices(topV)
        val cx = (topV[0] + topV[4]) * 0.5f
        val cy = (topV[1] + topV[5]) * 0.5f
        val time = (SystemClock.uptimeMillis() * AQUA_ANIM_SPEED).toLong()
        skin.draw(canvas, cx, cy, scale, time, seed, depth * k, width * k, skin.heightUnits)
    }

    /** Sombra projetada por [upper] sobre a face superior deste bloco. */
    fun drawShadowOf(canvas: Canvas, upper: Block) {
        if (isAquatic || upper.isAquatic) return
        if (upper.isWaterBuilding || isWaterBuilding) return   // ainda é água
        if (builtWidth != width || builtVersion != IsoProjection.version) rebuild()
        canvas.save()
        canvas.translate(ax, ay)
        canvas.clipPath(topPath)
        val ox = upper.ax - ax
        val oy = upper.ay + upper.height - ay
        val sx = upper.height * 0.45f * 0.894f
        val sy = upper.height * 0.45f * 0.447f
        shadowPaint.color = 0x22150038
        drawFootprint(canvas, ox + sx * 1.8f, oy + sy * 1.8f, upper)
        shadowPaint.color = 0x44150038
        drawFootprint(canvas, ox + sx, oy + sy, upper)
        canvas.restore()
    }

    private fun drawFootprint(canvas: Canvas, px: Float, py: Float, u: Block) {
        val l1 = u.width * IsoProjection.ux
        val l2 = u.width * IsoProjection.uy
        val d1 = u.depth * IsoProjection.ux
        val d2 = u.depth * IsoProjection.uy
        shadowPath.reset()
        shadowPath.moveTo(px, py); shadowPath.lineTo(px + l1, py - l2)
        shadowPath.lineTo(px + l1 + d1, py - l2 + d2); shadowPath.lineTo(px + d1, py + d2)
        shadowPath.close()
        canvas.drawPath(shadowPath, shadowPaint)
    }

    companion object {
        /** Velocidade da animação da água do tema Aquático (1 = normal; 0.5 = metade; 2 = dobro). */
        const val AQUA_ANIM_SPEED = 1f
        private const val PI_F = 3.1415927f
        private var nextSeed = 1
    }
}
