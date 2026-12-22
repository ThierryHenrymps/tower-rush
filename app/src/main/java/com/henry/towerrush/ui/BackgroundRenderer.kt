package com.henry.towerrush.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.ComposePathEffect
import android.graphics.CornerPathEffect
import android.graphics.DiscretePathEffect
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import kotlin.math.floor
import kotlin.math.sin
import kotlin.random.Random

/**
 * Cenário em camadas com paralaxe: céu, estrelas, ilhas flutuantes e nuvens em várias
 * profundidades, partículas e nuvens de primeiro plano. Ilhas e nuvens são sprites
 * gerados uma vez por tamanho de tela; por frame só há drawBitmap/drawCircle.
 */
class BackgroundRenderer {

    private class Item(
        val cloud: Boolean, val sprite: Int,
        val xf: Float, val yf: Float, val size: Float,
        val depth: Float, val speed: Float, val phase: Float, val alpha: Int,
        val castle: Boolean = false
    )

    private var w = 0f
    private var h = 0f

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val beamPath = Path()

    private var skyShader: Shader? = null
    private var glowShader: Shader? = null
    private var beamShader: Shader? = null
    private var gameSkyShader: Shader? = null
    private var gameBeamShader: Shader? = null
    private val gameBeam1 = Path()
    private val gameBeam2 = Path()
    private val bubX = FloatArray(22)
    private val bubY = FloatArray(22)
    private val bubR = FloatArray(22)
    private val bubSpeed = FloatArray(22)
    private val bubPhase = FloatArray(22)
    private var hazeFar: ColorFilter? = null
    private var hazeMid: ColorFilter? = null

    private var islandSprites: Array<Bitmap> = emptyArray()
    private var cloudSprites: Array<Bitmap> = emptyArray()
    private val items = ArrayList<Item>()
    private var heroIsland: Bitmap? = null
    private var castleSprite: Bitmap? = null
    private var foliage: Bitmap? = null
    private var skyline: Bitmap? = null
    private val frontItems = ArrayList<Item>()
    /** Céu da partida: nuvens e ilhinhas só nas laterais, longe da torre. */
    private val gameItems = ArrayList<Item>()
    private var gameGlowShader: Shader? = null

    private val starX = FloatArray(44)
    private val starY = FloatArray(44)
    private val starS = FloatArray(44)
    private val partX = FloatArray(34)
    private val partY = FloatArray(34)
    private val partSpeed = FloatArray(34)
    private val partSize = FloatArray(34)
    private val partPhase = FloatArray(34)
    private val partColors = intArrayOf(0xFFFFFFFF.toInt(), 0xFFE2C9FF.toInt(), 0xFFA8EEFF.toInt())

    init {
        val r = Random(7)
        for (i in starX.indices) {
            starX[i] = r.nextFloat(); starY[i] = r.nextFloat() * 0.65f
            starS[i] = 0.7f + r.nextFloat() * 1.3f
        }
        for (i in bubX.indices) {
            bubX[i] = r.nextFloat(); bubY[i] = r.nextFloat()
            bubR[i] = 0.004f + r.nextFloat() * 0.009f
            bubSpeed[i] = 0.4f + r.nextFloat() * 0.9f
            bubPhase[i] = r.nextFloat() * 6.28f
        }
        for (i in partX.indices) {
            partX[i] = r.nextFloat(); partY[i] = r.nextFloat()
            partSpeed[i] = 0.3f + r.nextFloat() * 0.9f
            partSize[i] = 1.2f + r.nextFloat() * 2.4f
            partPhase[i] = r.nextFloat() * 6.28f
        }
    }

    /**
     * [gameBlend] 0 = mundo roxo do menu; 1 = degradê verde-água da partida (com feixes de luz e bolhas).
     */
    fun draw(
        canvas: Canvas, width: Float, height: Float, time: Long,
        cameraOffset: Float = 0f, gameBlend: Float = 0f
    ) {
        ensure(width, height)
        if (gameBlend < 0.999f) drawPurpleWorld(canvas, time, cameraOffset)
        if (gameBlend > 0.001f) drawGameScene(canvas, time, cameraOffset, gameBlend)
    }

    private fun drawPurpleWorld(canvas: Canvas, time: Long, cameraOffset: Float) {
        paint.shader = skyShader
        canvas.drawRect(0f, 0f, w, h, paint)
        paint.shader = glowShader
        canvas.drawRect(0f, 0f, w, h, paint)
        paint.shader = beamShader
        canvas.drawPath(beamPath, paint)
        paint.shader = null

        // Quanto mais alto a torre sobe, mais escuro e estrelado fica o céu.
        val tint = (cameraOffset / (h * 10f)).coerceIn(0f, 1f)
        if (tint > 0.01f) {
            paint.color = Color.argb((tint * 110f).toInt(), 6, 2, 22)
            canvas.drawRect(0f, 0f, w, h, paint)
        }

        drawStars(canvas, time, 0.6f + 0.4f * tint)
        skyline?.let {
            bitmapPaint.alpha = 255
            canvas.drawBitmap(it, 0f, cameraOffset * 0.05f, bitmapPaint)
        }
        drawComet(canvas, time, cameraOffset)
        for (item in items) drawItem(canvas, item, time, cameraOffset, 1f)
        drawParticles(canvas, time, cameraOffset)
    }

    private fun drawGameScene(canvas: Canvas, time: Long, off: Float, blend: Float) {
        val a255 = (blend * 255f).toInt().coerceIn(0, 255)
        // céu roxo mágico da identidade (mesma família da tela inicial)
        paint.shader = gameSkyShader
        paint.alpha = a255
        canvas.drawRect(0f, 0f, w, h, paint)
        paint.shader = gameGlowShader
        paint.alpha = a255
        canvas.drawRect(0f, 0f, w, h, paint)
        paint.shader = null

        // ao subir, o céu fica mais profundo e mais estrelado
        val tint = (off / (h * 12f)).coerceIn(0f, 1f)
        if (tint > 0.01f) {
            paint.color = Color.argb((tint * 110f * blend).toInt(), 10, 6, 30)
            canvas.drawRect(0f, 0f, w, h, paint)
        }
        drawStars(canvas, time, (0.45f + 0.55f * tint) * blend)
        // nuvens e ilhas ao longe, nas laterais (a torre continua em destaque)
        for (item in gameItems) drawItem(canvas, item, time, off, blend * (1f - 0.4f * tint))
        if (blend > 0.5f) drawParticles(canvas, time, off)
        paint.alpha = 255
    }

