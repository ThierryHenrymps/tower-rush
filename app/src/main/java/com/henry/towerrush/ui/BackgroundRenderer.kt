package com.henry.towerrush.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.RectF
import com.henry.towerrush.R
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.Future
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

/**
 * Cenário de fantasia cartoon, em camadas pintadas no mesmo traço dos magos (res cen_*.webp, geradas por tools/cenario), com paralaxe.
 *
 * - Plano distante: céu, estrelas, cometas, lua, castelo, ilhas na bruma.
 * - Plano intermediário: ilhas, nuvens, luar e quedas de energia (o mago e a torre vêm por cima).
 * - Primeiro plano: nuvens, névoa e vegetação dos cantos ([drawForeground]); a ilha principal,
 *   onde o mago fica, é [drawMainIsland].
 *
 * As imagens são só as peças; todo movimento é feito aqui. Por quadro há apenas drawBitmap.
 */
class BackgroundRenderer(context: Context) {

    private enum class Kind { ISLAND, CASTLE, CLOUD }

    /**
     * [xf] centro (ilhas) ou posição inicial (nuvens) em fração da largura; [yf] topo em fração da
     * altura; [size] largura em fração da unidade do cenário; [depth] paralaxe; [haze] 0 perto, 2 longe.
     */
    private class Item(
        val kind: Kind, val sprite: Int, val xf: Float, val yf: Float, val size: Float,
        val depth: Float, val speed: Float = 0f, val phase: Float = 0f, val alpha: Int = 255,
        val haze: Int = 0, val wrap: Boolean = true
    )

    /** Queda de energia: nasce em ([xf], [yf]) do sprite e desce [len] (frações do sprite). */
    private class Fall(val xf: Float, val yf: Float, val len: Float, val color: Int)

    private val ids = intArrayOf(
        R.drawable.cen_ceu, R.drawable.cen_ceu_jogo, R.drawable.cen_lua, R.drawable.cen_castelo,
        R.drawable.cen_ilha0, R.drawable.cen_ilha1, R.drawable.cen_ilha2, R.drawable.cen_ilha3, R.drawable.cen_ilha4,
        R.drawable.cen_ilha_principal,
        R.drawable.cen_nuvem0, R.drawable.cen_nuvem1, R.drawable.cen_nuvem2, R.drawable.cen_nuvem3,
        R.drawable.cen_nevoa, R.drawable.cen_raios, R.drawable.cen_frente
    )

    /** As pinturas são decodificadas em paralelo, fora da thread principal; o 1º quadro espera por elas. */
    private val loading: List<Future<Bitmap>>
    private var art: Array<Bitmap> = emptyArray()

    private var w = 0f
    private var h = 0f
    /** Unidade do cenário: a largura, limitada em telas baixas para as ilhas não se amontoarem. */
    private var unit = 0f

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bmpPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val dst = RectF()

    private val glowWhite = glow(0xFFFFFF)
    private val glowLilac = glow(0xC9A0FF)
    private val glowCyan = glow(0x8FE0FF)
    private val glowGold = glow(0xFFB450)
    private val cometTail = buildCometTail()
    private val veil = buildVeil()

    private val hazeMid: ColorFilter = PorterDuffColorFilter(0x4A6A48C0, PorterDuff.Mode.SRC_ATOP)
    private val hazeFar: ColorFilter = PorterDuffColorFilter(0x8A6A48C0.toInt(), PorterDuff.Mode.SRC_ATOP)

