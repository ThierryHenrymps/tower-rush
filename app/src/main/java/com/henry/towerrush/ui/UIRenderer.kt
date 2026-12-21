package com.henry.towerrush.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.os.SystemClock
import com.henry.towerrush.data.BotRankingManager
import com.henry.towerrush.entities.WizardSkin
import com.henry.towerrush.powerups.PowerUpType
import com.henry.towerrush.store.StoreManager
import com.henry.towerrush.store.Theme
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

class UIRenderer(private val storeManager: StoreManager) {

    private val blackFace: Typeface = Typeface.create("sans-serif-black", Typeface.NORMAL)
    private val boldFace: Typeface = Typeface.create("sans-serif", Typeface.BOLD)
    private val mediumFace: Typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)

    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textAlign = Paint.Align.CENTER
        typeface = boldFace
    }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val rect = RectF()
    private val rect2 = RectF()
    private val path = Path()

    val storeButtonBounds = RectF()
    val settingsButtonBounds = RectF()
    val wizardSkinButtonBounds = RectF()
    val botRankingButtonBounds = RectF()
    val versusButtonBounds = RectF()
    val passButtonBounds = RectF()
    val botRankingCloseBounds = RectF()
    val settingsCloseBounds = RectF()
    val volumeSliderBounds = RectF()
    val reviveButtonBounds = RectF()
    val sfxSliderBounds = RectF()
    val sfxToggleBounds = RectF()
    val powerUpCardBounds = mutableListOf<Pair<RectF, PowerUpType>>()
    val storeCardBounds = mutableListOf<Pair<RectF, Theme>>()
    val storeCloseBounds = RectF()
    val storeWizardsBounds = RectF()
    private val storeRects = Array(16) { RectF() }

    // Quanto a tela se estende além da área de conteúdo (para fundos em tela cheia).
    private var bleedL = 0f
    private var bleedT = 0f
    private var bleedR = 0f
    private var bleedB = 0f

    fun setBleed(left: Float, top: Float, right: Float, bottom: Float) {
        bleedL = left; bleedT = top; bleedR = right; bleedB = bottom
    }

    /** Preenche a tela inteira (inclusive notch/barras), não só a área segura. */
    private fun drawFullScreen(canvas: Canvas, width: Float, height: Float, paint: Paint) {
        canvas.drawRect(-bleedL, -bleedT, width + bleedR, height + bleedB, paint)
    }

    private companion object {
        /** Linha com os botões Loja e Duelo 1v1. */
        const val BUTTON_ROW_Y = 0.86f
        const val GO_BLOCK_H = 1130f
    }

    private var logo: Bitmap? = null
    private var logoU = 0f
    private var glowShader: Shader? = null
    private var glowShaderW = 0f

    // ------------------------------------------------------------------ tela inicial

    /** Botão grande de jogar (tocar fora dos outros botões também começa a partida). */
    val playButtonBounds = RectF()
    private var pressedRect: RectF? = null
    private var pressedAt = 0L

    /** Marca [b] como pressionado (o botão afunda e volta). */
    fun press(b: RectF) {
        pressedRect = b
        pressedAt = SystemClock.uptimeMillis()
    }

    private fun pressOf(b: RectF): Float {
        if (pressedRect !== b) return 0f
        val t = (SystemClock.uptimeMillis() - pressedAt) / 1000f
        return if (t < 0.1f) 1f else (1f - (t - 0.1f) / 0.18f).coerceIn(0f, 1f)
    }

    fun drawStartScreen(
        canvas: Canvas, width: Float, height: Float,
        pulseAlpha: Int, highScore: Int, time: Long, skin: WizardSkin,
        passLevel: Int = 0, passAlert: Boolean = false
    ) {
        val u = width / 941f
        val t = time / 1000f
        ensureLogo(u)

        // Recorde
        rect.set(26f * u, 36f * u, 300f * u, 136f * u)
        Cartoon.gemButton(canvas, rect, u, 0xFF4A2296.toInt(), 0xFF2A1160.toInt(), diamonds = false, cutK = 0.22f)
        Cartoon.crown(canvas, 92f * u, 58f * u, 80f * u, 58f * u, u)
        Cartoon.label(canvas, "Recorde", 212f * u, 80f * u, 25f * u, u, Color.WHITE, face = Cartoon.bold, outline = 0.18f)
        Cartoon.label(canvas, highScore.toString(), 212f * u, 124f * u, 42f * u, u, Color.WHITE, face = Cartoon.black, outline = 0.2f)

        // Passe, magos e configurações
        rect.set(556f * u, 36f * u, 662f * u, 136f * u)
        passButtonBounds.set(rect)
        squareButton(canvas, rect, u)
        drawPassIcon(canvas, rect, u, t, passLevel, passAlert)

        rect.set(680f * u, 36f * u, 786f * u, 136f * u)
        wizardSkinButtonBounds.set(rect)
        squareButton(canvas, rect, u)
        val sink = pressOf(wizardSkinButtonBounds) * 5f * u
        Cartoon.hat(canvas, rect.centerX(), rect.centerY() + 26f * u + sink, u, skin.main, skin.dark, skin.trim,
            sin(t * 2f) * 3f * u)

        rect.set(804f * u, 36f * u, 910f * u, 136f * u)
        settingsButtonBounds.set(rect)
        squareButton(canvas, rect, u)
        val gy = rect.centerY() + pressOf(settingsButtonBounds) * 5f * u
        canvas.save()
        canvas.rotate(t * 12f, rect.centerX(), gy)
        Cartoon.gear(canvas, rect.centerX(), gy, 32f * u, u)
        canvas.restore()

        // Logo
        val bob = sin(time / 900.0).toFloat() * 6f * u
        logo?.let { canvas.drawBitmap(it, (width - it.width) / 2f, 150f * u + bob, bitmapPaint) }

        // CLIQUE PARA JOGAR: faixa escura com moldura de joia (tocar em qualquer lugar também joga)
        val pcy = height * 0.752f
        playButtonBounds.set(width / 2f - 300f * u, pcy - 52f * u, width / 2f + 300f * u, pcy + 52f * u)
        val pp = pressOf(playButtonBounds)
        Cartoon.gemButton(canvas, playButtonBounds, u, 0xFF3A1A78.toInt(), 0xFF1E0C46.toInt(), pp, 0xFFB98CFF.toInt(), cutK = 0.5f)
        val glow = 0.75f + 0.25f * sin(t * 3.2f)
        Cartoon.label(canvas, "CLIQUE PARA JOGAR", width / 2f, pcy + 17f * u + pp * 5f * u, 50f * u, u,
            Cartoon.mix(0xFFE8D8FF.toInt(), Color.WHITE, glow), face = Cartoon.black, outline = 0.16f)

        drawStoreButton(canvas, width, height, u)
        drawBotRankingButton(canvas, width, height, u)
        drawVersusButton(canvas, width, height, u, time)
    }

    private fun squareButton(canvas: Canvas, r: RectF, u: Float) {
        Cartoon.gemButton(canvas, r, u, 0xFF6A35C8.toInt(), 0xFF3A1888.toInt(), pressOf(r), diamonds = false, cutK = 0.24f)
    }

    private fun drawPassIcon(canvas: Canvas, r: RectF, u: Float, t: Float, level: Int, alert: Boolean) {
        val dy = pressOf(r) * 5f * u
        val cx = r.centerX()
        val cy = r.centerY() - 12f * u + dy
        Cartoon.starIcon(canvas, cx, cy, 30f * u * (1f + 0.05f * sin(t * 3f)), u, 0xFFFFF08A.toInt(), 0xFFFF7FCF.toInt())
        textPaint.textAlign = Paint.Align.CENTER
        textPaint.typeface = blackFace
        textPaint.textSize = 19f * u
        textPaint.color = 0xFF5A1A6A.toInt()
        canvas.drawText(level.toString(), cx, cy + 7f * u, textPaint)
        Cartoon.label(canvas, "PASSE", cx, r.bottom - 14f * u + dy, 20f * u, u, face = Cartoon.black, outline = 0.2f)
        if (alert) {
            val bx = r.right - 8f * u
            val by = r.top + 8f * u
            val rad = 14f * u * (1f + 0.15f * sin(t * 6f))
            path.reset()
            path.addCircle(bx, by, rad, Path.Direction.CW)
            fillPaint.shader = null
            fillPaint.color = 0xFFFF3D6E.toInt()
            canvas.drawPath(path, fillPaint)
            Cartoon.ink(canvas, path, u, 3.5f)
            Cartoon.label(canvas, "!", bx, by + 7f * u, 20f * u, u, outline = 0.1f)
        }
    }

    /** Entrada do modo 1v1 (Duelo de Magos). */
    private fun drawVersusButton(canvas: Canvas, width: Float, height: Float, u: Float, time: Long) {
        val cy = height * BUTTON_ROW_Y
        versusButtonBounds.set(width / 2f + 14f * u, cy - 62f * u, width / 2f + 440f * u, cy + 62f * u)
        val pp = pressOf(versusButtonBounds)
        Cartoon.gemButton(canvas, versusButtonBounds, u, 0xFF9B4DFF.toInt(), 0xFF5418C8.toInt(), pp)
        val dy = pp * 5f * u
        Cartoon.swords(canvas, versusButtonBounds.left + 90f * u, cy - 2f * u + dy, 70f * u, u)
        Cartoon.label(canvas, "DUELO 1v1", versusButtonBounds.centerX() + 40f * u, cy + 15f * u + dy, 44f * u, u)
    }

    private fun drawBotRankingButton(canvas: Canvas, width: Float, height: Float, u: Float) {
        val cy = height * 0.94f
        botRankingButtonBounds.set(width / 2f - 250f * u, cy - 44f * u, width / 2f + 250f * u, cy + 44f * u)
        val pp = pressOf(botRankingButtonBounds)
        Cartoon.gemButton(canvas, botRankingButtonBounds, u, 0xFF4A2296.toInt(), 0xFF2A1160.toInt(), pp, cutK = 0.5f)
        val dy = pp * 5f * u
        Cartoon.trophy(canvas, botRankingButtonBounds.left + 76f * u, cy - 2f * u + dy, 48f * u, u)
        Cartoon.label(canvas, "CLASSIFICAÇÃO DIÁRIA", botRankingButtonBounds.centerX() + 30f * u, cy + 10f * u + dy, 28f * u, u,
            face = Cartoon.black, outline = 0.18f)
    }

    private fun drawStoreButton(canvas: Canvas, width: Float, height: Float, u: Float) {
        val cy = height * BUTTON_ROW_Y
        storeButtonBounds.set(width / 2f - 440f * u, cy - 62f * u, width / 2f - 14f * u, cy + 62f * u)
        val pp = pressOf(storeButtonBounds)
        Cartoon.gemButton(canvas, storeButtonBounds, u, 0xFF9B4DFF.toInt(), 0xFF5418C8.toInt(), pp)
        val dy = pp * 5f * u
        Cartoon.cart(canvas, storeButtonBounds.left + 100f * u, cy - 6f * u + dy, u)
        Cartoon.label(canvas, "STORE", storeButtonBounds.centerX() + 46f * u, cy + 17f * u + dy, 48f * u, u)
    }

    // ------------------------------------------------------------------ HUD

    fun drawHUD(canvas: Canvas, width: Float, score: Int, coins: Int) {
        val u = width / 941f
        textPaint.typeface = blackFace
        textPaint.textSize = 120f * u
        textPaint.color = 0x55120430
        canvas.drawText(score.toString(), width / 2f, 190f * u + 5f * u, textPaint)
        textPaint.color = Color.WHITE
        canvas.drawText(score.toString(), width / 2f, 190f * u, textPaint)

        // moedas
        rect.set(width - 34f * u - 200f * u, 40f * u, width - 34f * u, 112f * u)
        drawGlass(canvas, rect, 36f * u)
        drawGem(canvas, rect.left + 42f * u, rect.centerY(), 15f * u)
        textPaint.textAlign = Paint.Align.LEFT
        textPaint.typeface = boldFace
        textPaint.textSize = 34f * u
        canvas.drawText(coins.toString(), rect.left + 70f * u, rect.centerY() + 12f * u, textPaint)
        textPaint.textAlign = Paint.Align.CENTER
    }

    // ------------------------------------------------------------------ mago / power-ups

    fun drawWizardSelection(
        canvas: Canvas, width: Float, height: Float, cards: List<PowerUpType>, alpha: Float = 1f, debuffMessage: String? = null
    ) {
        powerUpCardBounds.clear()
        if (cards.isEmpty() || alpha <= 0.01f) return
        val u = width / 941f
        canvas.saveLayerAlpha(0f, 0f, width, height, (alpha * 255f).toInt().coerceIn(0, 255))
        canvas.translate(0f, (1f - alpha) * 40f * u)

        val isCurse = debuffMessage != null

        if (isCurse) {
            // BANNER DE MALDIÇÃO SOMBRIA
            rect.set(width * 0.08f, height * 0.22f, width * 0.92f, height * 0.33f)
            drawGlass(canvas, rect, 28f * u, 0xEE4A061C.toInt(), 0xFFFF3366.toInt())

            strokePaint.shader = null
            strokePaint.color = 0xFFFF2255.toInt()
            strokePaint.strokeWidth = 4f * u
            canvas.drawRoundRect(rect, 28f * u, 28f * u, strokePaint)

            textPaint.typeface = blackFace
            textPaint.color = 0xFFFFD4E0.toInt()
            textPaint.textSize = 28f * u
            canvas.drawText(debuffMessage ?: "", width / 2f, rect.centerY() + 10f * u, textPaint)
        } else {
            // BANNER DE PODER MÁGICO
            rect.set(width * 0.12f, height * 0.23f, width * 0.88f, height * 0.32f)
            drawGlass(canvas, rect, 28f * u, 0xEE1D0944.toInt(), 0xFFFFE27A.toInt())
            textPaint.typeface = blackFace
            textPaint.color = 0xFFFFE27A.toInt()
            textPaint.textSize = 30f * u
            canvas.drawText("🧙‍♂️ ESCOLHA O SEU PODER MÁGICO!", width / 2f, rect.centerY() + 10f * u, textPaint)
        }

        val gap = width * 0.035f
        val n = cards.size
        val cardWidth = (width - gap * (n + 1)) / n
        val cardHeight = cardWidth * 1.45f
        val y = height * 0.38f

        cards.forEachIndexed { i, type ->
            val x = gap + i * (cardWidth + gap)
            val r = RectF(x, y, x + cardWidth, y + cardHeight)
            powerUpCardBounds.add(Pair(r, type))

            val (bgColor, borderColor, iconSymbol, accentColor) = when {
                isCurse -> Quadruple(0xCC2A061C.toInt(), 0xFFFF4466.toInt(), "⚠️", 0xFFFF4466.toInt())
                type == PowerUpType.FREEZE || type == PowerUpType.EXTRA_LIFE ->
                    Quadruple(0xCC09384E.toInt(), 0xFF00F0FF.toInt(), if (type == PowerUpType.FREEZE) "❄️" else "🛡️", 0xFF00F0FF.toInt())
                type == PowerUpType.DOUBLE_COINS || type == PowerUpType.SCORE_BOOST || type == PowerUpType.SPEED_BOOST ->
                    Quadruple(0xCC4E3E09.toInt(), 0xFFFFD700.toInt(), if (type == PowerUpType.DOUBLE_COINS) "🪙" else "⭐", 0xFFFFD700.toInt())
                type == PowerUpType.MAGIC_BLOCK || type == PowerUpType.AUTO_PERFECT || type == PowerUpType.WIDEN_BASE ->
                    Quadruple(0xCC4E0935.toInt(), 0xFFFF007F.toInt(), "✨", 0xFFFF007F.toInt())
                else -> Quadruple(0xCC30094E.toInt(), 0xFF9B5DE5.toInt(), "🔮", 0xFF9B5DE5.toInt())
            }

            // Aura de brilho externo ao redor do card
            strokePaint.shader = null
            strokePaint.color = accentColor
            strokePaint.alpha = 70
            strokePaint.strokeWidth = 10f * u
            canvas.drawRoundRect(r, 36f * u, 36f * u, strokePaint)

            // Card principal glassmorphic
            drawGlass(canvas, r, 36f * u, bgColor, borderColor)

            // Badge de ícone
            val iconY = r.top + 55f * u
            fillPaint.color = (60 shl 24) or (accentColor and 0x00FFFFFF)
            canvas.drawCircle(r.centerX(), iconY, 32f * u, fillPaint)
            textPaint.textSize = 36f * u
            canvas.drawText(iconSymbol, r.centerX(), iconY + 12f * u, textPaint)

            // Título do card
            textPaint.typeface = blackFace
            textPaint.color = Color.WHITE
            textPaint.textSize = 30f * u
            drawWrapped(canvas, type.title, r.centerX(), r.top + 115f * u, cardWidth - 30f * u, 34f * u)

            // Descrição do card
            textPaint.typeface = mediumFace
            textPaint.color = 0xFFE0D2FF.toInt()
            textPaint.textSize = 24f * u
            drawWrapped(canvas, type.description, r.centerX(), r.top + 185f * u, cardWidth - 36f * u, 30f * u)
        }
        textPaint.color = Color.WHITE
        canvas.restore()
    }

    private data class Quadruple<A, B, C, D>(val first: A, val second: B, val third: C, val fourth: D)

    private fun drawWrapped(canvas: Canvas, text: String, cx: Float, y: Float, maxW: Float, lineH: Float) {
        var line = ""
        var yy = y
        for (word in text.split(" ")) {
            val test = if (line.isEmpty()) word else "$line $word"
            if (textPaint.measureText(test) > maxW && line.isNotEmpty()) {
                canvas.drawText(line, cx, yy, textPaint)
                yy += lineH
                line = word
            } else {
                line = test
            }
        }
        if (line.isNotEmpty()) canvas.drawText(line, cx, yy, textPaint)
    }

    // ------------------------------------------------------------------ game over (redesign)

    val playAgainButtonBounds = RectF()
    val gameOverMenuButtonBounds = RectF()

    private var goTitle: Bitmap? = null
    private var goTitleKey = ""
    private var goClouds: Array<Bitmap> = emptyArray()
    private var goCloudW = 0
    private val goPx = FloatArray(46)
    private val goPy = FloatArray(46)
    private val goPs = FloatArray(46)
    private val goPv = FloatArray(46)
    private val goPh = FloatArray(46)
    private val goColors = intArrayOf(0xFFFFFFFF.toInt(), 0xFF9FF4FF.toInt(), 0xFFFFB6F0.toInt(), 0xFFFFE27A.toInt())
    private val goRays = Path()
    private var goShaderKey = ""
    private var goBackShader: Shader? = null
    private var goAuraShader: Shader? = null
    private var goTitleAura: Shader? = null
    private var goCardFill: Shader? = null
    private var goCardBorder: Shader? = null
    private var goCardGlow: Shader? = null
    private var goPlayFill: Shader? = null
    private var goScoreFill: Shader? = null
    private var goGoldFill: Shader? = null

    init {
        val r = java.util.Random(11)
        for (i in goPx.indices) {
            goPx[i] = r.nextFloat(); goPy[i] = r.nextFloat()
            goPs[i] = 0.5f + r.nextFloat(); goPv[i] = 0.02f + r.nextFloat() * 0.05f
            goPh[i] = r.nextFloat() * 6.28f
        }
    }

    /** Topo do bloco central da tela de derrota (mesma conta usada no desenho e pelo mago). */
    private fun gameOverTop(height: Float, u: Float): Float = ((height - GO_BLOCK_H * u) * 0.42f).coerceAtLeast(30f * u)

    /** Onde o mago fica na tela de derrota: sentado no canto do card de pontuação (coord. de conteúdo). */
    fun gameOverWizardAnchor(width: Float, height: Float, out: FloatArray) {
        val u = width / 941f
        val cardTop = gameOverTop(height, u) + 250f * u
        // na lateral direita do card, flutuando ao lado da pontuação (fora da área do título)
        out[0] = width / 2f + 330f * u - 30f * u
        out[1] = cardTop + 400f * u * 0.66f
    }

    private fun ensureGameOverAssets(width: Float, height: Float, u: Float, newRecord: Boolean) {
        val titleKey = "${u}_$newRecord"
        if (goTitle == null || goTitleKey != titleKey) {
            goTitle?.recycle()
            goTitleKey = titleKey
            val tw = (860f * u).toInt().coerceAtLeast(64)
            val th = (230f * u).toInt().coerceAtLeast(32)
            val bmp = Bitmap.createBitmap(tw, th, Bitmap.Config.ARGB_8888)
            val c = Canvas(bmp)
            if (newRecord) {
                fancyText(c, "NOVO RECORDE!", tw / 2f, 170f * u, 760f * u, 0xFFFFF4C2.toInt(), 0xFFFFC53D.toInt(), 0xFFB8650F.toInt(), 11f * u, 0xFF3A1206.toInt())
            } else {
                fancyText(c, "FIM DE JOGO", tw / 2f, 170f * u, 700f * u, 0xFFFFFFFF.toInt(), 0xFFF3B7FF.toInt(), 0xFF8A2FD6.toInt(), 12f * u, 0xFF1D0A45.toInt())
            }
            goTitle = bmp
        }
        val cw = (width * 0.75f).toInt().coerceAtLeast(64)
        if (goClouds.isEmpty() || goCloudW != cw) {
            for (b in goClouds) b.recycle()
            goCloudW = cw
            goClouds = Array(3) { buildGoCloud(cw, (cw * 0.42f).toInt().coerceAtLeast(32), it) }
        }
        val key = "${width}_${height}_$u"
        if (key != goShaderKey) {
            goShaderKey = key
            val top0 = gameOverTop(height, u)
            val cardTop = top0 + 250f * u
            val cy = cardTop + 200f * u
            goBackShader = LinearGradient(
                0f, -bleedT, 0f, height + bleedB,
                intArrayOf(0xF00B0632.toInt(), 0xEC24106A.toInt(), 0xE6551C9A.toInt(), 0xE2A0258F.toInt(), 0xE8D0418C.toInt()),
                floatArrayOf(0f, 0.3f, 0.58f, 0.82f, 1f), Shader.TileMode.CLAMP
            )
            goAuraShader = RadialGradient(
                width / 2f, cy, 560f * u,
                intArrayOf(0x88FF4FD8.toInt(), 0x447B5CFF, 0x2200E5FF, 0x00000000),
                floatArrayOf(0f, 0.35f, 0.65f, 1f), Shader.TileMode.CLAMP
            )
            goTitleAura = RadialGradient(
                width / 2f, top0 + 130f * u, 420f * u,
                intArrayOf(0x66B58CFF, 0x2200E5FF, 0x00000000), floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP
            )
            goCardFill = LinearGradient(
                0f, cardTop, 0f, cardTop + 400f * u,
                intArrayOf(0x5CFFFFFF, 0x26FFFFFF, 0x14FFFFFF), floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP
            )
            goCardBorder = LinearGradient(
                0f, cardTop, 0f, cardTop + 400f * u, 0xE6FFFFFF.toInt(), 0x33FFFFFF, Shader.TileMode.CLAMP
            )
            goCardGlow = LinearGradient(
                width / 2f - 330f * u, 0f, width / 2f + 330f * u, 0f,
                intArrayOf(0xFF00E5FF.toInt(), 0xFFB57BFF.toInt(), 0xFFFF4FD8.toInt()), null, Shader.TileMode.CLAMP
            )
            goPlayFill = LinearGradient(
                width / 2f - 300f * u, 0f, width / 2f + 300f * u, 0f,
                intArrayOf(0xFFFF4FB8.toInt(), 0xFFB23BF0.toInt(), 0xFF5B5CFF.toInt()), null, Shader.TileMode.CLAMP
            )
            goScoreFill = LinearGradient(
                0f, cardTop + 120f * u, 0f, cardTop + 280f * u,
                0xFFFFFFFF.toInt(), 0xFF8FF0FF.toInt(), Shader.TileMode.CLAMP
            )
            goGoldFill = LinearGradient(
                width / 2f - 200f * u, 0f, width / 2f + 200f * u, 0f,
                intArrayOf(0xFFFFC53D.toInt(), 0xFFFFE9A0.toInt(), 0xFFF29A1F.toInt()), null, Shader.TileMode.CLAMP
            )
        }
    }

    private fun buildGoCloud(sw: Int, sh: Int, variant: Int): Bitmap {
        val bmp = Bitmap.createBitmap(sw, sh, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        val rnd = java.util.Random(300L + variant)
        val w = sw.toFloat()
        val h = sh.toFloat()
        // sombra/volume na base (lilás) e topo claro com brilho
        for (i in 0 until 7) {
            val cx = w * (0.1f + 0.8f * i / 6f)
            val r = h * (0.30f + 0.12f * rnd.nextFloat())
            p.shader = RadialGradient(cx, h * 0.66f, r, intArrayOf(0xD8A27BEA.toInt(), 0x00A27BEA), null, Shader.TileMode.CLAMP)
            c.drawCircle(cx, h * 0.66f, r, p)
        }
        for (i in 0 until 6) {
            val cx = w * (0.16f + 0.68f * i / 5f) + (rnd.nextFloat() - 0.5f) * w * 0.05f
            val cy = h * (0.46f - 0.12f * kotlin.math.sin(i * 1.4f))
            val r = h * (0.30f + 0.18f * rnd.nextFloat())
            p.shader = RadialGradient(
                cx - r * 0.2f, cy - r * 0.25f, r,
                intArrayOf(0xF2FFFFFF.toInt(), 0xCCF1E4FF.toInt(), 0x00E9D8FF), floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP
            )
            c.drawCircle(cx, cy, r, p)
        }
        return bmp
    }

    private fun drawGoBackdrop(canvas: Canvas, width: Float, height: Float, u: Float, t: Float, cardCy: Float, titleCy: Float) {
        // gradiente principal (semi-opaco: a torre aparece bem de leve ao fundo, integrando a cena)
        fillPaint.shader = goBackShader
        drawFullScreen(canvas, width, height, fillPaint)

        // raios de luz girando bem devagar atrás do card
        goRays.reset()
        val rayLen = 1100f * u
        for (i in 0 until 14) {
            val a = Math.toRadians((t * 5.0 + i * (360.0 / 14))).toFloat()
            val da = 0.07f
            goRays.moveTo(width / 2f, cardCy)
            goRays.lineTo(width / 2f + cos(a - da) * rayLen, cardCy + sin(a - da) * rayLen)
            goRays.lineTo(width / 2f + cos(a + da) * rayLen, cardCy + sin(a + da) * rayLen)
            goRays.close()
        }
        fillPaint.shader = RadialGradient(width / 2f, cardCy, rayLen, 0x30FFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP)
        canvas.drawPath(goRays, fillPaint)

        // auras pulsantes
        val pulse = 0.8f + 0.2f * sin(t * 1.8f)
        fillPaint.shader = goAuraShader
        fillPaint.alpha = (255 * pulse).toInt()
        drawFullScreen(canvas, width, height, fillPaint)
        fillPaint.shader = goTitleAura
        fillPaint.alpha = (255 * (1.2f - pulse * 0.4f)).toInt().coerceIn(0, 255)
        drawFullScreen(canvas, width, height, fillPaint)
        fillPaint.shader = null
        fillPaint.alpha = 255

        // nuvens em camadas (profundidade por escala, opacidade e velocidade)
        val cw = goCloudW.toFloat()
        drawGoCloud(canvas, 0, -0.25f * cw + sin(t * 0.20f) * 30f * u, -90f * u - bleedT * 0.3f, 0.8f, 90)
        drawGoCloud(canvas, 2, width - cw * 0.65f + cos(t * 0.17f) * 30f * u, -70f * u - bleedT * 0.3f, 0.75f, 80)
        drawGoCloud(canvas, 1, -0.35f * cw + sin(t * 0.25f) * 40f * u, height - cw * 0.42f * 0.85f + bleedB * 0.4f, 0.95f, 140)
        drawGoCloud(canvas, 0, width - cw * 0.7f + cos(t * 0.22f) * 45f * u, height - cw * 0.42f * 0.75f + bleedB * 0.5f, 1.05f, 175)
        drawGoCloud(canvas, 2, width * 0.18f + sin(t * 0.3f + 1f) * 50f * u, height - cw * 0.42f * 0.55f + bleedB * 0.6f, 1.15f, 235)

        // partículas brilhantes subindo
        for (i in goPx.indices) {
            val yy = (((goPy[i] - t * goPv[i]) % 1f) + 1f) % 1f
            val px = -bleedL + goPx[i] * (width + bleedL + bleedR) + sin(t * 0.8f + goPh[i]) * 14f * u
            val py = -bleedT + yy * (height + bleedT + bleedB)
            val tw = 0.5f + 0.5f * sin(t * 3f + goPh[i])
            val c = goColors[i % goColors.size]
            val s = goPs[i] * u
            if (i % 3 == 0) {
                fillPaint.color = ColorUtils.withAlpha(c, (200 * tw).toInt())
                drawSparkle(canvas, px, py, 10f * s * (0.6f + tw * 0.4f))
            } else {
                fillPaint.color = ColorUtils.withAlpha(c, (40 * tw).toInt())
                canvas.drawCircle(px, py, 7f * s, fillPaint)
                fillPaint.color = ColorUtils.withAlpha(c, (210 * tw).toInt())
                canvas.drawCircle(px, py, 2.6f * s, fillPaint)
            }
        }
    }

    private fun drawGoCloud(canvas: Canvas, idx: Int, x: Float, y: Float, scale: Float, alpha: Int) {
        if (goClouds.isEmpty()) return
        val b = goClouds[idx % goClouds.size]
        bitmapPaint.alpha = alpha
        canvas.save()
        canvas.translate(x, y)
        canvas.scale(scale, scale)
        canvas.drawBitmap(b, 0f, 0f, bitmapPaint)
        canvas.restore()
        bitmapPaint.alpha = 255
    }

    private fun drawSparkle(canvas: Canvas, cx: Float, cy: Float, r: Float) {
        path.reset()
        path.moveTo(cx, cy - r); path.lineTo(cx + r * 0.28f, cy - r * 0.28f)
        path.lineTo(cx + r, cy); path.lineTo(cx + r * 0.28f, cy + r * 0.28f)
        path.lineTo(cx, cy + r); path.lineTo(cx - r * 0.28f, cy + r * 0.28f)
        path.lineTo(cx - r, cy); path.lineTo(cx - r * 0.28f, cy - r * 0.28f)
        path.close()
        canvas.drawPath(path, fillPaint)
    }

    /** Sombra suave falsa (camadas), barata e compatível com aceleração por hardware. */
    private fun softShadow(canvas: Canvas, r: RectF, radius: Float, u: Float, color: Int = 0x2A12002E) {
        for (i in 1..3) {
            val g = i * 7f * u
            rect2.set(r.left - g * 0.6f, r.top + g * 0.9f, r.right + g * 0.6f, r.bottom + g * 1.5f)
            fillPaint.shader = null
            fillPaint.color = color
            canvas.drawRoundRect(rect2, radius + g, radius + g, fillPaint)
        }
    }

    private fun easeOutBack(p: Float): Float {
        val c1 = 1.70158f
        val q = p - 1f
        return 1f + (c1 + 1f) * q * q * q + c1 * q * q
    }

    /** Entrada escalonada: retorna a escala (com leve "pulo") e aplica alpha/deslocamento. */
    private inline fun entrance(canvas: Canvas, elapsed: Float, delay: Float, cx: Float, cy: Float, u: Float, block: () -> Unit) {
        val p = ((elapsed - delay) / 0.45f).coerceIn(0f, 1f)
        if (p <= 0f) return
        val s = 0.85f + 0.15f * easeOutBack(p)
        val save = if (p < 1f) canvas.saveLayerAlpha(null, (p * 255).toInt()) else canvas.save()
        canvas.translate(0f, (1f - p) * 50f * u)
        canvas.scale(s, s, cx, cy)
        block()
        canvas.restoreToCount(save)
    }

    fun drawGameOver(
        canvas: Canvas, width: Float, height: Float, score: Int, high: Int, isNewRecord: Boolean,
        hasRevived: Boolean, adLoaded: Boolean, adLoading: Boolean,
        time: Long, elapsedMs: Long
    ) {
        val u = width / 941f
        val t = time / 1000f
        val e = elapsedMs / 1000f
        val cx = width / 2f
        ensureGameOverAssets(width, height, u, isNewRecord)

        val top0 = gameOverTop(height, u)
        val cardTop = top0 + 250f * u
        val cardW = 660f * u
        val cardH = 400f * u
        val cardCy = cardTop + cardH / 2f
        drawGoBackdrop(canvas, width, height, u, t, cardCy, top0 + 115f * u)

        // ---- título (bitmap com relevo + brilhos ao redor)
        entrance(canvas, e, 0f, cx, top0 + 115f * u, u) {
            val bob = sin(t * 1.6f) * 5f * u
            goTitle?.let { canvas.drawBitmap(it, cx - it.width / 2f, top0 + bob, bitmapPaint) }
            for (i in 0 until 4) {
                val tw = 0.5f + 0.5f * sin(t * 3.2f + i * 1.7f)
                fillPaint.shader = null
                fillPaint.color = ColorUtils.withAlpha(if (i % 2 == 0) 0xFFFFE27A.toInt() else 0xFF9FF4FF.toInt(), (230 * tw).toInt())
                val sx = cx + (if (i < 2) -1 else 1) * (380f + (i % 2) * 40f) * u
                val sy = top0 + (70f + (i % 2) * 90f) * u + bob
                drawSparkle(canvas, sx, sy, (14f + 10f * tw) * u)
            }
        }

        // ---- card de pontuação (glassmorphism + borda iluminada + brilho externo)
        entrance(canvas, e, 0.12f, cx, cardCy, u) {
            rect.set(cx - cardW / 2f, cardTop, cx + cardW / 2f, cardTop + cardH)
            val rr = 56f * u
            softShadow(canvas, rect, rr, u)
            strokePaint.shader = goCardGlow
            strokePaint.alpha = (90 + 50 * sin(t * 2f)).toInt()
            strokePaint.strokeWidth = 16f * u
            canvas.drawRoundRect(rect, rr, rr, strokePaint)
            strokePaint.alpha = 255
            fillPaint.shader = null
            fillPaint.color = 0x7A1A0A4A
            canvas.drawRoundRect(rect, rr, rr, fillPaint)
            fillPaint.shader = goCardFill
            canvas.drawRoundRect(rect, rr, rr, fillPaint)
            fillPaint.shader = null
            strokePaint.shader = goCardBorder
            strokePaint.strokeWidth = 3.5f * u
            canvas.drawRoundRect(rect, rr, rr, strokePaint)
            strokePaint.shader = null
            // reflexo superior
            strokePaint.color = 0x55FFFFFF
            strokePaint.strokeWidth = 5f * u
            strokePaint.strokeCap = Paint.Cap.ROUND
            canvas.drawLine(rect.left + 70f * u, rect.top + 18f * u, rect.left + 250f * u, rect.top + 18f * u, strokePaint)
            strokePaint.strokeCap = Paint.Cap.BUTT

            // rótulo
            textPaint.shader = null
            textPaint.typeface = boldFace
            textPaint.textAlign = Paint.Align.CENTER
            textPaint.letterSpacing = 0.18f
            textPaint.textSize = 28f * u
            textPaint.color = 0xFFE6D9FF.toInt()
            canvas.drawText("PONTUAÇÃO FINAL", cx, cardTop + 78f * u, textPaint)
            textPaint.letterSpacing = 0f

            // número com contagem animada
            val cp = ((e - 0.3f) / 0.9f).coerceIn(0f, 1f)
            val shown = (score * (1f - (1f - cp) * (1f - cp) * (1f - cp))).toInt()
            val base = cardTop + 262f * u
            textPaint.typeface = blackFace
            textPaint.textSize = 176f * u
            textPaint.style = Paint.Style.STROKE
            textPaint.strokeJoin = Paint.Join.ROUND
            textPaint.strokeWidth = 18f * u
            textPaint.color = 0xFF1D0A45.toInt()
            canvas.drawText(shown.toString(), cx, base + 8f * u, textPaint)
            canvas.drawText(shown.toString(), cx, base, textPaint)
            textPaint.style = Paint.Style.FILL
            textPaint.shader = goScoreFill
            canvas.drawText(shown.toString(), cx, base, textPaint)
            textPaint.shader = null

            // pílula do recorde
            val pw = if (isNewRecord) 430f * u else 380f * u
            rect.set(cx - pw / 2f, cardTop + 296f * u, cx + pw / 2f, cardTop + 370f * u)
            if (isNewRecord) {
                val glow = 0.6f + 0.4f * sin(t * 4f)
                strokePaint.color = ColorUtils.withAlpha(0xFFFFE27A.toInt(), (120 * glow).toInt())
                strokePaint.strokeWidth = 12f * u
                canvas.drawRoundRect(rect, 37f * u, 37f * u, strokePaint)
                fillPaint.shader = goGoldFill
                canvas.drawRoundRect(rect, 37f * u, 37f * u, fillPaint)
                fillPaint.shader = null
                drawCrownIcon(canvas, rect.left + 52f * u, rect.centerY() - 16f * u, 44f * u, 32f * u, 0xFF8A3E00.toInt())
                textPaint.typeface = blackFace
                textPaint.textSize = 32f * u
                textPaint.color = 0xFF5A2400.toInt()
                canvas.drawText("NOVO RECORDE!", rect.centerX() + 26f * u, rect.centerY() + 11f * u, textPaint)
            } else {
                fillPaint.color = 0x661A0A44
                canvas.drawRoundRect(rect, 37f * u, 37f * u, fillPaint)
                strokePaint.color = 0x55FFE27A
                strokePaint.strokeWidth = 2.5f * u
                canvas.drawRoundRect(rect, 37f * u, 37f * u, strokePaint)
                drawCrownIcon(canvas, rect.left + 52f * u, rect.centerY() - 15f * u, 42f * u, 30f * u, 0xFFFFE27A.toInt())
                textPaint.typeface = mediumFace
                textPaint.textAlign = Paint.Align.LEFT
                textPaint.textSize = 28f * u
                textPaint.color = 0xFFE6D9FF.toInt()
                canvas.drawText("Recorde", rect.left + 90f * u, rect.centerY() + 10f * u, textPaint)
                textPaint.textAlign = Paint.Align.RIGHT
                textPaint.typeface = blackFace
                textPaint.textSize = 36f * u
                textPaint.color = 0xFFFFE27A.toInt()
                canvas.drawText(high.toString(), rect.right - 34f * u, rect.centerY() + 13f * u, textPaint)
                textPaint.textAlign = Paint.Align.CENTER
            }
        }

        // ---- botão principal: jogar novamente
        val playTop = cardTop + cardH + 60f * u
        playAgainButtonBounds.set(cx - 300f * u, playTop, cx + 300f * u, playTop + 128f * u)
        entrance(canvas, e, 0.32f, cx, playAgainButtonBounds.centerY(), u) {
            val r = playAgainButtonBounds
            val pulse = 1f + 0.018f * sin(t * 3.4f)
            canvas.save()
            canvas.scale(pulse, pulse, r.centerX(), r.centerY())
            softShadow(canvas, r, 64f * u, u, 0x33FF2FA8)
            strokePaint.color = 0x55FF7BD8
            strokePaint.strokeWidth = 14f * u
            canvas.drawRoundRect(r, 64f * u, 64f * u, strokePaint)
            fillPaint.shader = goPlayFill
            canvas.drawRoundRect(r, 64f * u, 64f * u, fillPaint)
            fillPaint.shader = null
            // brilho superior (vidro)
            rect.set(r.left + 24f * u, r.top + 8f * u, r.right - 24f * u, r.centerY() - 4f * u)
            fillPaint.color = 0x30FFFFFF
            canvas.drawRoundRect(rect, 40f * u, 40f * u, fillPaint)
            strokePaint.color = 0x99FFFFFF.toInt()
            strokePaint.strokeWidth = 3f * u
            canvas.drawRoundRect(r, 64f * u, 64f * u, strokePaint)
            // ícone de "jogar" num círculo
            val ix = r.left + 76f * u
            fillPaint.color = Color.WHITE
            canvas.drawCircle(ix, r.centerY(), 36f * u, fillPaint)
            path.reset()
            path.moveTo(ix - 11f * u, r.centerY() - 17f * u)
            path.lineTo(ix + 18f * u, r.centerY())
            path.lineTo(ix - 11f * u, r.centerY() + 17f * u)
            path.close()
            fillPaint.color = 0xFFB23BF0.toInt()
            canvas.drawPath(path, fillPaint)
            textPaint.typeface = blackFace
            textPaint.textSize = 42f * u
            textPaint.color = 0x55400060
            canvas.drawText("JOGAR NOVAMENTE", r.centerX() + 38f * u, r.centerY() + 18f * u, textPaint)
            textPaint.color = Color.WHITE
            canvas.drawText("JOGAR NOVAMENTE", r.centerX() + 38f * u, r.centerY() + 15f * u, textPaint)
            canvas.restore()
        }

        // ---- botão secundário: reviver com anúncio (uma vez por partida)
        var nextTop = playAgainButtonBounds.bottom + 30f * u
        if (!hasRevived) {
            reviveButtonBounds.set(cx - 300f * u, nextTop, cx + 300f * u, nextTop + 100f * u)
            nextTop = reviveButtonBounds.bottom + 26f * u
            entrance(canvas, e, 0.42f, cx, reviveButtonBounds.centerY(), u) {
                val r = reviveButtonBounds
                softShadow(canvas, r, 50f * u, u)
                fillPaint.color = if (adLoaded) 0x8C0B3A5C.toInt() else 0x66222244
                canvas.drawRoundRect(r, 50f * u, 50f * u, fillPaint)
                strokePaint.color = if (adLoaded) 0xFF5FF2FF.toInt() else 0x6688AACC
                strokePaint.strokeWidth = 3.5f * u
                canvas.drawRoundRect(r, 50f * u, 50f * u, strokePaint)
                textPaint.typeface = boldFace
                textPaint.textSize = 30f * u
                textPaint.color = if (adLoaded) Color.WHITE else 0xFFB9C3DD.toInt()
                val label = when {
                    adLoaded -> "🎬  REVIVER ASSISTINDO ANÚNCIO"
                    adLoading -> "⏳  CARREGANDO ANÚNCIO..."
                    else -> "🔄  CARREGAR ANÚNCIO PARA REVIVER"
                }
                canvas.drawText(label, r.centerX(), r.centerY() + 11f * u, textPaint)
            }
        } else {
            reviveButtonBounds.setEmpty()
        }

        // ---- botão terciário: menu
        gameOverMenuButtonBounds.set(cx - 200f * u, nextTop, cx + 200f * u, nextTop + 92f * u)
        entrance(canvas, e, 0.52f, cx, gameOverMenuButtonBounds.centerY(), u) {
            val r = gameOverMenuButtonBounds
            fillPaint.color = 0x40FFFFFF
            canvas.drawRoundRect(r, 46f * u, 46f * u, fillPaint)
            strokePaint.color = 0x80FFFFFF.toInt()
            strokePaint.strokeWidth = 2.5f * u
            canvas.drawRoundRect(r, 46f * u, 46f * u, strokePaint)
            // casinha
            val hx = r.left + 92f * u
            val hy = r.centerY()
            path.reset()
            path.moveTo(hx - 20f * u, hy - 2f * u); path.lineTo(hx, hy - 20f * u); path.lineTo(hx + 20f * u, hy - 2f * u)
            path.lineTo(hx + 14f * u, hy - 2f * u); path.lineTo(hx + 14f * u, hy + 18f * u)
            path.lineTo(hx - 14f * u, hy + 18f * u); path.lineTo(hx - 14f * u, hy - 2f * u); path.close()
            fillPaint.color = Color.WHITE
            canvas.drawPath(path, fillPaint)
            textPaint.typeface = boldFace
            textPaint.textSize = 34f * u
            textPaint.color = Color.WHITE
            canvas.drawText("MENU", r.centerX() + 22f * u, r.centerY() + 12f * u, textPaint)
        }
        textPaint.color = Color.WHITE
    }

    fun drawNewRecord(canvas: Canvas, width: Float, height: Float, score: Int) {
        val u = width / 941f
        fillPaint.color = 0xBB10062C.toInt()
        drawFullScreen(canvas, width, height, fillPaint)

        rect.set(width * 0.5f - 350f * u, height * 0.5f - 320f * u, width * 0.5f + 350f * u, height * 0.5f + 280f * u)
        drawGlass(canvas, rect, 48f * u, 0xE62A1056.toInt(), 0x88FFE27A.toInt())

        textPaint.typeface = blackFace
        textPaint.color = 0xFFFFE27A.toInt()
        textPaint.textSize = 68f * u
        canvas.drawText("NOVO RECORDE!", width / 2f, rect.top + 115f * u, textPaint)

        drawCrownIcon(canvas, width / 2f, rect.top + 135f * u, 90f * u, 65f * u, 0xFFFFE27A.toInt())

        textPaint.typeface = mediumFace
        textPaint.color = 0xFFE0D2FF.toInt()
        textPaint.textSize = 32f * u
        canvas.drawText("Pontuação Máxima", width / 2f, rect.top + 265f * u, textPaint)

        textPaint.typeface = blackFace
        textPaint.color = Color.WHITE
        textPaint.textSize = 96f * u
        canvas.drawText(score.toString(), width / 2f, rect.top + 375f * u, textPaint)

        textPaint.typeface = boldFace
        textPaint.color = 0xFF9BFFC9.toInt()
        textPaint.textSize = 32f * u
        canvas.drawText("Parabéns, Lenda!", width / 2f, rect.top + 440f * u, textPaint)

        textPaint.typeface = mediumFace
        textPaint.color = Color.WHITE
        textPaint.textSize = 28f * u
        canvas.drawText("Toque para continuar", width / 2f, rect.bottom - 40f * u, textPaint)
    }

    // ------------------------------------------------------------------ loja de cores

    fun drawStore(canvas: Canvas, width: Float, height: Float, message: String?, pieces: Int) {
        val u = width / 941f
        fillPaint.shader = null
        fillPaint.color = 0xB0090320.toInt()
        drawFullScreen(canvas, width, height, fillPaint)

        // fechar
        storeCloseBounds.set(34f * u, 50f * u, 122f * u, 138f * u)
        drawGlass(canvas, storeCloseBounds, 28f * u)
        strokePaint.shader = null
        strokePaint.color = Color.WHITE
        strokePaint.strokeWidth = 6f * u
        strokePaint.strokeCap = Paint.Cap.ROUND
        canvas.drawLine(62f * u, 78f * u, 94f * u, 110f * u, strokePaint)
        canvas.drawLine(94f * u, 78f * u, 62f * u, 110f * u, strokePaint)
        strokePaint.strokeCap = Paint.Cap.BUTT

        // moedas
        rect.set(width - 34f * u - 200f * u, 62f * u, width - 34f * u, 126f * u)
        drawGlass(canvas, rect, 32f * u)
        drawGem(canvas, rect.left + 40f * u, rect.centerY(), 14f * u)
        textPaint.textAlign = Paint.Align.LEFT
        textPaint.typeface = boldFace
        textPaint.color = Color.WHITE
        textPaint.textSize = 32f * u
        canvas.drawText(storeManager.coins.toString(), rect.left + 66f * u, rect.centerY() + 11f * u, textPaint)

        // título
        textPaint.textAlign = Paint.Align.CENTER
        textPaint.typeface = blackFace
        textPaint.textSize = 56f * u
        canvas.drawText("CORES", width / 2f, 118f * u, textPaint)
        textPaint.typeface = mediumFace
        textPaint.textSize = 26f * u
        textPaint.color = 0xFFD9C8FF.toInt()
        canvas.drawText("Escolha as cores dos blocos", width / 2f, 164f * u, textPaint)

        // grade de temas (2 colunas)
        storeCardBounds.clear()
        val themes = storeManager.themes
        val selectedId = storeManager.getCurrentTheme().id
        val margin = 34f * u
        val gap = 26f * u
        val cardW = (width - margin * 2f - gap) / 2f
        val cardH = 236f * u
        val top = 210f * u
        for (i in themes.indices) {
            if (i >= storeRects.size) break
            val theme = themes[i]
            val col = i % 2
            val row = i / 2
            val left = margin + col * (cardW + gap)
            val cardTop = top + row * (cardH + gap)
            val r = storeRects[i]
            r.set(left, cardTop, left + cardW, cardTop + cardH)
            storeCardBounds.add(Pair(r, theme))

            val unlocked = storeManager.isUnlocked(theme)
            val selected = theme.id == selectedId
            val isPremium = storeManager.isPremium(theme)
            drawGlass(
                canvas, r, 30f * u,
                if (unlocked) 0xB3180A44.toInt() else 0xB30E0626.toInt(),
                0x38FFFFFF
            )
            if (selected) {
                strokePaint.shader = null
                strokePaint.color = 0xFFD07CFF.toInt()
                strokePaint.strokeWidth = 5f * u
                canvas.drawRoundRect(r, 30f * u, 30f * u, strokePaint)
            }

            // nome
            textPaint.textAlign = Paint.Align.LEFT
            textPaint.typeface = boldFace
            textPaint.color = if (unlocked || isPremium) Color.WHITE else 0xFFC9BCE6.toInt()
            textPaint.textSize = 38f * u
            canvas.drawText(theme.name, r.left + 28f * u, r.top + 62f * u, textPaint)

            // cadeado nos temas bloqueados
            if (!unlocked) drawLock(canvas, r.right - 46f * u, r.top + 46f * u, u)

            // todas as cores do tema
            val sw = 46f * u
            val sg = 11f * u
            for (c in theme.colors.indices) {
                val sx = r.left + 28f * u + c * (sw + sg)
                rect2.set(sx, r.top + 90f * u, sx + sw, r.top + 90f * u + sw)
                fillPaint.shader = null
                fillPaint.color = theme.colors[c]
                canvas.drawRoundRect(rect2, 12f * u, 12f * u, fillPaint)
                fillPaint.color = 0x40FFFFFF
                rect2.set(sx, r.top + 90f * u, sx + sw, r.top + 90f * u + sw * 0.4f)
                canvas.drawRoundRect(rect2, 12f * u, 12f * u, fillPaint)
                strokePaint.color = 0x55FFFFFF
                strokePaint.strokeWidth = 2f * u
                rect2.set(sx, r.top + 90f * u, sx + sw, r.top + 90f * u + sw)
                canvas.drawRoundRect(rect2, 12f * u, 12f * u, strokePaint)
            }

            // rodapé: estado / preço
            val fy = r.bottom - 34f * u
            if (selected) {
                strokePaint.color = 0xFF9BFFC9.toInt()
                strokePaint.strokeWidth = 5f * u
                strokePaint.strokeCap = Paint.Cap.ROUND
                canvas.drawLine(r.left + 30f * u, fy - 8f * u, r.left + 40f * u, fy + 2f * u, strokePaint)
                canvas.drawLine(r.left + 40f * u, fy + 2f * u, r.left + 58f * u, fy - 18f * u, strokePaint)
                strokePaint.strokeCap = Paint.Cap.BUTT
                textPaint.color = 0xFF9BFFC9.toInt()
                textPaint.textSize = 28f * u
                canvas.drawText("EQUIPADO", r.left + 72f * u, fy + 2f * u, textPaint)
            } else if (isPremium) {
                textPaint.typeface = boldFace
                textPaint.textSize = 26f * u
                if (unlocked) {
                    // premium liberado (compra verificada ou liberação de teste)
                    textPaint.color = 0xFF7FE9FF.toInt()
                    val tag = if (storeManager.isPreviewOnly(theme)) "⭐ PREMIUM · teste" else "⭐ PREMIUM"
                    canvas.drawText(tag, r.left + 28f * u, fy + 2f * u, textPaint)
                } else {
                    textPaint.color = 0xFFFFE27A.toInt()
                    canvas.drawText("⭐ EM BREVE", r.left + 28f * u, fy + 2f * u, textPaint)
                }
            } else if (unlocked) {
                textPaint.typeface = mediumFace
                textPaint.color = 0xFFE0D2FF.toInt()
                textPaint.textSize = 28f * u
                canvas.drawText("Toque para usar", r.left + 28f * u, fy + 2f * u, textPaint)
            } else {
                val afford = storeManager.canPurchase(theme)
                drawGem(canvas, r.left + 42f * u, fy - 8f * u, 13f * u)
                textPaint.color = if (afford) Color.WHITE else 0xFFFF9AA8.toInt()
                textPaint.textSize = 30f * u
                canvas.drawText(theme.price.toString(), r.left + 66f * u, fy + 2f * u, textPaint)
            }
        }

        // atalho para a loja de magos (comprados com Peças do Passe)
        val rows = (minOf(themes.size, storeRects.size) + 1) / 2
        val wy = top + rows * (cardH + gap) + 10f * u
        storeWizardsBounds.set(margin, wy, width - margin, wy + 120f * u)
        drawGlass(canvas, storeWizardsBounds, 30f * u, 0xD0401A78.toInt(), 0x99FF8FD0.toInt())
        textPaint.textAlign = Paint.Align.LEFT
        textPaint.typeface = boldFace
        textPaint.color = Color.WHITE
        textPaint.textSize = 36f * u
        canvas.drawText("SKINS DE MAGOS", margin + 34f * u, wy + 54f * u, textPaint)
        textPaint.typeface = mediumFace
        textPaint.color = 0xFFBFF4FF.toInt()
        textPaint.textSize = 26f * u
        canvas.drawText("Compre com peças · você tem $pieces", margin + 34f * u, wy + 92f * u, textPaint)
        textPaint.textAlign = Paint.Align.RIGHT
        textPaint.typeface = boldFace
        textPaint.color = 0xFFFFE27A.toInt()
        textPaint.textSize = 30f * u
        canvas.drawText("VER ›", width - margin - 34f * u, wy + 70f * u, textPaint)

        // aviso
        if (message != null) {
            textPaint.textAlign = Paint.Align.CENTER
            textPaint.typeface = boldFace
            textPaint.textSize = 30f * u
            val tw = textPaint.measureText(message) + 80f * u
            rect.set(width / 2f - tw / 2f, height * 0.92f - 40f * u, width / 2f + tw / 2f, height * 0.92f + 40f * u)
            drawGlass(canvas, rect, 40f * u, 0xE60F0722.toInt(), 0x55FFFFFF)
            textPaint.color = Color.WHITE
            canvas.drawText(message, width / 2f, rect.centerY() + 11f * u, textPaint)
        }
        textPaint.textAlign = Paint.Align.CENTER
        textPaint.typeface = boldFace
        textPaint.color = Color.WHITE
    }

    fun drawBotRanking(canvas: Canvas, width: Float, height: Float, highScore: Int, botRankingManager: BotRankingManager) {
        val u = width / 941f
        val bgShader = LinearGradient(
            0f, -bleedT, 0f, height + bleedB,
            intArrayOf(0xEE140838.toInt(), 0xEE3A1268.toInt(), 0xEE1E0530.toInt()),
            floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP
        )
        fillPaint.shader = bgShader
        drawFullScreen(canvas, width, height, fillPaint)
        fillPaint.shader = null

        // Botão Fechar
        botRankingCloseBounds.set(34f * u, 50f * u, 122f * u, 138f * u)
        drawGlass(canvas, botRankingCloseBounds, 28f * u)
        strokePaint.shader = null
        strokePaint.color = Color.WHITE
        strokePaint.strokeWidth = 6f * u
        strokePaint.strokeCap = Paint.Cap.ROUND
        canvas.drawLine(62f * u, 78f * u, 94f * u, 110f * u, strokePaint)
        canvas.drawLine(94f * u, 78f * u, 62f * u, 110f * u, strokePaint)
        strokePaint.strokeCap = Paint.Cap.BUTT

        // Título
        textPaint.textAlign = Paint.Align.CENTER
        textPaint.typeface = blackFace
        textPaint.textSize = 52f * u
        canvas.drawText("🏆 CLASSIFICAÇÃO DIÁRIA", width / 2f, 115f * u, textPaint)
        textPaint.typeface = mediumFace
        textPaint.textSize = 24f * u
        textPaint.color = 0xFFD9C8FF.toInt()

        val protection = botRankingManager.protectionMatchesRemaining
        val subtitle = if (protection > 0) "🛡️ Proteção de 1º lugar ativa ($protection restantes)" else "⭐ O melhor resultado do dia conta!"
        canvas.drawText(subtitle, width / 2f, 155f * u, textPaint)

        val competitors = botRankingManager.getCompetitors(highScore)

        val top = 200f * u
        val rowH = 90f * u
        val margin = 40f * u
        val w = width - margin * 2f

        competitors.forEachIndexed { index, comp ->
            val ry = top + index * (rowH + 14f * u)
            rect.set(margin, ry, margin + w, ry + rowH)

            val fillColor = when (index) {
                0 -> 0xCC5A1B88.toInt()
                1 -> 0xCC4A2A78.toInt()
                2 -> 0xCC3A2068.toInt()
                else -> if (comp.isPlayer) 0xCC6B21A8.toInt() else 0x99180A44.toInt()
            }
            val borderColor = when (index) {
                0 -> 0xFFFFE27A.toInt()
                1 -> 0xFFE0E0E0.toInt()
                2 -> 0xFFD4A373.toInt()
                else -> if (comp.isPlayer) 0xFFFFE27A.toInt() else 0x44FFFFFF
            }

            drawGlass(canvas, rect, 28f * u, fillColor, borderColor)

            val rankBadge = when (index) {
                0 -> "👑 1º"
                1 -> "🥈 2º"
                2 -> "🥉 3º"
                else -> "   ${index + 1}º"
            }

            textPaint.textAlign = Paint.Align.LEFT
            textPaint.typeface = blackFace
            textPaint.color = if (index == 0) 0xFFFFE27A.toInt() else Color.WHITE
            textPaint.textSize = 32f * u
            canvas.drawText(rankBadge, rect.left + 30f * u, rect.centerY() + 11f * u, textPaint)

            textPaint.typeface = if (comp.isPlayer) boldFace else mediumFace
            textPaint.color = if (comp.isPlayer) 0xFFFFE27A.toInt() else Color.WHITE
            textPaint.textSize = 30f * u
            val nameText = if (comp.isPlayer) "${comp.name} (Você)" else comp.name
            canvas.drawText(nameText, rect.left + 150f * u, rect.centerY() + 11f * u, textPaint)

            textPaint.textAlign = Paint.Align.RIGHT
            textPaint.typeface = blackFace
            textPaint.color = 0xFF9BFFC9.toInt()
            textPaint.textSize = 34f * u
            canvas.drawText("${comp.score} pts", rect.right - 35f * u, rect.centerY() + 11f * u, textPaint)
        }
        textPaint.textAlign = Paint.Align.CENTER
    }

    fun drawSettings(canvas: Canvas, width: Float, height: Float, currentVolume: Float, sfxVolume: Float, sfxEnabled: Boolean) {
        val u = width / 941f
        fillPaint.color = 0xB0090320.toInt()
        drawFullScreen(canvas, width, height, fillPaint)

        settingsCloseBounds.set(34f * u, 50f * u, 122f * u, 138f * u)
        drawGlass(canvas, settingsCloseBounds, 28f * u)
        strokePaint.shader = null
        strokePaint.color = Color.WHITE
        strokePaint.strokeWidth = 6f * u
        strokePaint.strokeCap = Paint.Cap.ROUND
        canvas.drawLine(62f * u, 78f * u, 94f * u, 110f * u, strokePaint)
        canvas.drawLine(94f * u, 78f * u, 62f * u, 110f * u, strokePaint)
        strokePaint.strokeCap = Paint.Cap.BUTT

        textPaint.textAlign = Paint.Align.CENTER
        textPaint.typeface = blackFace
        textPaint.textSize = 48f * u
        textPaint.color = Color.WHITE
        canvas.drawText("CONFIGURAÇÕES", width / 2f, 115f * u, textPaint)

        // música
        rect.set(60f * u, 240f * u, width - 60f * u, 480f * u)
        drawGlass(canvas, rect, 36f * u, 0xB3180A44.toInt(), 0x55FFFFFF)
        textPaint.typeface = boldFace
        textPaint.textSize = 36f * u
        canvas.drawText("🎵  Volume da Música", width / 2f, rect.top + 70f * u, textPaint)
        volumeSliderBounds.set(rect.left + 60f * u, rect.top + 130f * u, rect.right - 60f * u, rect.top + 170f * u)
        drawSlider(canvas, volumeSliderBounds, currentVolume, 0xFF9BFFC9.toInt(), u)
        textPaint.typeface = boldFace
        textPaint.color = 0xFFE0D2FF.toInt()
        textPaint.textSize = 32f * u
        canvas.drawText("${(currentVolume * 100f).toInt()}%", width / 2f, rect.top + 215f * u, textPaint)

        // efeitos sonoros (blocos, mago, magias)
        rect.set(60f * u, 520f * u, width - 60f * u, 760f * u)
        drawGlass(canvas, rect, 36f * u, 0xB3180A44.toInt(), 0x55FFFFFF)
        textPaint.textAlign = Paint.Align.LEFT
        textPaint.typeface = boldFace
        textPaint.color = Color.WHITE
        textPaint.textSize = 36f * u
        canvas.drawText("✨  Efeitos Sonoros", rect.left + 50f * u, rect.top + 70f * u, textPaint)
        textPaint.textAlign = Paint.Align.CENTER
        // interruptor liga/desliga
        sfxToggleBounds.set(rect.right - 170f * u, rect.top + 30f * u, rect.right - 50f * u, rect.top + 92f * u)
        val tr = sfxToggleBounds.height() / 2f
        fillPaint.shader = null
        fillPaint.color = if (sfxEnabled) 0xFF9BFFC9.toInt() else 0x55FFFFFF
        canvas.drawRoundRect(sfxToggleBounds, tr, tr, fillPaint)
        fillPaint.color = Color.WHITE
        val knobX = if (sfxEnabled) sfxToggleBounds.right - tr else sfxToggleBounds.left + tr
        canvas.drawCircle(knobX, sfxToggleBounds.centerY(), tr - 6f * u, fillPaint)

        sfxSliderBounds.set(rect.left + 60f * u, rect.top + 130f * u, rect.right - 60f * u, rect.top + 170f * u)
        drawSlider(canvas, sfxSliderBounds, if (sfxEnabled) sfxVolume else 0f, if (sfxEnabled) 0xFFFFB6F0.toInt() else 0x66FFFFFF, u)
        textPaint.typeface = boldFace
        textPaint.color = 0xFFE0D2FF.toInt()
        textPaint.textSize = 32f * u
        canvas.drawText(if (sfxEnabled) "${(sfxVolume * 100f).toInt()}%" else "Desligado", width / 2f, rect.top + 215f * u, textPaint)
        textPaint.color = Color.WHITE
    }

    private fun drawSlider(canvas: Canvas, b: RectF, value: Float, color: Int, u: Float) {
        val r = b.height() / 2f
        fillPaint.shader = null
        fillPaint.color = 0x44FFFFFF
        canvas.drawRoundRect(b, r, r, fillPaint)
        val fillW = b.width() * value.coerceIn(0f, 1f)
        rect2.set(b.left, b.top, b.left + fillW, b.bottom)
        fillPaint.color = color
        canvas.drawRoundRect(rect2, r, r, fillPaint)
        fillPaint.color = Color.WHITE
        canvas.drawCircle(b.left + fillW, b.centerY(), 24f * u, fillPaint)
    }

    /** Ícone do botão de magos: chapéu na cor do mago escolhido. */
    private fun drawHatIcon(canvas: Canvas, cx: Float, base: Float, u: Float, skin: WizardSkin, time: Long) {
        val sway = sin(time / 500.0).toFloat() * 3f * u
        path.reset()
        path.moveTo(cx - 26f * u, base - 8f * u)
        path.quadTo(cx - 10f * u, base - 40f * u, cx + 4f * u + sway, base - 62f * u)
        path.quadTo(cx + 8f * u, base - 34f * u, cx + 26f * u, base - 8f * u)
        path.close()
        fillPaint.shader = null
        fillPaint.color = skin.main
        canvas.drawPath(path, fillPaint)
        strokePaint.shader = null
        strokePaint.color = skin.ink
        strokePaint.strokeWidth = 4f * u
        strokePaint.strokeJoin = Paint.Join.ROUND
        canvas.drawPath(path, strokePaint)
        rect2.set(cx - 38f * u, base - 14f * u, cx + 38f * u, base + 2f * u)
        fillPaint.color = skin.dark
        canvas.drawOval(rect2, fillPaint)
        canvas.drawOval(rect2, strokePaint)
        fillPaint.color = skin.trim
        canvas.drawCircle(cx + 4f * u + sway, base - 62f * u, 6f * u, fillPaint)
        canvas.drawCircle(cx + 4f * u + sway, base - 62f * u, 6f * u, strokePaint)
    }

    private fun drawPassButton(canvas: Canvas, r: RectF, u: Float, time: Long, level: Int, alert: Boolean) {
        val t = time / 1000f
        drawGlass(canvas, r, 28f * u)
        val cx = r.centerX()
        val cy = r.centerY() - 10f * u
        val rr = 30f * u * (1f + 0.05f * sin(t * 3f))
        path.reset()
        for (i in 0 until 10) {
            val rad = if (i % 2 == 0) rr else rr * 0.5f
            val ang = -Math.PI.toFloat() / 2f + i * Math.PI.toFloat() / 5f
            val px = cx + cos(ang) * rad
            val py = cy + sin(ang) * rad
            if (i == 0) path.moveTo(px, py) else path.lineTo(px, py)
        }
        path.close()
        fillPaint.alpha = 255
        fillPaint.shader = LinearGradient(cx, cy - rr, cx, cy + rr, 0xFFFFE27A.toInt(), 0xFFFF8FD0.toInt(), Shader.TileMode.CLAMP)
        canvas.drawPath(path, fillPaint)
        fillPaint.shader = null
        strokePaint.shader = null
        strokePaint.color = 0xFF5A2A6A.toInt()
        strokePaint.strokeWidth = 3.5f * u
        strokePaint.strokeJoin = Paint.Join.ROUND
        canvas.drawPath(path, strokePaint)
        textPaint.textAlign = Paint.Align.CENTER
        textPaint.typeface = blackFace
        textPaint.textSize = 20f * u
        textPaint.color = 0xFF3B1478.toInt()
        canvas.drawText(level.toString(), cx, cy + 7f * u, textPaint)
        textPaint.typeface = boldFace
        textPaint.textSize = 18f * u
        textPaint.color = Color.WHITE
        canvas.drawText("PASSE", cx, r.bottom - 14f * u, textPaint)
        if (alert) {
            val bx = r.right - 10f * u
            val by = r.top + 10f * u
            fillPaint.color = 0xFFFF3D6E.toInt()
            canvas.drawCircle(bx, by, 14f * u * (1f + 0.15f * sin(t * 6f)), fillPaint)
            strokePaint.color = Color.WHITE
            strokePaint.strokeWidth = 3f * u
            canvas.drawCircle(bx, by, 14f * u, strokePaint)
        }
    }

    private fun drawLock(canvas: Canvas, cx: Float, cy: Float, u: Float) {
        fillPaint.shader = null
        fillPaint.color = 0xFFC9BCE6.toInt()
        rect2.set(cx - 15f * u, cy - 4f * u, cx + 15f * u, cy + 20f * u)
        canvas.drawRoundRect(rect2, 6f * u, 6f * u, fillPaint)
        strokePaint.shader = null
        strokePaint.color = 0xFFC9BCE6.toInt()
        strokePaint.strokeWidth = 4.5f * u
        rect2.set(cx - 9f * u, cy - 20f * u, cx + 9f * u, cy + 4f * u)
        canvas.drawArc(rect2, 180f, 180f, false, strokePaint)
    }

    // ------------------------------------------------------------------ elementos

    private fun drawGlass(
        canvas: Canvas, r: RectF, radius: Float,
        fill: Int = 0x8C150A3A.toInt(), border: Int = 0x38FFFFFF
    ) {
        fillPaint.shader = null
        fillPaint.color = fill
        canvas.drawRoundRect(r, radius, radius, fillPaint)
        strokePaint.shader = null
        strokePaint.color = border
        strokePaint.strokeWidth = max(1.5f, radius * 0.05f)
        canvas.drawRoundRect(r, radius, radius, strokePaint)
    }

    private fun drawGear(canvas: Canvas, cx: Float, cy: Float, r: Float) {
        strokePaint.shader = null
        strokePaint.color = Color.WHITE
        strokePaint.strokeWidth = r * 0.36f
        canvas.drawCircle(cx, cy, r * 0.62f, strokePaint)
        strokePaint.strokeWidth = r * 0.34f
        for (i in 0 until 8) {
            val a = i * 0.7853982f
            canvas.drawLine(
                cx + cos(a) * r * 0.74f, cy + sin(a) * r * 0.74f,
                cx + cos(a) * r * 1.04f, cy + sin(a) * r * 1.04f, strokePaint
            )
        }
    }

    private fun drawGem(canvas: Canvas, cx: Float, cy: Float, r: Float) {
        path.reset()
        path.moveTo(cx, cy - r); path.lineTo(cx + r, cy)
        path.lineTo(cx, cy + r); path.lineTo(cx - r, cy); path.close()
        fillPaint.shader = null
        fillPaint.color = 0xFF6FE3FF.toInt()
        canvas.drawPath(path, fillPaint)
        fillPaint.color = 0x66FFFFFF
        path.reset()
        path.moveTo(cx, cy - r); path.lineTo(cx - r, cy); path.lineTo(cx, cy); path.close()
        canvas.drawPath(path, fillPaint)
    }

    private fun drawCrownIcon(canvas: Canvas, cx: Float, top: Float, cw: Float, ch: Float, color: Int) {
        crownPath(path, cx, top, cw, ch)
        fillPaint.shader = null
        fillPaint.color = color
        canvas.drawPath(path, fillPaint)
    }

    private fun crownPath(p: Path, cx: Float, top: Float, cw: Float, ch: Float) {
        val l = cx - cw / 2f
        val r = cx + cw / 2f
        val b = top + ch
        p.reset()
        p.moveTo(l, b)
        p.lineTo(l, top + ch * 0.30f)
        p.lineTo(cx - cw * 0.25f, top + ch * 0.62f)
        p.lineTo(cx, top + ch * 0.10f)
        p.lineTo(cx + cw * 0.25f, top + ch * 0.62f)
        p.lineTo(r, top + ch * 0.30f)
        p.lineTo(r, b)
        p.close()
    }

    // ------------------------------------------------------------------ logo (pré-renderizado)

    private fun ensureLogo(u: Float) {
        if (logo != null && logoU == u) return
        logo?.recycle()
        logoU = u
        val lw = (700f * u).toInt().coerceAtLeast(64)
        val lh = (440f * u).toInt().coerceAtLeast(64)
        val bmp = Bitmap.createBitmap(lw, lh, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val cx = lw / 2f

        // redemoinho de magia em volta do logo
        val swirl = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
        }
        val oval = RectF(cx - 330f * u, 150f * u, cx + 330f * u, 330f * u)
        c.save()
        c.rotate(-10f, cx, 240f * u)
        for ((wdt, col) in listOf(26f to 0x33B061FF, 14f to 0x88C58BFF.toInt(), 5f to 0xEEF2DDFF.toInt())) {
            swirl.strokeWidth = wdt * u
            swirl.color = col
            c.drawArc(oval, 150f, 120f, false, swirl)
            c.drawArc(oval, 330f, 95f, false, swirl)
        }
        c.restore()
        cartoonWord(c, "TOWER", cx, 240f * u, 470f * u, u, 0xFFFFFFFF.toInt(), 0xFFD6CCEB.toInt(), 0xFF6B4FB0.toInt(), 12f * u, 0)
        cartoonWord(c, "RUSH", cx, 382f * u, 500f * u, u, 0xFFEFA8FF.toInt(), 0xFF8A2BE2.toInt(), 0xFF3F1488.toInt(), 16f * u, 1)
        Cartoon.crown(c, cx, 6f * u, 170f * u, 118f * u, u)
        Cartoon.sparkle(c, cx + 270f * u, 168f * u, 18f * u, Color.WHITE, u)
        Cartoon.sparkle(c, cx - 280f * u, 330f * u, 14f * u, 0xFFFFE98A.toInt(), u)
        logo = bmp
    }

    /**
     * Palavra do logo letra a letra: cada letra levemente girada (letreiro à mão), contorno de
     * nanquim grosso, extrusão, degradê no rosto e brilho na parte de cima.
     */
    private fun cartoonWord(
        c: Canvas, text: String, cx: Float, baseline: Float, targetW: Float, u: Float,
        top: Int, bottom: Int, side: Int, depth: Float, seed: Int
    ) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.typeface = blackFace
        p.textSkewX = -0.1f
        p.textSize = 100f
        val size = 100f * targetW / p.measureText(text)
        p.textSize = size
        val word = Path()
        val one = Path()
        val m = android.graphics.Matrix()
        var x = cx - p.measureText(text) / 2f
        val tilt = floatArrayOf(-1f, 0.8f, -0.5f, 1f, -0.8f, 0.5f)
        val lift = floatArrayOf(0.006f, -0.008f, 0.004f, -0.006f, 0.008f, -0.004f)
        for (i in text.indices) {
            val ch = text.substring(i, i + 1)
            val adv = p.measureText(ch)
            one.reset()
            p.getTextPath(ch, 0, 1, x, baseline, one)
            m.setRotate(tilt[(i + seed) % tilt.size], x + adv / 2f, baseline - size * 0.35f)
            m.postTranslate(0f, lift[(i + seed * 2) % lift.size] * size)
            one.transform(m)
            // a fonte desenha letras com traços sobrepostos: une tudo para o contorno não aparecer por dentro
            word.op(one, Path.Op.UNION)
            x += adv
        }
        val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeJoin = Paint.Join.ROUND
            strokeCap = Paint.Cap.ROUND
            color = Cartoon.INK
        }
        // brilho roxo atrás das letras
        val glow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeJoin = Paint.Join.ROUND
            color = 0x66A35CFF
            strokeWidth = size * 0.42f
            maskFilter = android.graphics.BlurMaskFilter(size * 0.12f, android.graphics.BlurMaskFilter.Blur.NORMAL)
        }
        c.drawPath(word, glow)
        // contorno grosso (rosto + base da extrusão)
        ink.strokeWidth = size * 0.17f
        c.save(); c.translate(0f, depth); c.drawPath(word, ink); c.restore()
        c.drawPath(word, ink)
        // extrusão
        p.style = Paint.Style.FILL
        p.color = side
        var i = depth
        while (i >= 1f) {
            c.save(); c.translate(0f, i); c.drawPath(word, p); c.restore()
            i -= 1.5f
        }
        // rosto
        p.shader = LinearGradient(0f, baseline - size * 0.78f, 0f, baseline, top, bottom, Shader.TileMode.CLAMP)
        c.drawPath(word, p)
        p.shader = null
        // brilho em faixa no terço de cima
        c.save()
        c.clipPath(word)
        p.color = 0x55FFFFFF
        c.drawRect(cx - targetW, baseline - size * 0.82f, cx + targetW, baseline - size * 0.52f, p)
        c.restore()
        // traço fino de nanquim por cima, para a letra ficar com cara de desenhada
        ink.strokeWidth = size * 0.035f
        c.drawPath(word, ink)
    }

    private fun fancyText(
        c: Canvas, text: String, cx: Float, baseline: Float, targetW: Float,
        top: Int, bottom: Int, extrude: Int, depth: Float, outline: Int
    ) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.typeface = blackFace
        p.textAlign = Paint.Align.CENTER
        p.textSkewX = -0.12f
        p.textSize = 100f
        val size = 100f * targetW / p.measureText(text)
        p.textSize = size

        p.style = Paint.Style.STROKE
        p.strokeJoin = Paint.Join.ROUND
        p.strokeWidth = size * 0.17f
        p.color = outline
        c.drawText(text, cx, baseline + depth, p)
        c.drawText(text, cx, baseline, p)

        p.style = Paint.Style.FILL
        p.color = extrude
        var i = depth
        while (i >= 1f) {
            c.drawText(text, cx, baseline + i, p)
            i -= 1f
        }
        p.shader = LinearGradient(0f, baseline - size * 0.75f, 0f, baseline, top, bottom, Shader.TileMode.CLAMP)
        c.drawText(text, cx, baseline, p)
    }
}