    /** Nuvens à frente da torre (chamar depois de desenhar a torre). */
    fun drawForeground(canvas: Canvas, time: Long, cameraOffset: Float, gameBlend: Float = 0f) {
        if (gameBlend > 0.99f) return
        val scale = 1f - gameBlend
        for (item in frontItems) drawItem(canvas, item, time, cameraOffset, scale)
        foliage?.let {
            bitmapPaint.alpha = (255 * scale).toInt()
            canvas.drawBitmap(it, 0f, h - it.height + cameraOffset * 0.3f, bitmapPaint)
            bitmapPaint.alpha = 255
        }
    }

    private val swirlPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val swirlOval = RectF()

    /** Redemoinho de magia roxa em volta do mago: metade de trás ([front]=false) e da frente. */
    fun drawSwirl(canvas: Canvas, cx: Float, cy: Float, rx: Float, time: Long, front: Boolean) {
        val spin = (time % 4000L) / 4000f * 360f
        for (ring in 0 until 2) {
            val ry = rx * (0.26f + 0.06f * ring)
            swirlOval.set(cx - rx * (1f - 0.12f * ring), cy - ry, cx + rx * (1f - 0.12f * ring), cy + ry)
            val start = (spin + ring * 150f) % 360f
            // na elipse, 0..180 é a metade de baixo (frente)
            for ((wd, col) in arrayOf(rx * 0.07f to 0x40B061FF, rx * 0.035f to 0xAAC58BFF.toInt(), rx * 0.012f to 0xFFF6E8FF.toInt())) {
                swirlPaint.strokeWidth = wd
                swirlPaint.color = col
                for (seg in 0 until 2) {
                    val a0 = start + seg * 180f
                    val a = ((a0 % 360f) + 360f) % 360f
                    val isFront = a < 180f
                    if (isFront == front) canvas.drawArc(swirlOval, a, 100f.coerceAtMost(if (front) 180f - a else 360f - a), false, swirlPaint)
                }
            }
        }
    }