    private val menuItems = listOf(
        // distante
        Item(Kind.CLOUD, 1, 0.05f, 0.235f, 0.62f, 0.05f, 0.0016f, alpha = 105, haze = 2),
        Item(Kind.ISLAND, 3, 0.36f, 0.385f, 0.13f, 0.08f, phase = 0.5f, alpha = 235, haze = 2),
        Item(Kind.CASTLE, 0, 0.83f, 0.150f, 0.64f, 0.10f, phase = 1.2f),
        Item(Kind.CLOUD, 3, 0.55f, 0.405f, 0.60f, 0.13f, 0.0022f, alpha = 190, haze = 1),
        Item(Kind.ISLAND, 2, 0.25f, 0.47f, 0.17f, 0.18f, phase = 1.1f, haze = 1),
        // intermediário
        Item(Kind.ISLAND, 1, 0.06f, 0.275f, 0.50f, 0.30f, phase = 2.4f),
        Item(Kind.CLOUD, 0, 0.10f, 0.455f, 0.66f, 0.34f, 0.0030f, alpha = 225),
        Item(Kind.CLOUD, 2, 0.78f, 0.500f, 0.74f, 0.38f, 0.0026f, alpha = 225),
        Item(Kind.ISLAND, 0, 0.02f, 0.505f, 0.40f, 0.42f, phase = 4.2f),
        Item(Kind.ISLAND, 4, 0.985f, 0.500f, 0.38f, 0.46f, phase = 5.0f),
        Item(Kind.CLOUD, 1, 0.30f, 0.690f, 0.90f, 0.56f, 0.0040f, alpha = 215)
    )
    private val menuFront = listOf(
        // mesma velocidade e espaçadas por igual: há sempre nuvem passando no pé da torre
        Item(Kind.CLOUD, 2, 0.45f, 0.905f, 1.10f, 1.20f, 0.0050f, alpha = 235),
        Item(Kind.CLOUD, 0, 1.15f, 0.915f, 1.10f, 1.20f, 0.0050f, alpha = 235),
        Item(Kind.CLOUD, 1, 1.85f, 0.930f, 1.10f, 1.20f, 0.0050f, alpha = 235)
    )

    /** Partida: tudo nas laterais e mais apagado, para a torre continuar em destaque. */
    private val gameItems = listOf(
        Item(Kind.CLOUD, 1, 0.00f, 0.17f, 0.60f, 0.04f, 0.0016f, alpha = 70, haze = 2),
        Item(Kind.CASTLE, 0, 0.88f, 0.42f, 0.46f, 0.05f, phase = 1.2f, haze = 1, wrap = false),
        Item(Kind.ISLAND, 1, 0.05f, 0.33f, 0.24f, 0.10f, phase = 0.5f, haze = 1),
        Item(Kind.ISLAND, 3, 0.95f, 0.98f, 0.24f, 0.11f, phase = 3.3f, haze = 1),
        Item(Kind.ISLAND, 2, 0.05f, 1.12f, 0.26f, 0.14f, phase = 2.2f, haze = 1),
        Item(Kind.CLOUD, 3, 0.55f, 0.52f, 0.52f, 0.16f, 0.0024f, alpha = 85, haze = 1),
        Item(Kind.CLOUD, 0, 0.05f, 0.80f, 0.74f, 0.26f, 0.0034f, alpha = 120, haze = 1),
        Item(Kind.CLOUD, 2, 0.70f, 1.14f, 0.70f, 0.30f, 0.0040f, alpha = 120, haze = 1)
    )

    private val falls: Map<Int, List<Fall>> = mapOf(
        0 to listOf(Fall(0.300f, 0.475f, 0.24f, 0)),
        1 to listOf(Fall(0.735f, 0.450f, 0.34f, 1)),
        4 to listOf(Fall(0.300f, 0.470f, 0.32f, 1)),
        CASTLE_FALLS to listOf(Fall(0.360f, 0.655f, 0.20f, 1))
    )

    // janelas do castelo que tremulam (frações do sprite)
    private val windows = floatArrayOf(0.427f, 0.422f, 0.388f, 0.422f, 0.461f, 0.422f, 0.422f, 0.361f, 0.505f, 0.279f, 0.632f, 0.377f, 0.535f, 0.545f)

    private val starX = FloatArray(16); private val starY = FloatArray(16); private val starS = FloatArray(16)
    private val moteX = FloatArray(13); private val moteY = FloatArray(13); private val moteV = FloatArray(13); private val moteP = FloatArray(13)

