package com.henry.towerrush.media.aquatic

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import kotlin.math.PI
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Skin aquática para um bloco isométrico com as proporções do seu modelo:
 *   Largura 570  x  Altura 167,2  x  Profundidade 353,4   (valores padrão abaixo).
 *
 * - Só Canvas: sem bitmaps, imagens ou bibliotecas. Tudo é desenhado por código.
 * - Leve: nenhum objeto é criado dentro de draw() (Paints, Paths, Shaders e arrays reaproveitados).
 * - Trabalha em "unidades do modelo" (570, 167,2, 353,4...) e só aplica uma escala em pixels,
 *   então o mesmo bloco serve para qualquer tamanho de tela.
 *
 * Orientação (padrão): a LARGURA (570) fica na face ESQUERDA e a PROFUNDIDADE (353,4) na
 * face DIREITA. Se no seu jogo for o contrário, troque os valores: draw(..., w = 353.4f, d = 570f).
 *
 * Uso:
 *   private val waterSkin = WaterBlockSkin()                     // crie UMA vez
 *   val scale = larguraDesejadaEmPx / waterSkin.screenWidthUnits  // px por unidade do modelo
 *   waterSkin.draw(canvas, cx, cy, scale, SystemClock.uptimeMillis(), block.id)
 *
 * (cx, cy) = centro do losango do TOPO do bloco, em pixels.
 * Para empilhar, suba cada bloco (altura * scale) pixels: cy - i * waterSkin.heightUnits * scale.
 */