    /** Folhagem escura nos cantos de baixo. */
    private fun buildFoliage(sw: Int, sh: Int): Bitmap {
        val bmp = Bitmap.createBitmap(sw, sh, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val w = sw.toFloat(); val h = sh.toFloat()
        val k = w / 941f
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        val ink = inkPaint(k, 4f, 0xFF0E0624.toInt())
        val rnd = Random(77)
        for (side in 0..1) {
            for (i in 0 until 7) {
                val bx = if (side == 0) -20f * k + rnd.nextFloat() * 120f * k else w + 20f * k - rnd.nextFloat() * 120f * k
                val by = h - rnd.nextFloat() * 40f * k
                val len = (130f + rnd.nextFloat() * 120f) * k
                val ang = Math.toRadians((if (side == 0) -95.0 + rnd.nextDouble() * 60.0 else -85.0 - rnd.nextDouble() * 60.0)).toFloat()
                val tx = bx + kotlin.math.cos(ang) * len
                val ty = by + sin(ang) * len
                val nx = -sin(ang) * len * 0.22f
                val ny = kotlin.math.cos(ang) * len * 0.22f
                val leaf = Path().apply {
                    moveTo(bx, by)
                    quadTo((bx + tx) / 2f + nx, (by + ty) / 2f + ny, tx, ty)
                    quadTo((bx + tx) / 2f - nx, (by + ty) / 2f - ny, bx, by)
                    close()
                }
                p.color = if (i % 2 == 0) 0xFF2A1452.toInt() else 0xFF3A1E6A.toInt()
                c.drawPath(leaf, p)
                c.drawPath(leaf, ink)
            }
        }
        return bmp
    }

    /** Ilha grande da tela inicial, onde o mago fica (topo da grama em [topY]). */
    fun drawHeroIsland(canvas: Canvas, cx: Float, topY: Float, width: Float, time: Long) {
        val bmp = heroIsland ?: return
        val k = width / bmp.width
        val bob = sin(time / 1500.0).toFloat() * h * 0.004f
        bitmapPaint.alpha = 255
        canvas.save()
        canvas.translate(cx - width / 2f, topY - bmp.height * 0.38f * k + bob)
        canvas.scale(k, k)
        canvas.drawBitmap(bmp, 0f, 0f, bitmapPaint)
        canvas.restore()
    }

    private val cometPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val cometPath = Path()

    /** Cometa roxo cruzando o céu de tempos em tempos. */
    private fun drawComet(canvas: Canvas, time: Long, off: Float) {
        val period = 9000L
        val ph = (time % period) / period.toFloat()
        if (ph > 0.42f) return
        val q = ph / 0.42f
        val hx = w * (0.02f + 0.5f * q)
        val hy = h * (0.20f - 0.09f * q) + off * 0.05f
        val len = w * 0.32f
        val ang = Math.toRadians(-24.0)
        val tx = hx - (Math.cos(ang) * len).toFloat()
        val ty = hy - (Math.sin(ang) * len).toFloat()
        val fade = (if (q < 0.15f) q / 0.15f else if (q > 0.8f) (1f - q) / 0.2f else 1f).coerceIn(0f, 1f)
        val nx = (Math.sin(ang)).toFloat()
        val ny = (-Math.cos(ang)).toFloat()
        val rad = w * 0.022f
        cometPath.reset()
        cometPath.moveTo(tx, ty)
        cometPath.lineTo(hx + nx * rad, hy + ny * rad)
        cometPath.lineTo(hx - nx * rad, hy - ny * rad)
        cometPath.close()
        cometPaint.shader = LinearGradient(tx, ty, hx, hy, 0x00B061FF, (fade * 230).toInt() shl 24 or 0xC58BFF,
            Shader.TileMode.CLAMP)
        canvas.drawPath(cometPath, cometPaint)
        cometPaint.shader = null
        cometPaint.color = Color.argb((fade * 110).toInt(), 200, 140, 255)
        canvas.drawCircle(hx, hy, rad * 1.9f, cometPaint)
        cometPaint.color = Color.argb((fade * 255).toInt(), 250, 235, 255)
        canvas.drawCircle(hx, hy, rad, cometPaint)
    }

    /** Castelo gótico (fica em cima da ilha da direita). Base no fundo do bitmap. */
    private fun buildCastle(sw: Int): Bitmap {
        val k = sw / 300f
        val bmp = Bitmap.createBitmap(sw, (500f * k).toInt().coerceAtLeast(16), Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        c.translate(-650f * k, -130f * k)
        // castelo
        val base = 620f * k
        val dark = 0xFF2E1660.toInt()
        val mid = 0xFF43207E.toInt()
        val castle = Path()
        fun tower(x: Float, top: Float, tw: Float, roof: Float) {
            val body = Path().apply { addRect(x - tw / 2f, top, x + tw / 2f, base, Path.Direction.CW) }
            castle.op(body, Path.Op.UNION)
            val r = Path().apply {
                moveTo(x - tw * 0.68f, top + 2f * k)
                lineTo(x, top - roof)
                lineTo(x + tw * 0.68f, top + 2f * k)
                close()
            }
            castle.op(r, Path.Op.UNION)
        }
        tower(800f * k, 300f * k, 70f * k, 120f * k)
        tower(730f * k, 380f * k, 48f * k, 80f * k)
        tower(872f * k, 370f * k, 52f * k, 86f * k)
        tower(680f * k, 450f * k, 38f * k, 62f * k)
        tower(920f * k, 440f * k, 40f * k, 64f * k)
        tower(760f * k, 330f * k, 30f * k, 70f * k)
        tower(842f * k, 340f * k, 28f * k, 66f * k)
        castle.op(Path().apply { addRect(660f * k, 470f * k, 941f * k, base, Path.Direction.CW) }, Path.Op.UNION)
        p.color = Color.BLACK
        p.shader = LinearGradient(0f, 180f * k, 0f, base, mid, dark, Shader.TileMode.CLAMP)
        c.drawPath(castle, p)
        p.shader = null
        p.style = Paint.Style.STROKE
        p.strokeWidth = 3f * k
        p.strokeJoin = Paint.Join.ROUND
        p.color = 0xFF1A0B33.toInt()
        c.drawPath(castle, p)
        p.style = Paint.Style.FILL
        // janelas acesas
        p.color = 0xFFFFC85A.toInt()
        val win = floatArrayOf(800f, 360f, 800f, 420f, 730f, 430f, 872f, 420f, 680f, 495f, 920f, 490f, 760f, 520f, 840f, 520f)
        var i = 0
        while (i < win.size) {
            val x = win[i] * k; val y = win[i + 1] * k
            c.drawRoundRect(x - 6f * k, y - 11f * k, x + 6f * k, y + 11f * k, 6f * k, 6f * k, p)
            i += 2
        }
        // portão
        p.color = 0xFFFFB347.toInt()
        c.drawRoundRect(785f * k, 560f * k, 815f * k, base, 15f * k, 15f * k, p)
        return bmp
    }

    /** Lua cheia na direita, desenhada uma vez. */
    private fun buildSkyline(sw: Int, sh: Int): Bitmap {
        val bmp = Bitmap.createBitmap(sw, sh, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val k = sw / 941f
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        // lua
        c.translate(0f, 70f * k)
        val mx = 720f * k; val my = 250f * k; val mr = 135f * k
        p.shader = RadialGradient(mx, my, mr * 2.2f, intArrayOf(0x55D9B5FF, 0x22B07BFF, 0x00B07BFF), floatArrayOf(0f, 0.5f, 1f),
            Shader.TileMode.CLAMP)
        c.drawCircle(mx, my, mr * 2.2f, p)
        p.shader = LinearGradient(mx - mr, my - mr, mx + mr, my + mr, 0xFFEADCFF.toInt(), 0xFFB89AEB.toInt(), Shader.TileMode.CLAMP)
        c.drawCircle(mx, my, mr, p)
        p.shader = null
        p.color = 0x449A72D8
        val rnd = Random(7)
        for (i in 0 until 7) {
            val a = rnd.nextFloat() * 6.28f
            val d = rnd.nextFloat() * mr * 0.7f
            c.drawCircle(mx + kotlin.math.cos(a) * d, my + sin(a) * d, mr * (0.08f + rnd.nextFloat() * 0.12f), p)
        }
        return bmp
    }

    private fun mod(a: Float, b: Float): Float {
        val r = a % b
        return if (r < 0f) r + b else r
    }

    private fun frac(v: Float): Float = v - floor(v)

    private fun drawStars(canvas: Canvas, time: Long, boost: Float) {
        paint.color = Color.WHITE
        for (i in 0 until 30) {
            val pulse = 0.55f + 0.45f * sin(time / 600.0 + i).toFloat()
            val a = ((80f + 175f * pulse) * boost).toInt().coerceIn(0, 255)
            if (starS[i] > 1.7f) {
                Cartoon.sparkle(canvas, starX[i] * w, starY[i] * h, starS[i] * 3.2f, ColorUtils.withAlpha(Color.WHITE, a), 1f, outline = false)
            } else {
                paint.color = Color.WHITE
                paint.alpha = a
                canvas.drawCircle(starX[i] * w, starY[i] * h, starS[i], paint)
            }
        }
        paint.alpha = 255
    }

    private fun drawParticles(canvas: Canvas, time: Long, off: Float) {
        // poucas partículas: o cenário não deve competir com a torre
        for (i in 0 until 14) {
            val y = mod(frac(partY[i] - time * partSpeed[i] * 0.00003f) * h + off * 0.6f, h)
            val x = partX[i] * w + sin(time / 1300.0 + partPhase[i]).toFloat() * w * 0.012f
            val tw = 0.6f + 0.4f * sin(time / 700.0 + partPhase[i]).toFloat()
            val c = partColors[i % partColors.size]
            paint.color = ColorUtils.withAlpha(c, (26f * tw).toInt())
            canvas.drawCircle(x, y, partSize[i] * 3.2f, paint)
            Cartoon.sparkle(canvas, x, y, partSize[i] * 2.4f, ColorUtils.withAlpha(c, (210f * tw).toInt()), 1f, outline = false)
        }
    }

    private fun drawItem(canvas: Canvas, it: Item, time: Long, off: Float, alphaScale: Float) {
        val sprites = if (it.cloud) cloudSprites else islandSprites
        if (sprites.isEmpty()) return
        val bmp = sprites[it.sprite % sprites.size]
        val scale = it.size * w / bmp.width
        val sw = bmp.width * scale
        val sh = bmp.height * scale

        val bob = if (it.cloud) 0f else sin(time / 1500.0 + it.phase).toFloat() * h * 0.006f
        val y0 = it.yf * h + off * it.depth + bob
        val span = h * 1.4f
        val y = mod(y0 + sh, span) - sh
        if (y > h || y + sh < 0f) return

        val x = if (it.cloud) {
            mod(it.xf * w + time * it.speed * w / 1000f, w + sw) - sw
        } else {
            it.xf * w - sw * 0.5f
        }
        if (x > w || x + sw < 0f) return

        bitmapPaint.alpha = (it.alpha * alphaScale).toInt().coerceIn(0, 255)
        bitmapPaint.colorFilter = when {
            it.cloud || it.castle -> null
            it.depth < 0.2f -> hazeFar
            it.depth < 0.4f -> hazeMid
            else -> null
        }
        if (it.castle) castleSprite?.let { cs ->
            // castelo pousado na grama da ilha
            val gy = y + bmp.height * 0.40f * scale
            val cw = sw * 0.78f
            val ck = cw / cs.width
            canvas.save()
            canvas.translate(x + sw * 0.5f - cw * 0.5f, gy - cs.height * ck)
            canvas.scale(ck, ck)
            canvas.drawBitmap(cs, 0f, 0f, bitmapPaint)
            canvas.restore()
        }
        canvas.save()
        canvas.translate(x, y)
        canvas.scale(scale, scale)
        canvas.drawBitmap(bmp, 0f, 0f, bitmapPaint)
        canvas.restore()
        bitmapPaint.colorFilter = null
        bitmapPaint.alpha = 255
    }

    // ---------------------------------------------------------------- construção

    private fun ensure(width: Float, height: Float) {
        if (width == w && height == h && islandSprites.isNotEmpty()) return
        w = width
        h = height

        // paleta da identidade: roxo profundo no alto, roxo/violeta no meio, rosa mágico embaixo
        skyShader = LinearGradient(
            0f, 0f, 0f, h,
            intArrayOf(0xFF170D38.toInt(), 0xFF2A1468.toInt(), 0xFF5424A8.toInt(), 0xFF914CDB.toInt(), 0xFFC864D8.toInt()),
            floatArrayOf(0f, 0.25f, 0.52f, 0.8f, 1f), Shader.TileMode.CLAMP
        )
        // luz mágica atrás da torre
        glowShader = RadialGradient(
            w * 0.5f, h * 0.55f, w * 0.9f,
            intArrayOf(0x66E77CEB, 0x33914CDB, 0x1155BFFF, 0x0055BFFF),
            floatArrayOf(0f, 0.4f, 0.75f, 1f), Shader.TileMode.CLAMP
        )
        beamShader = LinearGradient(
            0f, 0f, w * 0.75f, h,
            intArrayOf(0x24D9B5FF, 0x087F55FF, 0x007F55FF), null, Shader.TileMode.CLAMP
        )
        beamPath.reset()
        beamPath.moveTo(w * 0.05f, 0f); beamPath.lineTo(w * 0.30f, 0f)
        beamPath.lineTo(w * 0.88f, h); beamPath.lineTo(w * 0.62f, h); beamPath.close()

        gameSkyShader = LinearGradient(
            0f, 0f, 0f, h,
            intArrayOf(0xFF170D38.toInt(), 0xFF26125E.toInt(), 0xFF3B1C86.toInt(), 0xFF5A2DA8.toInt(), 0xFF8A4CCB.toInt()),
            floatArrayOf(0f, 0.28f, 0.55f, 0.8f, 1f), Shader.TileMode.CLAMP
        )
        // brilho mágico suave atrás da torre (termina na mesma cor com alfa 0)
        gameGlowShader = LinearGradient(
            0f, h * 0.35f, 0f, h,
            intArrayOf(0x00E77CEB, 0x22E77CEB, 0x40E77CEB), floatArrayOf(0f, 0.6f, 1f), Shader.TileMode.CLAMP
        )
        gameBeamShader = LinearGradient(
            0f, 0f, 0f, h * 0.6f, 0x66FFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP
        )
        gameBeam1.reset()
        gameBeam1.moveTo(w * 0.09f, 0f); gameBeam1.lineTo(w * 0.24f, 0f)
        gameBeam1.lineTo(-w * 0.12f, h * 0.6f); gameBeam1.lineTo(-w * 0.30f, h * 0.6f); gameBeam1.close()
        gameBeam2.reset()
        gameBeam2.moveTo(w * 0.14f, 0f); gameBeam2.lineTo(w * 0.24f, 0f)
        gameBeam2.lineTo(w * 0.42f, h * 0.55f); gameBeam2.lineTo(w * 0.30f, h * 0.55f); gameBeam2.close()

        hazeFar = PorterDuffColorFilter(0x889A6BFF.toInt(), PorterDuff.Mode.SRC_ATOP)
        hazeMid = PorterDuffColorFilter(0x449A6BFF, PorterDuff.Mode.SRC_ATOP)

        for (b in islandSprites) b.recycle()
        for (b in cloudSprites) b.recycle()
        val iw = (w * 0.42f).toInt().coerceAtLeast(64)
        val ih = (w * 0.50f).toInt().coerceAtLeast(64)
        val cw = (w * 0.55f).toInt().coerceAtLeast(64)
        val ch = (w * 0.24f).toInt().coerceAtLeast(32)
        islandSprites = Array(5) { buildIslandSprite(iw, ih, it) }
        heroIsland?.recycle()
        heroIsland = buildIslandSprite((w * 0.62f).toInt().coerceAtLeast(64), (w * 0.74f).toInt().coerceAtLeast(64), 2)
        castleSprite?.recycle()
        castleSprite = buildCastle((w * 0.30f).toInt().coerceAtLeast(32))
        foliage?.recycle()
        foliage = buildFoliage(w.toInt().coerceAtLeast(32), (w * 0.42f).toInt().coerceAtLeast(16))
        skyline?.recycle()
        skyline = buildSkyline(w.toInt().coerceAtLeast(64), (w * 0.7f).toInt().coerceAtLeast(64))
        cloudSprites = Array(3) { buildCloudSprite(cw, ch, it) }

        items.clear()
        // sprite, xf, yf(topo), tamanho (fração da largura), profundidade, vel., fase, alpha
        // fundo: nuvens e ilhas pequenas na névoa
        items.add(Item(true, 0, 0.10f, 0.20f, 0.50f, 0.06f, 0.004f, 0f, 90))
        items.add(Item(false, 3, 0.30f, 0.45f, 0.09f, 0.10f, 0f, 0.5f, 210))
        items.add(Item(false, 1, 0.74f, 0.41f, 0.08f, 0.12f, 0f, 1.7f, 210))
        items.add(Item(true, 1, 0.86f, 0.36f, 0.42f, 0.14f, 0.006f, 0f, 110))
        // meio: ilhas grandes nas laterais, longe do logo e da torre
        items.add(Item(false, 1, 0.08f, 0.31f, 0.40f, 0.30f, 0f, 2.4f, 255))
        items.add(Item(false, 2, 0.86f, 0.30f, 0.40f, 0.33f, 0f, 3.1f, 255, castle = true))
        items.add(Item(false, 2, 0.30f, 0.43f, 0.16f, 0.2f, 0f, 1.1f, 235))
        items.add(Item(true, 2, 0.14f, 0.55f, 0.46f, 0.36f, 0.007f, 0f, 150))
        // frente: ilhas menores mais baixas
        items.add(Item(false, 0, 0.07f, 0.58f, 0.30f, 0.46f, 0f, 4.2f, 255))
        items.add(Item(false, 4, 0.92f, 0.55f, 0.30f, 0.52f, 0f, 5.0f, 255))
        items.add(Item(true, 0, 0.90f, 0.66f, 0.48f, 0.47f, 0.009f, 0f, 165))
        items.add(Item(true, 1, 0.08f, 0.82f, 0.55f, 0.56f, 0.007f, 0f, 185))
        items.add(Item(true, 2, 0.02f, 0.44f, 0.62f, 0.40f, 0.004f, 0f, 235))
        items.add(Item(true, 0, 0.70f, 0.47f, 0.62f, 0.42f, 0.003f, 0f, 235))
        items.add(Item(true, 1, 0.80f, 0.70f, 0.70f, 0.50f, 0.004f, 0f, 240))
        items.sortBy { it.depth }

        gameItems.clear()
        gameItems.add(Item(true, 0, 0.00f, 0.12f, 0.46f, 0.05f, 0.004f, 0f, 70))
        gameItems.add(Item(true, 1, 0.55f, 0.42f, 0.40f, 0.07f, 0.005f, 0f, 60))
        gameItems.add(Item(false, 3, 0.07f, 0.30f, 0.15f, 0.10f, 0f, 0.5f, 190))
        gameItems.add(Item(false, 1, 0.94f, 0.62f, 0.14f, 0.12f, 0f, 1.7f, 190))
        gameItems.add(Item(false, 4, 0.05f, 0.98f, 0.16f, 0.14f, 0f, 2.2f, 190))
        gameItems.add(Item(false, 0, 0.93f, 1.26f, 0.13f, 0.11f, 0f, 3.3f, 190))
        gameItems.add(Item(true, 2, 0.20f, 0.78f, 0.55f, 0.26f, 0.006f, 0f, 95))
        gameItems.add(Item(true, 0, 0.75f, 1.12f, 0.50f, 0.30f, 0.007f, 0f, 105))
        gameItems.sortBy { it.depth }

        frontItems.clear()
        frontItems.add(Item(true, 2, 0.85f, 0.93f, 0.70f, 1.05f, 0.012f, 0f, 225))
        frontItems.add(Item(true, 0, 0.05f, 0.98f, 0.80f, 1.15f, 0.009f, 0f, 235))
        frontItems.add(Item(true, 1, 0.55f, 1.02f, 0.90f, 1.25f, 0.010f, 0f, 215))
    }

    // ---------------------------------------------------------------- sprites desenhados à mão

    private fun inkPaint(k: Float, width: Float, color: Int = INK) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeJoin = Paint.Join.ROUND
        strokeCap = Paint.Cap.ROUND
        strokeWidth = width * k
        this.color = color
        pathEffect = ComposePathEffect(CornerPathEffect(3f * k), DiscretePathEffect(9f * k, 1.1f * k))
    }

    private fun shape(c: Canvas, path: Path, top: Int, bottom: Int, y0: Float, y1: Float, k: Float, inkW: Float = 3.2f) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.shader = LinearGradient(0f, y0, 0f, y1, top, bottom, Shader.TileMode.CLAMP)
        c.drawPath(path, p)
        c.drawPath(path, inkPaint(k, inkW))
    }

    /**
     * Ilha flutuante ilustrada: rocha em camadas com bico irregular, grama escorrendo pela
     * borda, raízes penduradas e um tema próprio por variante (árvores, pinheiros, cristais,
     * cogumelos, ruínas).
     */
    private fun buildIslandSprite(sw: Int, sh: Int, variant: Int): Bitmap {
        val bmp = Bitmap.createBitmap(sw, sh, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val w = sw.toFloat()
        val h = sh.toFloat()
        val k = w / 400f
        val rnd = Random(40 + variant)
        val gy = h * 0.38f
        val tip = 0.42f + rnd.nextFloat() * 0.16f

        // rocha
        val rock = Path().apply {
            moveTo(w * 0.05f, gy)
            lineTo(w * 0.95f, gy)
            quadTo(w * 0.97f, gy + h * 0.08f, w * 0.86f, gy + h * 0.14f)
            quadTo(w * 0.84f, gy + h * 0.22f, w * 0.72f, gy + h * 0.27f)
            quadTo(w * (tip + 0.16f), gy + h * 0.38f, w * (tip + 0.06f), gy + h * 0.44f)
            lineTo(w * tip, h * 0.985f)
            lineTo(w * (tip - 0.07f), gy + h * 0.42f)
            quadTo(w * 0.30f, gy + h * 0.34f, w * 0.26f, gy + h * 0.25f)
            quadTo(w * 0.14f, gy + h * 0.2f, w * 0.12f, gy + h * 0.12f)
            quadTo(w * 0.02f, gy + h * 0.08f, w * 0.05f, gy)
            close()
        }
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.shader = LinearGradient(0f, gy, 0f, h, intArrayOf(0xFFC17BD6.toInt(), 0xFF7A4BB8.toInt(), 0xFF3A2580.toInt()),
            floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP)
        c.drawPath(rock, p)
        p.shader = null
        c.save()
        c.clipPath(rock)
        // camadas da rocha
        p.style = Paint.Style.STROKE
        p.strokeWidth = 2.4f * k
        p.color = 0x552A1060
        for (i in 1..3) {
            val y = gy + h * 0.09f * i
            val band = Path().apply {
                moveTo(0f, y)
                quadTo(w * 0.3f, y + h * 0.025f * (if (i % 2 == 0) 1 else -1), w * 0.55f, y)
                quadTo(w * 0.8f, y - h * 0.02f, w, y + h * 0.01f)
            }
            c.drawPath(band, inkPaint(k, 2.2f, 0x772A1060))
        }
        p.style = Paint.Style.FILL
        // sombra do lado direito e luz do lado esquerdo
        p.color = 0x44200850
        c.drawRect(w * (tip + 0.05f), gy, w, h, p)
        p.color = 0x30FFE6FF
        c.drawRect(0f, gy, w * 0.24f, h, p)
        c.restore()
        c.drawPath(rock, inkPaint(k, 3.6f))

        // raízes e cipós pendurados
        val vine = inkPaint(k, 2.4f, 0xFF2E5E36.toInt())
        for (i in 0 until 3) {
            val x = w * (0.2f + 0.25f * i + rnd.nextFloat() * 0.08f)
            val len = h * (0.08f + rnd.nextFloat() * 0.1f)
            val v = Path().apply { moveTo(x, gy + h * 0.06f); quadTo(x + w * 0.03f, gy + h * 0.06f + len * 0.5f, x - w * 0.01f, gy + h * 0.06f + len) }
            c.drawPath(v, vine)
            p.color = 0xFF5BB85A.toInt()
            c.drawCircle(x - w * 0.01f, gy + h * 0.06f + len, 4f * k, p)
        }

        // grama escorrendo pela borda
        val grass = Path().apply {
            moveTo(w * 0.02f, gy + h * 0.01f)
            cubicTo(w * 0.1f, gy - h * 0.07f, w * 0.9f, gy - h * 0.07f, w * 0.98f, gy + h * 0.01f)
            val drips = 7
            for (i in drips downTo 1) {
                val x0 = w * (0.02f + 0.96f * i / drips)
                val x1 = w * (0.02f + 0.96f * (i - 1) / drips)
                val dd = h * (0.03f + rnd.nextFloat() * 0.04f)
                quadTo((x0 + x1) / 2f, gy + dd + h * 0.03f, x1, gy + h * 0.015f)
            }
            close()
        }
        shape(c, grass, 0xFFA6EB6E.toInt(), 0xFF3E9A4C.toInt(), gy - h * 0.06f, gy + h * 0.07f, k, 3.4f)
        p.color = 0x55FFFFFF
        c.drawOval(RectF(w * 0.18f, gy - h * 0.045f, w * 0.6f, gy - h * 0.02f), p)
        // tufos
        val tuft = inkPaint(k, 2f, 0xFF2E7A3A.toInt())
        for (i in 0 until 6) {
            val x = w * (0.12f + rnd.nextFloat() * 0.76f)
            val y = gy - h * 0.01f + rnd.nextFloat() * h * 0.02f
            c.drawLine(x, y, x - 4f * k, y - 10f * k, tuft)
            c.drawLine(x, y, x + 1f * k, y - 13f * k, tuft)
            c.drawLine(x, y, x + 6f * k, y - 9f * k, tuft)
        }

        val base = gy - h * 0.035f
        when (variant) {
            0 -> { tree(c, w * 0.30f, base, 1.15f, k); bush(c, w * 0.56f, base, 0.9f, k, 0xFF6FCB5A.toInt()); tree(c, w * 0.74f, base, 0.85f, k); rockBit(c, w * 0.48f, base, k) }
            1 -> { pine(c, w * 0.32f, base, 1.2f, k); pine(c, w * 0.52f, base, 0.85f, k); rockBit(c, w * 0.72f, base, k); bush(c, w * 0.8f, base, 0.7f, k, 0xFF5DB85A.toInt()) }
            2 -> { crystal(c, w * 0.40f, base, 1.2f, k, 0xFFB98CFF.toInt()); crystal(c, w * 0.54f, base, 0.8f, k, 0xFF7FD8FF.toInt()); crystal(c, w * 0.30f, base, 0.6f, k, 0xFFFF9CEB.toInt()); bush(c, w * 0.74f, base, 0.8f, k, 0xFF6FCB5A.toInt()) }
            3 -> { mushroom(c, w * 0.38f, base, 1.2f, k); mushroom(c, w * 0.56f, base, 0.7f, k); flowers(c, w * 0.7f, base, k, rnd); bush(c, w * 0.22f, base, 0.7f, k, 0xFF7AD46A.toInt()) }
            else -> { pillar(c, w * 0.34f, base, k); tree(c, w * 0.64f, base, 1.0f, k); flowers(c, w * 0.48f, base, k, rnd) }
        }
        return bmp
    }

    private fun tree(c: Canvas, x: Float, base: Float, s: Float, k: Float) {
        val tw = 9f * k * s
        val trunk = Path().apply {
            moveTo(x - tw, base); quadTo(x - tw * 0.4f, base - 40f * k * s, x - tw * 0.6f, base - 62f * k * s)
            lineTo(x + tw * 0.6f, base - 62f * k * s); quadTo(x + tw * 0.4f, base - 40f * k * s, x + tw, base); close()
        }
        shape(c, trunk, 0xFF9B6A45.toInt(), 0xFF6A4128.toInt(), base - 62f * k * s, base, k, 2.6f)
        val crown = Path()
        val cy = base - 88f * k * s
        crown.addCircle(x, cy - 14f * k * s, 30f * k * s, Path.Direction.CW)
        crown.op(Path().apply { addCircle(x - 26f * k * s, cy + 8f * k * s, 24f * k * s, Path.Direction.CW) }, Path.Op.UNION)
        crown.op(Path().apply { addCircle(x + 27f * k * s, cy + 6f * k * s, 25f * k * s, Path.Direction.CW) }, Path.Op.UNION)
        shape(c, crown, 0xFF8EE06A.toInt(), 0xFF2F8A45.toInt(), cy - 44f * k * s, cy + 32f * k * s, k, 3f)
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x66FFFFFF }
        c.drawCircle(x - 10f * k * s, cy - 26f * k * s, 8f * k * s, p)
    }

    private fun pine(c: Canvas, x: Float, base: Float, s: Float, k: Float) {
        val trunk = Path().apply { addRect(x - 5f * k * s, base - 20f * k * s, x + 5f * k * s, base, Path.Direction.CW) }
        shape(c, trunk, 0xFF8A5A3A.toInt(), 0xFF5A3420.toInt(), base - 20f * k * s, base, k, 2.4f)
        for (i in 0 until 3) {
            val y0 = base - 16f * k * s - i * 28f * k * s
            val wd = (34f - i * 8f) * k * s
            val tri = Path().apply {
                moveTo(x - wd, y0); quadTo(x, y0 + 7f * k * s, x + wd, y0)
                lineTo(x + 2f * k, y0 - 46f * k * s); close()
            }
            shape(c, tri, 0xFF4FB86A.toInt(), 0xFF1F6A44.toInt(), y0 - 46f * k * s, y0, k, 2.8f)
        }
    }

    private fun bush(c: Canvas, x: Float, base: Float, s: Float, k: Float, col: Int) {
        val b = Path()
        b.addCircle(x - 14f * k * s, base - 12f * k * s, 15f * k * s, Path.Direction.CW)
        b.op(Path().apply { addCircle(x + 4f * k * s, base - 20f * k * s, 18f * k * s, Path.Direction.CW) }, Path.Op.UNION)
        b.op(Path().apply { addCircle(x + 20f * k * s, base - 10f * k * s, 13f * k * s, Path.Direction.CW) }, Path.Op.UNION)
        b.op(Path().apply { addRect(x - 30f * k * s, base - 10f * k * s, x + 34f * k * s, base, Path.Direction.CW) }, Path.Op.UNION)
        shape(c, b, Cartoon.lighter(col, 0.2f), Cartoon.darker(col, 0.3f), base - 38f * k * s, base, k, 2.8f)
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFF7FB5.toInt() }
        c.drawCircle(x - 6f * k * s, base - 22f * k * s, 3.2f * k, p)
        c.drawCircle(x + 14f * k * s, base - 16f * k * s, 3.2f * k, p)
    }

