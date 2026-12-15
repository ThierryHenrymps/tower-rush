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
import kotlin.math.sqrt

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
     * Construção com água (skin Aquática): instante (uptimeMillis) em que a água chega e o
     * bloco começa a se materializar; 0 = bloco já sólido. Só muda o DESENHO — posição,
     * tamanho e colisão do bloco são os mesmos desde o encaixe.
     */
    var waterFormStartMs: Long = 0L
    var waterFormDurationMs: Long = 300L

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
    private val waterSkin = WaterBlockSkin()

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

        topPaint.shader = LinearGradient(
            0f, 0f, lx + dxp, -ly + dyp,
            ColorUtils.lighten(color, 0.30f), ColorUtils.lighten(color, 0.16f), Shader.TileMode.CLAMP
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
        if (waterFormStartMs != 0L) {
            val now = SystemClock.uptimeMillis()
            val k = (now - waterFormStartMs).toFloat() / waterFormDurationMs
            if (k >= 1f) {
                waterFormStartMs = 0L
            } else {
                drawWaterForming(canvas, k, now)
                return
            }
        }
        drawSolid(canvas)
    }

    private val formClip = Path()
    private val waterFill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val waterLine = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }

    /**
     * Materialização aquática: antes da água chegar (k < 0) só um contorno-fantasma marca o
     * lugar; depois a água enche a silhueta de baixo para cima e o bloco "solidifica" por
     * baixo dela, com uma superfície ondulada brilhante no nível da água.
     */
    private fun drawWaterForming(canvas: Canvas, k: Float, now: Long) {
        val px = ax
        val py = ay
        val t = (now % 100_000L) / 1000f
        canvas.save()
        canvas.translate(px, py)
        val top = -ly                       // topo da silhueta (relativo)
        val bottom = dyp + height           // base da silhueta (relativo)
        val right = lx + dxp
        if (k < 0f) {
            // fantasma: onde o bloco vai surgir
            waterLine.color = 0x666FE6FF
            waterLine.strokeWidth = max(2f, height * 0.03f)
            canvas.drawPath(topPath, waterLine)
            canvas.drawPath(leftPath, waterLine)
            canvas.drawPath(rightPath, waterLine)
            canvas.restore()
            return
        }
        val e = 1f - (1f - k) * (1f - k)
        // 1) água translúcida ocupando a silhueta inteira (condensando)
        waterFill.shader = null
        waterFill.color = ColorUtils.withAlpha(0xFF6FE6FF.toInt(), (110 * (1f - k * 0.6f)).toInt())
        canvas.drawPath(leftPath, waterFill)
        canvas.drawPath(rightPath, waterFill)
        waterFill.color = ColorUtils.withAlpha(0xFFBFF6FF.toInt(), (130 * (1f - k * 0.6f)).toInt())
        canvas.drawPath(topPath, waterFill)
        // 2) bloco sólido aparecendo de baixo para cima, sob uma superfície de onda
        val level = bottom - (bottom - top + 6f) * e
        val amp = height * 0.07f * (1f - k)
        formClip.reset()
        formClip.moveTo(-4f, level)
        val steps = 10
        for (i in 1..steps) {
            val xx = -4f + (right + 8f) * i / steps
            formClip.lineTo(xx, level + sin(xx * 0.06f + t * 14f) * amp)
        }
        formClip.lineTo(right + 4f, bottom + 6f)
        formClip.lineTo(-4f, bottom + 6f)
        formClip.close()
        canvas.save()
        canvas.clipPath(formClip)
        canvas.translate(-px, -py)
        drawSolid(canvas)
        canvas.restore()
        // 3) véu de água sobre a parte já sólida, sumindo ao final
        canvas.save()
        canvas.clipPath(formClip)
        waterFill.color = ColorUtils.withAlpha(0xFF2EA8E6.toInt(), (150 * (1f - k)).toInt())
        canvas.drawPath(leftPath, waterFill)
        canvas.drawPath(rightPath, waterFill)
        canvas.drawPath(topPath, waterFill)
        canvas.restore()
        // 4) linha brilhante da superfície (recortada à silhueta)
        canvas.save()
        formClip.reset()
        formClip.addPath(leftPath); formClip.addPath(rightPath); formClip.addPath(topPath)
        canvas.clipPath(formClip)
        waterLine.color = ColorUtils.withAlpha(Color.WHITE, (230 * (1f - k * 0.5f)).toInt())
        waterLine.strokeWidth = max(2.5f, height * 0.045f)
        var prevX = -4f
        var prevY = level + sin(prevX * 0.06f + t * 14f) * amp
        for (i in 1..steps) {
            val xx = -4f + (right + 8f) * i / steps
            val yy = level + sin(xx * 0.06f + t * 14f) * amp
            canvas.drawLine(prevX, prevY, xx, yy, waterLine)
            prevX = xx; prevY = yy
        }
        canvas.restore()
        canvas.restore()
    }

    private fun drawSolid(canvas: Canvas) {
        val layered = alpha < 255
        val px = ax
        val py = ay

        if (isAquatic) {
            if (layered) {
                canvas.saveLayerAlpha(px - 4f, minY - 4f, maxX + 4f, maxY + 4f, alpha)
            }
            val v = FloatArray(8)
            topVertices(v)
            val cx = (v[0] + v[4]) * 0.5f
            val cy = (v[1] + v[5]) * 0.5f
            val edgeW = sqrt((v[2] - v[0]) * (v[2] - v[0]) + (v[3] - v[1]) * (v[3] - v[1]))
            val scale = if (edgeW > 0f) edgeW / 570f else 1f
            val modelH = if (scale > 0f) height / scale else 167.2f
            val depthRatio = if (width > 0f) depth * (570f / width) else 353.4f
            // velocidade da água ajustável (AQUA_ANIM_SPEED); o bloco em movimento ondula mais devagar
            val speed = AQUA_ANIM_SPEED * (if (landedAtMs == 0L) AQUA_MOVING_FACTOR else 1f)
            val adjustedTime = (SystemClock.uptimeMillis() * speed).toLong()
            waterSkin.draw(canvas, cx, cy, scale, adjustedTime, x.toInt() + y.toInt(), 570f, depthRatio, modelH)
            if (layered) canvas.restore()
            return
        }

        if (layered) {
            canvas.saveLayerAlpha(px - 4f, minY - 4f, maxX + 4f, maxY + 4f, alpha)
        }
        canvas.save()
        canvas.translate(px, py)
        val sq = squash()
        if (sq != 0f) canvas.scale(1f + sq * 0.3f, 1f - sq, (lx + dxp) * 0.5f, dyp + height)

        canvas.drawPath(leftPath, leftPaint)
        canvas.drawPath(rightPath, rightPaint)
        canvas.drawPath(topPath, topPaint)

        // arestas iluminadas (luz vem de cima à esquerda)
        canvas.drawLine(0f, 0f, lx, -ly, rimPaint)
        canvas.drawLine(0f, 0f, dxp, dyp, rimPaint)
        canvas.drawLine(dxp, dyp, dxp, dyp + height, cornerPaint)
        canvas.restore()
        if (layered) canvas.restore()
    }

    /** Sombra projetada por [upper] sobre a face superior deste bloco. */
    fun drawShadowOf(canvas: Canvas, upper: Block) {
        if (isAquatic || upper.isAquatic) return
        if (upper.waterFormStartMs != 0L || waterFormStartMs != 0L) return   // ainda é água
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
        /** Fator extra enquanto o bloco ainda está se movendo (ondula mais calmo). */
        const val AQUA_MOVING_FACTOR = 0.4f
    }
}