    init {
        val app = context.applicationContext
        val pool = Executors.newFixedThreadPool(4)
        loading = ids.map { id ->
            pool.submit(Callable {
                val o = BitmapFactory.Options().apply { inScaled = false }
                BitmapFactory.decodeResource(app.resources, id, o).also {
                    it.setHasMipMap(true)   // ilhas distantes são bem reduzidas: sem serrilhado
                    it.prepareToDraw()
                }
            })
        }
        pool.shutdown()
        val r = Random(19)
        for (i in starX.indices) { starX[i] = r.nextFloat(); starY[i] = r.nextFloat() * r.nextFloat() * 0.5f; starS[i] = 0.5f + r.nextFloat() }
        for (i in moteX.indices) { moteX[i] = r.nextFloat(); moteY[i] = r.nextFloat(); moteV[i] = 0.4f + r.nextFloat(); moteP[i] = r.nextFloat() * 6.28f }
    }

    private fun ensure(width: Float, height: Float) {
        if (art.isEmpty()) art = Array(loading.size) { loading[it].get() }
        if (width == w && height == h) return
        w = width
        h = height
        unit = min(w, h * 0.5f)
    }

    /** [gameBlend] 0 = mundo do menu; 1 = céu da partida (mais escuro e calmo). */
    fun draw(
        canvas: Canvas, width: Float, height: Float, time: Long,
        cameraOffset: Float = 0f, gameBlend: Float = 0f
    ) {
        ensure(width, height)
        if (gameBlend < 0.999f) drawWorld(canvas, time, cameraOffset)
        if (gameBlend > 0.001f) drawGameWorld(canvas, time, cameraOffset, gameBlend)
    }

    private fun drawWorld(canvas: Canvas, time: Long, off: Float) {
        drawSky(canvas, art[SKY], 255)
        drawStars(canvas, time, 1f)
        drawMoon(canvas, 0.755f * w, 0.150f * h + off * 0.03f, unit * 0.60f, 255)
        drawComets(canvas, time, 1f)
        for (i in menuItems.indices) {
            drawItem(canvas, menuItems[i], time, off, 1f)
            // névoa e luar entre os planos: é o que separa o castelo das ilhas
            if (i == FAR_COUNT - 1) {
                drawMist(canvas, time, h * 0.36f + off * 0.12f, h * 0.17f, 0.0045f, 120)
                drawMoonRays(canvas, time, 1f)
            }
        }
        drawMist(canvas, time, h * 0.60f + off * 0.5f, h * 0.20f, -0.0060f, 105)
        drawMotes(canvas, time, off, 1f)
    }

    private fun drawGameWorld(canvas: Canvas, time: Long, off: Float, blend: Float) {
        drawSky(canvas, art[GAME_SKY], (blend * 255f).toInt().coerceIn(0, 255))
        // ao subir, o céu fica mais profundo e o mundo fica para trás
        val tint = (off / (h * 12f)).coerceIn(0f, 1f)
        if (tint > 0.01f) {
            paint.color = Color.argb((tint * 110f * blend).toInt(), 6, 5, 28)
            canvas.drawRect(0f, 0f, w, h, paint)
        }
        drawStars(canvas, time, blend)
        drawMoon(canvas, 0.20f * w, 0.265f * h + off * 0.03f, unit * 0.40f, (blend * 190f).toInt())
        if (blend > 0.5f) drawComets(canvas, time, blend * 0.7f)
        for (item in gameItems) drawItem(canvas, item, time, off, blend * (1f - 0.35f * tint))
        drawMist(canvas, time, h * 0.74f + off * 0.10f, h * 0.24f, 0.0045f, (95 * blend).toInt())
        if (blend > 0.5f) drawMotes(canvas, time, off, blend * 0.8f)
    }

    /**
     * Ilha principal do menu, com o centro da relva em ([cx], [grassY]) e largura [size] (fração da
     * unidade do cenário). É o chão do mago na tela inicial e o fundo dos painéis.
     */
    fun drawMainIsland(canvas: Canvas, time: Long, cx: Float, grassY: Float, size: Float) {
        if (art.isEmpty()) return
        val bmp = art[MAIN_ISLAND]
        val bw = unit * size
        val bh = bw * bmp.height / bmp.width
        val bob = sin(time / 1900.0).toFloat() * h * 0.0025f
        blit(canvas, bmp, cx - bw / 2f, grassY - bh * MAIN_GRASS + bob, bw, bh, 255)
    }