class WaterBlockSkin(
    private val widthUnits: Float = 570f,
    val heightUnits: Float = 167.2f,
    private val depthUnits: Float = 353.4f,
    /** tan do ângulo das arestas: 0.5 = isométrico 2:1 (padrão); 0.577 = isométrico verdadeiro (30°). */
    private val slope: Float = 0.5f,
    var lowQuality: Boolean = false
) {
    /** cos/sin do ângulo das arestas (o Block usa cosT para converter px em unidades da skin). */
    val cosT = (1.0 / sqrt(1.0 + slope * slope)).toFloat()
    val sinT = slope * cosT

    /** Largura total do bloco na tela, em unidades do modelo (use para calcular a escala). */
    val screenWidthUnits: Float get() = (widthUnits + depthUnits) * cosT

    /** Altura total do bloco na tela (topo + lateral), em unidades do modelo. */
    val screenHeightUnits: Float get() = (widthUnits + depthUnits) * sinT + heightUnits

    // ---------- cores (pastel aquático) ----------

    // gradientes em espaço unitário (0..1); a matriz os ajusta a cada face
    private val topShader = LinearGradient(
        0f, 0f, 1f, 1f,
        intArrayOf(0xFFD4F8FF.toInt(), 0xFF8EE3F5.toInt(), 0xFF5CC8EC.toInt()),
        floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP
    )
    private val leftShader = LinearGradient(
        0f, 0f, 0f, 1f,
        intArrayOf(0xFFB4EEFA.toInt(), 0xFF63C9EC.toInt(), 0xFF3496D2.toInt()),
        floatArrayOf(0f, 0.4f, 1f), Shader.TileMode.CLAMP
    )
    private val rightShader = LinearGradient(
        0f, 0f, 0f, 1f,
        intArrayOf(0xFF8EDDF2.toInt(), 0xFF45AEE0.toInt(), 0xFF2273B3.toInt()),
        floatArrayOf(0f, 0.4f, 1f), Shader.TileMode.CLAMP
    )

    // ---------- objetos reaproveitados ----------
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val top = Path()
    private val left = Path()
    private val right = Path()
    private val ripple = Path()
    private val matrix = Matrix()
    private val fillMesh = FloatArray((COLS + 1) * 2 * 3)
    private val foamMesh = FloatArray((COLS + 1) * 2 * 4)
    private val meshPaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val bubbleDst = RectF()
    private val twoPi = (2.0 * PI).toFloat()

    // vértices do topo (relativos ao centro do topo) e altura atual
    private var bX = 0f; private var bY = 0f   // vértice de trás
    private var rX = 0f; private var rY = 0f   // direita
    private var fX = 0f; private var fY = 0f   // frente
    private var lX = 0f; private var lY = 0f   // esquerda
    private var h = 0f

    /**
     * Desenha o bloco aquático animado.
     * @param scale pixels por unidade do modelo (ex.: 0.4f faz 570 -> 228 px).
     * @param seed use o id/índice do bloco para que cada um ondule em fase diferente.
     * @param w largura (face esquerda) e @param d profundidade (face direita); por padrão 570 e 353,4.
     */
    fun draw(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        scale: Float,
        timeMs: Long,
        seed: Int = 0,
        w: Float = widthUnits,
        d: Float = depthUnits,
        modelHeight: Float = heightUnits,
        /** Há um bloco em cima: do topo só aparece, no máximo, a faixa de um corte. */
        covered: Boolean = false
    ) {
        if (scale <= 0f) return
        val t = (timeMs % 3_600_000L) / 1000f
        val phase = (seed * 1.7f) % twoPi
        h = modelHeight

        val ax = w * cosT; val ay = w * sinT      // aresta da face esquerda (desce para a direita)
        val bx = d * cosT; val by = d * sinT      // aresta da face direita (sobe para a direita)
        fX = (ax - bx) / 2f; fY = (ay + by) / 2f
        lX = fX - ax; lY = fY - ay
        rX = fX + bx; rY = fY - by
        bX = lX + bx; bY = lY - by

        canvas.save()
        canvas.translate(cx, cy)
        canvas.scale(scale, scale)

        buildGeometry()

        // faces laterais
        matrix.setScale(1f, h + ay); matrix.postTranslate(0f, lY)
        leftShader.setLocalMatrix(matrix)
        matrix.setScale(1f, h + by); matrix.postTranslate(0f, rY)
        rightShader.setLocalMatrix(matrix)
        matrix.setScale(rX - lX, fY - bY); matrix.postTranslate(lX, bY)
        topShader.setLocalMatrix(matrix)

        drawSide(canvas, left, leftShader, true, lX, fX, lY, fY, (fX - lX), t, phase)
        drawSide(canvas, right, rightShader, false, fX, rX, fY, rY, (rX - fX), t, phase + 1.3f)
        drawTop(canvas, t, phase, covered)

        // arestas de brilho (dão volume de "vidro com água")
        stroke.strokeWidth = h * 0.022f
        stroke.color = Color.argb(150, 255, 255, 255)
        canvas.drawPath(top, stroke)
        stroke.color = Color.argb(90, 255, 255, 255)
        canvas.drawLine(fX, fY, fX, fY + h, stroke)

        canvas.restore()
    }

    // ------------------------------------------------------------------ geometria
    private fun buildGeometry() {
        top.reset()
        top.moveTo(bX, bY); top.lineTo(rX, rY); top.lineTo(fX, fY); top.lineTo(lX, lY); top.close()
        left.reset()
        left.moveTo(lX, lY); left.lineTo(fX, fY); left.lineTo(fX, fY + h); left.lineTo(lX, lY + h); left.close()
        right.reset()
        right.moveTo(fX, fY); right.lineTo(rX, rY); right.lineTo(rX, rY + h); right.lineTo(fX, fY + h); right.close()
    }

    // ------------------------------------------------------------------ faces laterais
    private fun drawSide(
        c: Canvas, face: Path, shader: Shader, isLeft: Boolean,
        x0: Float, x1: Float, e0: Float, e1: Float, faceW: Float, t: Float, phase: Float
    ) {
        // sem clipPath: as ondas já terminam exatamente nas bordas da face (recorte inclinado é caro)
        paint.shader = shader
        paint.alpha = 255
        c.drawPath(face, paint)
        paint.shader = null

        // onda de fundo (mais lenta, só no modo normal): ~1 ciclo a cada 360 unidades
        if (!lowQuality) {
            waveLayer(c, x0, x1, e0, e1, h * 0.27f, h * 0.060f, faceW / 360f, 1.7f, t, phase,
                MID, false, h * 0.02f)
        }
        // onda da frente com espuma: ~1 ciclo a cada 230 unidades
        waveLayer(c, x0, x1, e0, e1, h * 0.34f, h * 0.050f, faceW / 230f, -2.6f, t, phase + 2f,
            DEEP, true, h * 0.028f)

        if (!lowQuality) drawBubbles(c, x0, x1, e0, e1, faceW, t, phase)
    }

    /**
     * Uma onda = uma malha com textura (a borda já vem suavizada na textura). Um Path que muda a
     * cada quadro é recalculado no processador; com a torre inteira de água isso derrubava os quadros.
     */
    private fun waveLayer(
        c: Canvas, x0: Float, x1: Float, e0: Float, e1: Float,
        inset: Float, amp: Float, waves: Float, speed: Float, t: Float, phase: Float,
        fill: Bitmap, foam: Boolean, foamWidth: Float
    ) {
        val n = if (lowQuality) 6 else COLS
        val row = (n + 1) * 2
        val soft = foamWidth * 0.22f
        for (i in 0..n) {
            val u = i / n.toFloat()
            val x = x0 + (x1 - x0) * u
            val e = e0 + (e1 - e0) * u
            val y = e + inset + amp * sin(twoPi * waves * u + speed * t + phase)
            val k = i * 2
            fillMesh[k] = x; fillMesh[k + 1] = y - soft
            fillMesh[row + k] = x; fillMesh[row + k + 1] = y + soft
            fillMesh[row * 2 + k] = x; fillMesh[row * 2 + k + 1] = e + h
            if (foam) {
                val half = foamWidth * 0.56f
                foamMesh[k] = x; foamMesh[k + 1] = y - half - soft
                foamMesh[row + k] = x; foamMesh[row + k + 1] = y - half + soft
                foamMesh[row * 2 + k] = x; foamMesh[row * 2 + k + 1] = y + half - soft
                foamMesh[row * 3 + k] = x; foamMesh[row * 3 + k + 1] = y + half + soft
            }
        }
        c.drawBitmapMesh(fill, n, 2, fillMesh, 0, null, 0, meshPaint)
        if (foam) c.drawBitmapMesh(FOAM, n, 3, foamMesh, 0, null, 0, meshPaint)
    }

    private fun drawBubbles(
        c: Canvas, x0: Float, x1: Float, e0: Float, e1: Float, faceW: Float, t: Float, phase: Float
    ) {
        val n = (faceW / 140f).roundToInt().coerceIn(2, 5)
        for (i in 0 until n) {
            val prog = (t * 0.30f + i * 0.37f + phase * 0.07f) % 1f
            val bx = x0 + (x1 - x0) * ((i + 0.5f) / n) + sin(t * 2.1f + i * 2.3f + phase) * 12f
            val u = ((bx - x0) / (x1 - x0)).coerceIn(0f, 1f)
            val bottomAt = e0 + (e1 - e0) * u + h
            val by = bottomAt - 0.08f * h - prog * h * 0.62f
            val r = (6f + 2.5f * (i % 3)) * (0.6f + 0.4f * prog)
            val a = (sin(prog * PI.toFloat()) * 190f).toInt().coerceIn(0, 255)
            // bolha pronta (anel + miolo): todas saem juntas para a placa de vídeo
            val out = r * BUBBLE_PAD
            bubbleDst.set(bx - out, by - out, bx + out, by + out)
            meshPaint.alpha = a
            c.drawBitmap(BUBBLES[i % 3], null, bubbleDst, meshPaint)
        }
        meshPaint.alpha = 255
    }

    // ------------------------------------------------------------------ topo
    private fun drawTop(c: Canvas, t: Float, phase: Float, covered: Boolean) {

        paint.shader = topShader
        paint.alpha = 255
        c.drawPath(top, paint)
        paint.shader = null

        // (as ondulações e os brilhos ficam sempre dentro do losango: não precisam de recorte)
        if (!lowQuality && !covered) {
            // ondulações em paralelogramo que se expandem do centro
            stroke.strokeWidth = h * 0.02f
            for (i in 0 until 3) {
                val s = (t * 0.38f + i / 3f + phase * 0.1f) % 1f
                stroke.color = Color.argb(((1f - s) * 150f).toInt(), 255, 255, 255)
                ripple.reset()
                ripple.moveTo(bX * s, bY * s); ripple.lineTo(rX * s, rY * s)
                ripple.lineTo(fX * s, fY * s); ripple.lineTo(lX * s, lY * s); ripple.close()
                c.drawPath(ripple, stroke)
            }
            // brilhos cintilantes (posições em coordenadas p,q do topo)
            for (i in 0 until 3) {
                val v = sin(t * 2.7f + i * 2.1f + phase)
                if (v > 0.6f) {
                    val p = SPARK_P[i]; val q = SPARK_Q[i]
                    val sx = bX + p * (rX - bX) + q * (lX - bX)
                    val sy = bY + p * (rY - bY) + q * (lY - bY)
                    paint.color = Color.argb(((v - 0.6f) / 0.4f * 230f).toInt(), 255, 255, 255)
                    c.drawCircle(sx, sy, h * 0.04f, paint)
                }
            }
        }
    }

    internal companion object {
        private const val COLS = 12

        /** Faixa vertical de cor: transparente na borda (suaviza o serrilhado) e cheia no resto. */
        fun band(argb: Int, bottomSoft: Boolean): Bitmap {
            val n = 32
            val edge = if (bottomSoft) n / 3f else n / 2f   // uma linha da malha
            val px = IntArray(n * 2)
            for (j in 0 until n) {
                val v = j + 0.5f
                var k = (v / edge).coerceAtMost(1f)
                if (bottomSoft) k = minOf(k, ((n - v) / edge).coerceAtMost(1f))
                val c = ((Color.alpha(argb) * k).roundToInt() shl 24) or (argb and 0xFFFFFF)
                px[j * 2] = c; px[j * 2 + 1] = c
            }
            return Bitmap.createBitmap(px, 2, n, Bitmap.Config.ARGB_8888)
        }

        // cores pastel aquáticas, compartilhadas por todos os blocos
        private val MID = band(0x784DB6E6, false)
        private val DEEP = band(0x692B7FBF, false)
        private val FOAM = band(0xD2FFFFFF.toInt(), true)

        private const val BUBBLE_PAD = 1.3f
        private val BUBBLES = Array(3) { i ->
            val n = 48
            Bitmap.createBitmap(n, n, Bitmap.Config.ARGB_8888).also { b ->
                val rad = n / 2f / BUBBLE_PAD
                val c = Canvas(b)
                val p = Paint(Paint.ANTI_ALIAS_FLAG)
                p.color = Color.argb(63, 255, 255, 255)
                c.drawCircle(n / 2f, n / 2f, rad, p)
                p.color = Color.WHITE
                p.style = Paint.Style.STROKE
                p.strokeWidth = rad * 2f / ((6f + 2.5f * i) * 0.8f)   // a mesma espessura de traço em toda bolha
                c.drawCircle(n / 2f, n / 2f, rad, p)
            }
        }

        /** Água e espuma do molde (opacas: a transparência vem do Paint). */
        val MOLD_WATER = band(0xFF2EA8E6.toInt(), false)
        val MOLD_FOAM = band(0xFFFFFFFF.toInt(), true)
        private val SPARK_P = floatArrayOf(0.30f, 0.70f, 0.55f)
        private val SPARK_Q = floatArrayOf(0.40f, 0.30f, 0.75f)
    }
}