    private fun rockBit(c: Canvas, x: Float, base: Float, k: Float) {
        val r = Path().apply {
            moveTo(x - 16f * k, base); lineTo(x - 12f * k, base - 12f * k); lineTo(x - 2f * k, base - 18f * k)
            lineTo(x + 12f * k, base - 12f * k); lineTo(x + 16f * k, base); close()
        }
        shape(c, r, 0xFFC9B8E8.toInt(), 0xFF7E6AAE.toInt(), base - 18f * k, base, k, 2.6f)
    }

    private fun crystal(c: Canvas, x: Float, base: Float, s: Float, k: Float, col: Int) {
        val glow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(x, base - 30f * k * s, 50f * k * s, Cartoon.withAlpha(col, 110), Cartoon.withAlpha(col, 0), Shader.TileMode.CLAMP)
        }
        c.drawCircle(x, base - 30f * k * s, 50f * k * s, glow)
        val cr = Path().apply {
            moveTo(x - 12f * k * s, base); lineTo(x - 14f * k * s, base - 40f * k * s); lineTo(x, base - 66f * k * s)
            lineTo(x + 14f * k * s, base - 40f * k * s); lineTo(x + 12f * k * s, base); close()
        }
        shape(c, cr, Cartoon.lighter(col, 0.45f), Cartoon.darker(col, 0.2f), base - 66f * k * s, base, k, 2.8f)
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x99FFFFFF.toInt() }
        c.drawPath(Path().apply {
            moveTo(x - 8f * k * s, base - 8f * k * s); lineTo(x - 9f * k * s, base - 38f * k * s); lineTo(x - 2f * k * s, base - 52f * k * s); lineTo(x - 3f * k * s, base - 10f * k * s); close()
        }, p)
    }

    private fun mushroom(c: Canvas, x: Float, base: Float, s: Float, k: Float) {
        val stem = Path().apply {
            moveTo(x - 9f * k * s, base); quadTo(x - 6f * k * s, base - 20f * k * s, x - 8f * k * s, base - 32f * k * s)
            lineTo(x + 8f * k * s, base - 32f * k * s); quadTo(x + 6f * k * s, base - 20f * k * s, x + 9f * k * s, base); close()
        }
        shape(c, stem, 0xFFFFF4E0.toInt(), 0xFFE0C9A8.toInt(), base - 32f * k * s, base, k, 2.6f)
        val cap = Path().apply {
            moveTo(x - 30f * k * s, base - 28f * k * s)
            cubicTo(x - 30f * k * s, base - 66f * k * s, x + 30f * k * s, base - 66f * k * s, x + 30f * k * s, base - 28f * k * s)
            quadTo(x, base - 22f * k * s, x - 30f * k * s, base - 28f * k * s); close()
        }
        shape(c, cap, 0xFFFF7A8A.toInt(), 0xFFC22E5A.toInt(), base - 58f * k * s, base - 24f * k * s, k, 3f)
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFF4E8.toInt() }
        c.drawCircle(x - 12f * k * s, base - 42f * k * s, 5f * k * s, p)
        c.drawCircle(x + 10f * k * s, base - 48f * k * s, 4f * k * s, p)
        c.drawCircle(x + 18f * k * s, base - 34f * k * s, 3f * k * s, p)
    }

    private fun flowers(c: Canvas, x: Float, base: Float, k: Float, rnd: Random) {
        val cols = intArrayOf(0xFFFFE27A.toInt(), 0xFFFF9CEB.toInt(), 0xFF8FD8FF.toInt())
        val stem = inkPaint(k, 1.8f, 0xFF2E7A3A.toInt())
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        for (i in 0 until 4) {
            val fx = x + (i - 1.5f) * 12f * k
            val fy = base - (14f + rnd.nextFloat() * 10f) * k
            c.drawLine(fx, base, fx, fy, stem)
            p.color = cols[i % cols.size]
            c.drawCircle(fx, fy, 5f * k, p)
            p.color = 0xFFFFFFFF.toInt()
            c.drawCircle(fx, fy, 1.8f * k, p)
        }
    }

    private fun pillar(c: Canvas, x: Float, base: Float, k: Float) {
        val col = Path().apply {
            moveTo(x - 14f * k, base); lineTo(x - 12f * k, base - 62f * k); lineTo(x - 6f * k, base - 70f * k)
            lineTo(x + 2f * k, base - 64f * k); lineTo(x + 12f * k, base - 72f * k); lineTo(x + 13f * k, base); close()
        }
        shape(c, col, 0xFFEDE3FF.toInt(), 0xFFA594CC.toInt(), base - 72f * k, base, k, 2.8f)
        val ln = inkPaint(k, 1.6f, 0x882A1060.toInt())
        c.drawLine(x - 4f * k, base - 4f * k, x - 4f * k, base - 58f * k, ln)
        c.drawLine(x + 5f * k, base - 4f * k, x + 5f * k, base - 58f * k, ln)
        val vine = inkPaint(k, 2.2f, 0xFF3E9A4C.toInt())
        c.drawPath(Path().apply { moveTo(x - 13f * k, base - 50f * k); quadTo(x, base - 36f * k, x + 12f * k, base - 20f * k) }, vine)
    }

    /** Nuvem cartoon: bolotas unidas, topo claro, base lilás e contorno suave desenhado à mão. */
    private fun buildCloudSprite(sw: Int, sh: Int, variant: Int): Bitmap {
        val bmp = Bitmap.createBitmap(sw, sh, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val rnd = Random(100 + variant)
        val w = sw.toFloat()
        val h = sh.toFloat()
        val k = w / 500f
        val cloud = Path()
        val n = 7 + variant
        for (i in 0 until n) {
            val t = i / (n - 1f)
            val cx = w * (0.14f + 0.72f * t)
            val r = h * (0.2f + 0.16f * sin(t * 3.14f) + rnd.nextFloat() * 0.06f)
            val cy = h * 0.7f - r * 0.6f
            cloud.op(Path().apply { addCircle(cx, cy, r, Path.Direction.CW) }, Path.Op.UNION)
        }
        cloud.op(Path().apply { addRoundRect(RectF(w * 0.06f, h * 0.5f, w * 0.94f, h * 0.84f), h * 0.17f, h * 0.17f, Path.Direction.CW) }, Path.Op.UNION)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.shader = LinearGradient(0f, h * 0.1f, 0f, h * 0.84f, 0xFFF1E2FF.toInt(), 0xFFC9A3F5.toInt(), Shader.TileMode.CLAMP)
        c.drawPath(cloud, p)
        p.shader = null
        c.save()
        c.clipPath(cloud)
        // sombra recortada: a própria nuvem deslocada, em lilás escuro
        val shadow = Path(cloud).apply { offset(-w * 0.03f, -h * 0.12f) }
        val sh = Path(cloud).apply { op(shadow, Path.Op.DIFFERENCE) }
        p.color = 0xFF9E74E0.toInt()
        c.drawPath(sh, p)
        p.color = 0x55E77CEB
        c.drawOval(RectF(w * 0.0f, h * 0.72f, w * 1f, h * 1.1f), p)
        c.restore()
        c.drawPath(cloud, inkPaint(k, 3.8f, 0xFF4E2C96.toInt()))
        p.color = 0xCCFFFFFF.toInt()
        c.drawOval(RectF(w * 0.28f, h * 0.24f, w * 0.40f, h * 0.31f), p)
        c.drawOval(RectF(w * 0.58f, h * 0.30f, w * 0.65f, h * 0.35f), p)
        return bmp
    }

    private companion object {
        const val INK = 0xFF1A0B33.toInt()
    }
}