    /** Primeiro plano: nuvens, névoa e a vegetação dos cantos (chamar depois da ilha e do mago). */
    fun drawForeground(canvas: Canvas, time: Long, cameraOffset: Float, gameBlend: Float = 0f) {
        if (gameBlend > 0.99f || art.isEmpty()) return
        val scale = 1f - gameBlend
        for (item in menuFront) drawItem(canvas, item, time, cameraOffset, scale)
        drawMist(canvas, time, h * 0.86f + cameraOffset, h * 0.18f, 0.0090f, (130 * scale).toInt())
        val bmp = art[FRONT]
        val bw = w * (1.05f + 0.006f * sin(time / 2600.0).toFloat())   // balanço quase imperceptível
        val bh = bw * bmp.height / bmp.width
        blit(canvas, bmp, (w - bw) / 2f, h - bh * 0.97f + cameraOffset * 1.3f, bw, bh, (255 * scale).toInt())
    }

    // ------------------------------------------------------------------ peças

    private fun blit(canvas: Canvas, bmp: Bitmap, x: Float, y: Float, bw: Float, bh: Float, alpha: Int, filter: ColorFilter? = null) {
        if (alpha <= 0 || x > w || y > h || x + bw < 0f || y + bh < 0f) return
        dst.set(x, y, x + bw, y + bh)
        bmpPaint.alpha = min(alpha, 255)
        bmpPaint.colorFilter = filter
        canvas.drawBitmap(bmp, null, dst, bmpPaint)
        bmpPaint.colorFilter = null
        bmpPaint.alpha = 255
    }

    private fun spot(canvas: Canvas, bmp: Bitmap, x: Float, y: Float, r: Float, alpha: Float) =
        blit(canvas, bmp, x - r, y - r, r * 2f, r * 2f, (alpha * 255f).toInt())

    /** Céu cobrindo a tela inteira, sem deformar. */
    private fun drawSky(canvas: Canvas, bmp: Bitmap, alpha: Int) {
        val k = max(w / bmp.width, h / bmp.height)
        val bw = bmp.width * k
        blit(canvas, bmp, (w - bw) / 2f, 0f, bw, bmp.height * k, alpha)
    }

    /** Poucas estrelas vivas; as demais já estão pintadas no céu. */
    private fun drawStars(canvas: Canvas, time: Long, boost: Float) {
        for (i in starX.indices) {
            val p = 0.5f + 0.5f * sin(time / (900.0 + 60 * i) + i * 1.7).toFloat()
            val x = starX[i] * w
            val y = starY[i] * h
            spot(canvas, glowWhite, x, y, starS[i] * w * 0.0085f, (0.10f + 0.30f * p) * boost)
            spot(canvas, glowWhite, x, y, starS[i] * w * 0.0030f, (0.45f + 0.55f * p) * boost)
        }
    }

    private fun drawMoon(canvas: Canvas, cx: Float, cy: Float, size: Float, alpha: Int) =
        blit(canvas, art[MOON], cx - size / 2f, cy - size / 2f, size, size, alpha)

    private fun drawMoonRays(canvas: Canvas, time: Long, k: Float) {
        val a = 0.72f + 0.28f * sin(time / 5200.0).toFloat()
        blit(canvas, art[RAYS], -w * 0.10f, h * 0.10f, w * 1.15f, h * 0.72f, (185f * a * k).toInt())
    }

    /** Faixa de névoa que emenda em si mesma e anda devagar. */
    private fun drawMist(canvas: Canvas, time: Long, y: Float, mh: Float, speed: Float, alpha: Int) {
        val bw = max(w * 1.5f, mh * 2.4f)
        var x = -mod(time * speed * w / 1000f, bw)
        while (x < w) {
            blit(canvas, art[MIST], x, y, bw + 1f, mh, alpha)
            x += bw
        }
    }

    /** Um cometa por vez, em rotas alternadas pelo alto do céu. */
    private fun drawComets(canvas: Canvas, time: Long, k: Float) {
        val period = 10_500L
        val q = (time % period) / 2600f
        if (q > 1f) return
        val odd = (time / period) % 2L == 1L
        val fade = min(1f, min(q / 0.18f, (1f - q) / 0.35f)).coerceAtLeast(0f) * k
        val x = if (odd) w * (0.62f - 0.62f * q) else w * (0.98f - 0.70f * q)
        val y = if (odd) h * (0.03f + 0.10f * q) else h * (0.015f + 0.085f * q)
        val deg = Math.toDegrees(Math.atan2((if (odd) 0.10 else 0.085) * h, (if (odd) -0.62 else -0.70) * w)).toFloat()
        val len = w * (if (odd) 0.34f else 0.44f)
        canvas.save()
        canvas.translate(x, y)
        canvas.rotate(deg)
        dst.set(-len, -w * 0.011f, 0f, w * 0.011f)
        bmpPaint.alpha = (fade * 235f).toInt()
        canvas.drawBitmap(cometTail, null, dst, bmpPaint)
        bmpPaint.alpha = 255
        canvas.restore()
        spot(canvas, glowLilac, x, y, w * 0.032f, fade * 0.75f)
        spot(canvas, glowWhite, x, y, w * 0.010f, fade)
    }

    /** Centelhas de magia no ar: discretas, sem competir com a torre. */
    private fun drawMotes(canvas: Canvas, time: Long, off: Float, k: Float) {
        for (i in moteX.indices) {
            val y = mod(frac(moteY[i] - time * moteV[i] * 0.000018f) * h + off * 0.6f, h)
            val x = moteX[i] * w + sin(time / 2100.0 + moteP[i]).toFloat() * w * 0.02f
            val a = 0.5f + 0.5f * sin(time / 1100.0 + moteP[i] * 3).toFloat()
            val g = when (i % 3) { 0 -> glowCyan; 1 -> glowLilac; else -> glowWhite }
            spot(canvas, g, x, y, w * 0.011f, 0.32f * a * k)
            spot(canvas, glowWhite, x, y, w * 0.0032f, 0.85f * a * k)
        }
    }

    private fun drawItem(canvas: Canvas, it: Item, time: Long, off: Float, alphaScale: Float) {
        val bmp = when (it.kind) {
            Kind.CASTLE -> art[CASTLE]
            Kind.CLOUD -> art[CLOUD0 + it.sprite]
            Kind.ISLAND -> art[ISLAND0 + it.sprite]
        }
        val cloud = it.kind == Kind.CLOUD
        val bw = it.size * (if (cloud) w else unit)
        val bh = bw * bmp.height / bmp.width
        val bob = if (cloud) 0f else sin(time / 1900.0 + it.phase).toFloat() * h * 0.0045f * (0.4f + it.depth)
        var y = it.yf * h + off * it.depth + bob
        if (it.wrap) y = mod(y + bh, max(h * 1.4f, h + bh)) - bh
        if (y > h || y + bh < 0f) return
        val x = if (cloud) {
            mod(it.xf * w + time * it.speed * w / 1000f + bw * 0.5f, w + bw) - bw
        } else {
            // leve vaivém proporcional à distância: a profundidade aparece até com a câmera parada
            it.xf * w - bw * 0.5f + sin(time / 6500.0).toFloat() * w * 0.014f * it.depth
        }
        if (x > w || x + bw < 0f) return
        val alpha = (it.alpha * alphaScale).toInt().coerceIn(0, 255)
        blit(canvas, bmp, x, y, bw, bh, alpha, when (it.haze) { 0 -> null; 1 -> hazeMid; else -> hazeFar })

        val k = alpha / 255f
        if (it.kind == Kind.CASTLE) {
            for (i in 0 until windows.size / 2) {
                val f = 0.5f + 0.32f * sin(time / 430.0 + i * 2.1).toFloat() + 0.18f * sin(time / 170.0 + i * 4.7).toFloat()
                spot(canvas, glowGold, x + windows[i * 2] * bw, y + windows[i * 2 + 1] * bh, bw * 0.050f, 0.34f * f * k)
            }
        }
        if (it.haze == 0 || it.kind == Kind.CASTLE) {
            falls[if (it.kind == Kind.CASTLE) CASTLE_FALLS else if (cloud) -1 else it.sprite]?.forEach { f -> drawFall(canvas, f, x, y, bw, bh, time, k) }
        }
    }

    /** Fio de energia escorrendo da borda da ilha, com gotas de luz que aceleram e se apagam. */
    private fun drawFall(canvas: Canvas, f: Fall, x: Float, y: Float, bw: Float, bh: Float, time: Long, k: Float) {
        val fx = x + f.xf * bw
        val fy = y + f.yf * bh
        val len = f.len * bh
        val g = if (f.color == 0) glowCyan else glowLilac
        val a = 0.75f + 0.25f * sin(time / 800.0 + f.xf * 9).toFloat()
        val vw = bw * 0.022f
        blit(canvas, veil, fx - vw, fy, vw * 2f, len, (150f * a * k).toInt())
        blit(canvas, veil, fx - vw * 0.3f, fy, vw * 0.6f, len * 0.9f, (220f * a * k).toInt())
        spot(canvas, g, fx, fy + bh * 0.006f, bw * 0.034f, 0.55f * a * k)
        for (i in 0 until 5) {
            val q = frac(time / 2600f + i * 0.2f)
            val e = q * (0.45f + 0.55f * q)
            spot(canvas, g, fx + sin(i * 2.4f + q * 5f) * vw * 0.35f, fy + len * e, bw * 0.013f, sin(q * 3.1416f) * k)
        }
    }

    // ------------------------------------------------------------------ luzes pequenas geradas uma vez

    private fun glow(rgb: Int): Bitmap {
        val n = 64
        val px = IntArray(n * n)
        for (j in 0 until n) for (i in 0 until n) {
            val dx = (i + 0.5f) / n * 2f - 1f
            val dy = (j + 0.5f) / n * 2f - 1f
            val d = 1f - min(1f, kotlin.math.sqrt(dx * dx + dy * dy))
            px[j * n + i] = ((d * d * 255f).toInt() shl 24) or rgb
        }
        return Bitmap.createBitmap(px, n, n, Bitmap.Config.ARGB_8888)
    }

    private fun buildCometTail(): Bitmap {
        val bw = 256
        val bh = 32
        val px = IntArray(bw * bh)
        for (j in 0 until bh) for (i in 0 until bw) {
            val u = (i + 0.5f) / bw
            val v = abs((j + 0.5f) / bh * 2f - 1f)
            val half = 0.10f + 0.80f * u * u
            val a = u * u * exp(-(v / half) * (v / half) * 3f) * (1f - v)
            val m = (u * u).coerceIn(0f, 1f)
            px[j * bw + i] = Color.argb((a * 255f).toInt(), (150 + 95 * m).toInt(), (110 + 125 * m).toInt(), 255)
        }
        return Bitmap.createBitmap(px, bw, bh, Bitmap.Config.ARGB_8888)
    }

    private fun buildVeil(): Bitmap {
        val bw = 24
        val bh = 128
        val px = IntArray(bw * bh)
        for (j in 0 until bh) for (i in 0 until bw) {
            val u = (i + 0.5f) / bw * 2f - 1f
            val v = (j + 0.5f) / bh
            val a = exp(-u * u * 5f) * (1f - abs(u)) * (1f - v) * min(1f, v / 0.05f)
            px[j * bw + i] = Color.argb((a * 255f).toInt(), 205, 185, 255)
        }
        return Bitmap.createBitmap(px, bw, bh, Bitmap.Config.ARGB_8888)
    }

    private fun mod(a: Float, b: Float): Float {
        val r = a % b
        return if (r < 0f) r + b else r
    }

    private fun frac(v: Float): Float = v - floor(v)

    private companion object {
        const val SKY = 0
        const val GAME_SKY = 1
        const val MOON = 2
        const val CASTLE = 3
        const val ISLAND0 = 4
        const val MAIN_ISLAND = 9
        const val CLOUD0 = 10
        const val MIST = 14
        const val RAYS = 15
        const val FRONT = 16
        /** Altura do centro da relva dentro da pintura da ilha principal. */
        const val MAIN_GRASS = 0.235f
        const val CASTLE_FALLS = 100
        /** Quantos itens do menu ficam atrás da névoa e do luar. */
        const val FAR_COUNT = 5
    }
}
