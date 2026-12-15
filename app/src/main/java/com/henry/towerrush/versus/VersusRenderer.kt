package com.henry.towerrush.versus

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
import com.henry.towerrush.powerups.PowerUpType
import com.henry.towerrush.ui.ColorUtils
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Desenho do modo 1v1 (tudo em coordenadas de tela). Identidade própria — azul/roxo do
 * jogador × magenta/coral do rival, vidro, auras e partículas — no mesmo estilo do Tower Rush.
 */
class VersusRenderer {
    private val black: Typeface = Typeface.create("sans-serif-black", Typeface.NORMAL)
    private val bold: Typeface = Typeface.create("sans-serif", Typeface.BOLD)
    private val medium: Typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val path = Path()
    private val r1 = RectF()
    private val r2 = RectF()

    // áreas de toque (tela)
    val cardBounds = Array(3) { RectF() }
    val playAgainBounds = RectF()
    val menuBounds = RectF()
    val difficultyBounds = Array(3) { RectF() }
    val startBounds = RectF()
    val closeBounds = RectF()
    val quitBounds = RectF()

    private var cardsVisible = false
    private var resultButtonsActive = false

    fun cardsActive() = cardsVisible
    fun resultActive() = resultButtonsActive

    // ================================================================ partida

    fun draw(canvas: Canvas, e: VersusEngine, now: Long) {
        val l = e.layout
        val w = l.width
        val h = l.height
        val time = now / 1000f
        cardsVisible = false
        resultButtonsActive = false

        drawBackground(canvas, l, time)
        drawSideTints(canvas, l, time)
        e.metrics?.let { m -> platform(canvas, l, m, 0, 0xFF39C6FF.toInt(), time); platform(canvas, l, m, 1, 0xFFFF4F9A.toInt(), time) }
        drawSide(canvas, e, e.player, 0, time)
        drawSide(canvas, e, e.bot, 1, time)
        drawDivider(canvas, l, time)

        drawHud(canvas, e, now, time)

        if (e.botEvent != null) drawBotBubble(canvas, e, time)
        e.botWizard.draw(canvas)
        if (e.playerEvent != null) drawPlayerCards(canvas, e, time)
        e.playerWizard.draw(canvas)

        if (e.phase == VersusEngine.Phase.COUNTDOWN) drawCountdown(canvas, e, w, h)
        if (e.phase == VersusEngine.Phase.FINISHED && e.phaseT > RESULT_DELAY) {
            drawResult(canvas, e, time)
            // vencedor e perdedor por cima do painel
            e.playerWizard.draw(canvas)
            e.botWizard.draw(canvas)
        }
    }

    private var bgShader: Shader? = null
    private var bgH = 0f
    private val bxy = FloatArray(3)

    /** Fundo próprio do duelo: noite mágica azul/roxa com auroras ciano (jogador) e magenta (rival). */
    private fun drawBackground(canvas: Canvas, l: VersusLayout, time: Float) {
        val w = l.width
        val h = l.height
        if (bgShader == null || bgH != h) {
            bgH = h
            bgShader = LinearGradient(0f, 0f, 0f, h,
                intArrayOf(0xFF0E0A33.toInt(), 0xFF22145E.toInt(), 0xFF46207F.toInt(), 0xFF7A2A86.toInt()),
                floatArrayOf(0f, 0.35f, 0.72f, 1f), Shader.TileMode.CLAMP)
        }
        fill.shader = bgShader
        canvas.drawRect(0f, 0f, w, h, fill)
        val p = 0.85f + 0.15f * sin(time * 0.7f)
        fill.shader = RadialGradient(w * 0.12f, h * 0.42f, w * 0.75f, intArrayOf(ColorUtils.withAlpha(0xFF26C6FF.toInt(), (70 * p).toInt()), 0x0026C6FF), null, Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, w, h, fill)
        fill.shader = RadialGradient(w * 0.88f, h * 0.5f, w * 0.75f, intArrayOf(ColorUtils.withAlpha(0xFFFF3D9A.toInt(), (70 * (1.7f - p)).toInt()), 0x00FF3D9A), null, Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, w, h, fill)
        fill.shader = null
        // estrelas
        for (i in 0 until 40) {
            val sx = ((i * 0.6180339f) % 1f) * w
            val sy = ((i * 0.3819f + (i % 7) * 0.091f) % 1f) * h * 0.85f
            val tw = 0.5f + 0.5f * sin(time * (1.3f + i % 5 * 0.4f) + i)
            fill.color = ColorUtils.withAlpha(Color.WHITE, (40 + 150 * tw).toInt())
            canvas.drawCircle(sx, sy, (1.2f + (i % 3)) * l.u, fill)
        }
    }

    /** Plataforma flutuante sob cada torre (com aura da cor do participante). */
    private fun platform(canvas: Canvas, l: VersusLayout, m: WorldMetrics, side: Int, color: Int, time: Float) {
        l.baseScreen(side, m, bxy)
        val cx = bxy[0]
        val cy = bxy[1] + sin(time * 1.2f + side) * 3f * l.u
        val rw = bxy[2] * 0.62f
        val rh = rw * 0.36f
        fill.shader = RadialGradient(cx, cy, rw * 1.3f, intArrayOf(ColorUtils.withAlpha(color, 110), ColorUtils.withAlpha(color, 0)), null, Shader.TileMode.CLAMP)
        canvas.drawCircle(cx, cy, rw * 1.3f, fill)
        // rocha
        path.reset()
        path.moveTo(cx - rw, cy)
        path.quadTo(cx - rw * 0.5f, cy + rh * 2.6f, cx, cy + rh * 3.2f)
        path.quadTo(cx + rw * 0.5f, cy + rh * 2.6f, cx + rw, cy)
        path.close()
        fill.shader = LinearGradient(0f, cy, 0f, cy + rh * 3.2f, 0xFF3A2470.toInt(), 0xFF140A33.toInt(), Shader.TileMode.CLAMP)
        canvas.drawPath(path, fill)
        // topo
        r2.set(cx - rw, cy - rh, cx + rw, cy + rh)
        fill.shader = LinearGradient(0f, cy - rh, 0f, cy + rh, 0xFF7C5BD6.toInt(), 0xFF3E2A8A.toInt(), Shader.TileMode.CLAMP)
        canvas.drawOval(r2, fill)
        fill.shader = null
        stroke.color = ColorUtils.withAlpha(color, 200); stroke.strokeWidth = 3f * l.u
        canvas.drawOval(r2, stroke)
        // runas girando
        for (i in 0 until 6) {
            val a = time * 0.8f + i * (PI.toFloat() / 3f)
            val px = cx + kotlin.math.cos(a) * rw * 0.8f
            val py = cy + sin(a) * rh * 0.8f
            fill.color = ColorUtils.withAlpha(color, (120 + 100 * sin(time * 3f + i)).toInt().coerceIn(0, 255))
            canvas.drawCircle(px, py, 3.5f * l.u, fill)
        }
    }

    /** Leve identidade de cor em cada metade (azul do jogador × magenta do rival). */
    private fun drawSideTints(canvas: Canvas, l: VersusLayout, time: Float) {
        val h = l.height
        fill.shader = LinearGradient(0f, l.areaTop, 0f, h, 0x00000000, 0x3326C6FF, Shader.TileMode.CLAMP)
        canvas.drawRect(0f, l.areaTop, l.width / 2f, h, fill)
        fill.shader = LinearGradient(0f, l.areaTop, 0f, h, 0x00000000, 0x33FF3D9A, Shader.TileMode.CLAMP)
        canvas.drawRect(l.width / 2f, l.areaTop, l.width, h, fill)
        fill.shader = null
    }

    private fun drawDivider(canvas: Canvas, l: VersusLayout, time: Float) {
        val cx = l.width / 2f
        val top = l.hudBottom + 10f * l.u
        fill.shader = LinearGradient(0f, top, 0f, l.height, intArrayOf(0x00FFFFFF, 0x66E3C8FF, 0x22FFFFFF), null, Shader.TileMode.CLAMP)
        canvas.drawRect(cx - 1.5f * l.u, top, cx + 1.5f * l.u, l.height, fill)
        fill.shader = null
        // faíscas subindo pela divisória
        for (i in 0 until 6) {
            val p = ((time * 0.18f + i / 6f) % 1f)
            val y = l.height - p * (l.height - top)
            fill.color = ColorUtils.withAlpha(if (i % 2 == 0) 0xFF7BE8FF.toInt() else 0xFFFF9BE0.toInt(), (200 * sin(p * PI).toFloat()).toInt())
            canvas.drawCircle(cx + sin(time * 2f + i) * 5f * l.u, y, 3.2f * l.u, fill)
        }
    }

    private fun drawSide(canvas: Canvas, e: VersusEngine, b: Builder, side: Int, time: Float) {
        val l = e.layout
        canvas.save()
        canvas.clipRect(l.sideLeft(side), l.hudBottom, l.sideRight(side), l.height)
        canvas.save()
        l.applyWorld(canvas, side)
        b.tower.drawWithMoving(canvas, b.moving, l.viewTop(side), l.viewBottom(side))
        b.effects.draw(canvas)
        canvas.restore()

        val now = SystemClock.uptimeMillis()
        if (b.fogT > 0f) drawFog(canvas, e, b, side, time)
        if (VersusCurse.WOBBLE in b.activeCurses) drawWobbleHint(canvas, e, b, side, time)
        if (VersusCurse.TURBO in b.activeCurses) drawTurboLines(canvas, l, side, time)

        // perdeu uma chance: clarão vermelho na metade
        val lost = (now - b.heartLostAtMs) / 1000f
        if (b.heartLostAtMs > 0L && lost < 0.7f) {
            val a = (1f - lost / 0.7f)
            fill.shader = RadialGradient(
                l.sideCenterX(side), l.height * 0.6f, l.width * 0.55f,
                intArrayOf(0x00FF2050, ColorUtils.withAlpha(0xFFFF2050.toInt(), (150 * a).toInt())), floatArrayOf(0.45f, 1f),
                Shader.TileMode.CLAMP
            )
            canvas.drawRect(l.sideLeft(side), l.hudBottom, l.sideRight(side), l.height, fill)
            fill.shader = null
        }
        // atingido por maldição: clarão da cor da maldição + nome
        val hit = (now - b.curseHitAtMs) / 1000f
        val c = b.lastCurse
        if (c != null && b.curseHitAtMs > 0L && hit < 1.6f) {
            val a = if (hit < 0.25f) hit / 0.25f else (1f - (hit - 0.25f) / 1.35f)
            fill.color = ColorUtils.withAlpha(c.color, (70 * a).toInt().coerceIn(0, 255))
            canvas.drawRect(l.sideLeft(side), l.hudBottom, l.sideRight(side), l.height, fill)
            val cy = l.areaTop + (l.areaBottom - l.areaTop) * 0.36f
            val pop = 1f + 0.25f * max(0f, 1f - hit / 0.3f)
            canvas.save()
            canvas.scale(pop, pop, l.sideCenterX(side), cy)
            banner(canvas, "${c.icon} ${c.title}!", l.sideCenterX(side), cy, (l.width / 2f) - 40f * l.u, c.color, (255 * a.coerceIn(0f, 1f)).toInt(), l.u)
            canvas.restore()
        }
        canvas.restore()
    }

    /** Névoa: cobre a pilha e embaça a faixa do bloco, sem escondê-lo. */
    private fun drawFog(canvas: Canvas, e: VersusEngine, b: Builder, side: Int, time: Float) {
        val l = e.layout
        val fade = min(1f, min(b.fogT / 0.8f, (VersusRules.FOG_SECONDS - b.fogT) / 0.6f + 0.001f)).coerceIn(0f, 1f)
        val left = l.sideLeft(side)
        val ww = l.width / 2f
        val mv = b.moving
        val bandY = if (mv != null) l.worldToScreenY(side, mv.ay) else l.areaTop + (l.areaBottom - l.areaTop) * 0.4f
        for (i in 0 until 9) {
            val phase = time * (0.05f + i * 0.013f) + i * 0.37f
            val x = left + ((phase % 1f) * 1.4f - 0.2f) * ww
            val baseY = if (i < 5) bandY + (0.12f + i * 0.13f) * (l.areaBottom - bandY) else bandY + (i - 6) * 40f * l.u
            val y = baseY + sin(time * 0.8f + i) * 18f * l.u
            val r = (if (i < 5) 150f else 105f) * l.u * (0.85f + 0.15f * sin(time + i))
            val alpha = ((if (i < 5) 215 else 120) * fade).toInt()
            fill.shader = RadialGradient(
                x, y, r, intArrayOf(ColorUtils.withAlpha(0xFFEBDDFF.toInt(), alpha), ColorUtils.withAlpha(0xFFB88CFF.toInt(), alpha / 2), 0x00B88CFF),
                floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP
            )
            canvas.drawCircle(x, y, r, fill)
        }
        fill.shader = null
    }

    private fun drawWobbleHint(canvas: Canvas, e: VersusEngine, b: Builder, side: Int, time: Float) {
        val mv = b.moving ?: return
        val l = e.layout
        val x = l.worldToScreenX(side, mv.ax + mv.width * IsoHelper.ux * 0.5f)
        val y = l.worldToScreenY(side, mv.ay) - 40f * l.u
        stroke.color = ColorUtils.withAlpha(0xFF3DE7FF.toInt(), 200)
        stroke.strokeWidth = 4f * l.u
        canvas.save()
        canvas.rotate(time * 360f, x, y)
        r1.set(x - 18f * l.u, y - 18f * l.u, x + 18f * l.u, y + 18f * l.u)
        canvas.drawArc(r1, 0f, 250f, false, stroke)
        canvas.restore()
    }

    private fun drawTurboLines(canvas: Canvas, l: VersusLayout, side: Int, time: Float) {
        stroke.strokeWidth = 3f * l.u
        val left = l.sideLeft(side)
        for (i in 0 until 7) {
            val y = l.areaTop + ((i * 0.137f + time * 0.07f) % 1f) * (l.areaBottom - l.areaTop)
            val x = left + ((time * 1.7f + i * 0.31f) % 1f) * l.width / 2f
            stroke.color = ColorUtils.withAlpha(0xFFFFC23D.toInt(), 110)
            canvas.drawLine(x, y, x - 60f * l.u, y, stroke)
        }
    }

    // ================================================================ HUD

    private fun drawHud(canvas: Canvas, e: VersusEngine, now: Long, time: Float) {
        val l = e.layout
        val u = l.u
        val lead = VersusRules.leader(e.player.hearts, e.player.height, e.bot.hearts, e.bot.height)
        val gap = 62f * u
        val top = l.hudTop
        val bottom = l.hudTop + 130f * u
        r1.set(l.safeLeft + 14f * u, top, l.width / 2f - gap / 2f, bottom)
        panel(canvas, e, e.player, r1, "VOCÊ", 0xFF39C6FF.toInt(), lead == -1, now, time, u)
        r1.set(l.width / 2f + gap / 2f, top, l.width - l.safeRight - 14f * u, bottom)
        panel(canvas, e, e.bot, r1, "BOT · ${e.difficulty.label}", 0xFFFF4F9A.toInt(), lead == 1, now, time, u)

        // selo VS
        val cx = l.width / 2f
        val cy = top + 65f * u
        fill.shader = RadialGradient(cx, cy, 70f * u, intArrayOf(0xAAFFFFFF.toInt(), 0x00FFFFFF), null, Shader.TileMode.CLAMP)
        canvas.drawCircle(cx, cy, 70f * u, fill)
        fill.shader = LinearGradient(cx - 40f * u, cy - 40f * u, cx + 40f * u, cy + 40f * u, 0xFF4B7BFF.toInt(), 0xFFE0457B.toInt(), Shader.TileMode.CLAMP)
        canvas.drawCircle(cx, cy, 40f * u, fill)
        fill.shader = null
        stroke.color = 0xCCFFFFFF.toInt(); stroke.strokeWidth = 3.5f * u
        canvas.drawCircle(cx, cy, 40f * u, stroke)
        text.typeface = black; text.textSize = 34f * u; text.color = Color.WHITE
        canvas.drawText("VS", cx, cy + 12f * u, text)
        // seta de vantagem
        if (lead != 0) {
            val dir = if (lead == -1) -1f else 1f
            val ax = cx + dir * (48f * u + 6f * u * abs(sin(time * 5f)))
            fill.color = if (lead == -1) 0xFF7BE8FF.toInt() else 0xFFFF9BC8.toInt()
            path.reset()
            path.moveTo(ax + dir * 14f * u, cy)
            path.lineTo(ax, cy - 11f * u)
            path.lineTo(ax, cy + 11f * u)
            path.close()
            canvas.drawPath(path, fill)
        }

        // chips de efeitos ativos sob cada painel
        chips(canvas, e.player, l.safeLeft + 14f * u, bottom + 10f * u, u, time)
        chips(canvas, e.bot, l.width / 2f + gap / 2f, bottom + 10f * u, u, time)

        // sair
        quitBounds.set(l.safeLeft + 14f * u, l.height - l.safeBottom - 76f * u, l.safeLeft + 80f * u, l.height - l.safeBottom - 10f * u)
        if (e.phase != VersusEngine.Phase.FINISHED) {
            glass(canvas, quitBounds, 33f * u, 0x8C150A3A.toInt(), 0x55FFFFFF, u)
            text.typeface = black; text.textSize = 30f * u; text.color = 0xDDFFFFFF.toInt()
            canvas.drawText("✕", quitBounds.centerX(), quitBounds.centerY() + 11f * u, text)
        }
    }

    private fun panel(
        canvas: Canvas, e: VersusEngine, b: Builder, r: RectF, name: String, accent: Int,
        leading: Boolean, now: Long, time: Float, u: Float
    ) {
        val rad = 30f * u
        if (leading) {
            stroke.color = ColorUtils.withAlpha(accent, (110 + 60 * sin(time * 4f)).toInt())
            stroke.strokeWidth = 12f * u
            canvas.drawRoundRect(r, rad, rad, stroke)
        }
        glass(canvas, r, rad, 0xB0150A3A.toInt(), ColorUtils.withAlpha(accent, 200), u)
        // faixa de cor no topo
        fill.shader = LinearGradient(r.left, 0f, r.right, 0f, ColorUtils.withAlpha(accent, 140), 0x00FFFFFF, Shader.TileMode.CLAMP)
        r2.set(r.left + 3f * u, r.top + 3f * u, r.right - 3f * u, r.top + 46f * u)
        canvas.drawRoundRect(r2, rad - 3f * u, rad - 3f * u, fill)
        fill.shader = null

        text.textAlign = Paint.Align.LEFT
        text.typeface = black; text.color = Color.WHITE
        text.textSize = fitSize(name, 27f * u, r.width() - 110f * u)
        canvas.drawText(name, r.left + 20f * u, r.top + 34f * u, text)
        // altura
        text.textAlign = Paint.Align.RIGHT
        text.typeface = bold; text.textSize = 26f * u; text.color = 0xFFFFE27A.toInt()
        canvas.drawText("▲${b.height}", r.right - 18f * u, r.top + 34f * u, text)
        text.textAlign = Paint.Align.CENTER

        // corações
        val n = VersusRules.HEARTS
        val hs = min(26f * u, (r.width() - 40f * u) / (n * 2.6f))
        val lostAgo = (now - b.heartLostAtMs) / 1000f
        for (i in 0 until n) {
            val cx = r.left + 32f * u + hs + i * hs * 2.7f
            val cy = r.top + 88f * u
            val alive = i < b.hearts
            val justLost = !alive && i == b.hearts && b.heartLostAtMs > 0L && lostAgo < 0.9f
            var s = 1f
            var dx = 0f
            if (justLost) {
                s = 1f + 0.5f * max(0f, 1f - lostAgo / 0.35f)
                dx = sin(lostAgo * 60f) * 5f * u * (1f - lostAgo / 0.9f)
            } else if (alive && b.hearts == 1) {
                s = 1f + 0.08f * sin(time * 9f) // última chance: pulsa
            }
            heart(canvas, cx + dx, cy, hs * s, alive, justLost, u)
        }
        // coroa de quem está vencendo
        if (leading) {
            val cx = r.right - 40f * u
            val cy = r.top - 4f * u + sin(time * 3f) * 3f * u
            text.textSize = 34f * u
            canvas.drawText("👑", cx, cy + 10f * u, text)
        }
    }

    private fun heart(canvas: Canvas, cx: Float, cy: Float, s: Float, alive: Boolean, flash: Boolean, u: Float) {
        path.reset()
        path.moveTo(cx, cy + s * 0.9f)
        path.cubicTo(cx - s * 1.5f, cy - s * 0.1f, cx - s * 0.8f, cy - s * 1.25f, cx, cy - s * 0.45f)
        path.cubicTo(cx + s * 0.8f, cy - s * 1.25f, cx + s * 1.5f, cy - s * 0.1f, cx, cy + s * 0.9f)
        path.close()
        if (alive) {
            fill.shader = RadialGradient(cx - s * 0.3f, cy - s * 0.4f, s * 1.6f, 0xFFFF9BB5.toInt(), 0xFFE0234F.toInt(), Shader.TileMode.CLAMP)
            canvas.drawPath(path, fill)
            fill.shader = null
            fill.color = 0x88FFFFFF.toInt()
            canvas.drawCircle(cx - s * 0.45f, cy - s * 0.4f, s * 0.2f, fill)
        } else {
            fill.color = if (flash) 0xFFFF5070.toInt() else 0x55FFFFFF
            canvas.drawPath(path, fill)
            stroke.color = 0x88FFFFFF.toInt(); stroke.strokeWidth = 2f * u
            canvas.drawPath(path, stroke)
            // rachadura
            stroke.color = 0xAA2A0A30.toInt(); stroke.strokeWidth = 2.4f * u
            canvas.drawLine(cx, cy - s * 0.45f, cx - s * 0.2f, cy, stroke)
            canvas.drawLine(cx - s * 0.2f, cy, cx + s * 0.15f, cy + s * 0.35f, stroke)
        }
    }

    private fun chips(canvas: Canvas, b: Builder, left: Float, top: Float, u: Float, time: Float) {
        var x = left
        val hgt = 44f * u
        for (c in VersusCurse.values()) {
            if (c !in b.activeCurses) continue
            x = chip(canvas, x, top, hgt, c.icon, c.color, b.curseFraction(c), u, time, danger = true)
        }
        val pu = b.powerUps
        if (pu.hasSecondChance) x = chip(canvas, x, top, hgt, "💫", 0xFF7BE8FF.toInt(), 1f, u, time, false)
        if (pu.extraShields > 0) x = chip(canvas, x, top, hgt, "🛡️", 0xFF7BE8FF.toInt(), 1f, u, time, false)
        if (pu.isFrozen) x = chip(canvas, x, top, hgt, "❄️", 0xFF7BE8FF.toInt(), pu.freezeTicksRemaining / 300f, u, time, false)
        if (pu.isAutoPerfectActive) chip(canvas, x, top, hgt, "✨", 0xFFFFE27A.toInt(), 1f, u, time, false)
    }

    private fun chip(canvas: Canvas, x: Float, y: Float, h: Float, icon: String, color: Int, frac: Float, u: Float, time: Float, danger: Boolean): Float {
        val w = h * 1.55f
        r2.set(x, y, x + w, y + h)
        glass(canvas, r2, h / 2f, if (danger) 0xC03A0A2E.toInt() else 0xB0102040.toInt(), ColorUtils.withAlpha(color, 220), u)
        // barra de tempo restante
        fill.color = ColorUtils.withAlpha(color, 210)
        r1.set(x + h * 0.3f, y + h - 6f * u, x + h * 0.3f + (w - h * 0.6f) * frac.coerceIn(0f, 1f), y + h - 3f * u)
        canvas.drawRoundRect(r1, 2f * u, 2f * u, fill)
        text.textSize = h * 0.5f
        val bob = if (danger) sin(time * 6f) * 1.5f * u else 0f
        canvas.drawText(icon, x + w / 2f, y + h * 0.62f + bob, text)
        return x + w + 8f * u
    }

    // ================================================================ cartas

    private fun drawPlayerCards(canvas: Canvas, e: VersusEngine, time: Float) {
        val ev = e.playerEvent ?: return
        val l = e.layout
        val u = l.u
        val wz = e.playerWizard
        val alpha = if (ev.chosen < 0) wz.cardsAlpha else (1f - (ev.t - ev.chosenT - 0.35f) / 0.6f).coerceIn(0f, 1f)
        if (alpha <= 0.01f) return
        cardsVisible = ev.chosen < 0 && wz.acceptingChoice
        val curse = ev.kind == EventKind.CURSE
        val left = l.safeLeft + 16f * u
        val right = l.width / 2f - 12f * u
        val top = e.cardsTop()
        val accent = if (curse) 0xFFFF3D7A.toInt() else 0xFFFFE27A.toInt()

        canvas.saveLayerAlpha(0f, 0f, l.width, l.height, (alpha * 255).toInt())
        canvas.translate(0f, (1f - alpha) * 30f * u)
        // escurece a metade do jogador para destacar a escolha
        fill.color = 0x88100428.toInt()
        canvas.drawRect(0f, l.hudBottom + 60f * u, l.width / 2f, l.height, fill)

        // título
        r1.set(left, top, right, top + 76f * u)
        glass(canvas, r1, 26f * u, if (curse) 0xEE4A0624.toInt() else 0xEE1D0944.toInt(), accent, u)
        text.typeface = black; text.color = accent
        val title = if (curse) "😈 LANCE UMA MALDIÇÃO!" else "✨ ESCOLHA UM PODER"
        text.textSize = fitSize(title, 30f * u, r1.width() - 30f * u)
        canvas.drawText(title, r1.centerX(), r1.centerY() + 11f * u, text)

        val n = ev.size
        val ch = 150f * u
        val gapY = 16f * u
        var y = top + 96f * u
        for (i in 0 until n) {
            val rect = cardBounds[i]
            rect.set(left, y, right, y + ch)
            val chosen = ev.chosen == i
            val dim = ev.chosen >= 0 && !chosen
            val icon: String; val name: String; val desc: String; val color: Int
            if (curse) {
                val c = ev.curses[i]; icon = c.icon; name = c.title; desc = c.description; color = c.color
            } else {
                val p = ev.powers[i]; icon = powerIcon(p); name = p.title; desc = powerDesc(p); color = powerColor(p)
            }
            canvas.save()
            if (chosen) {
                val pop = 1f + 0.06f * sin(min(1f, (ev.t - ev.chosenT) / 0.25f) * PI.toFloat())
                canvas.scale(pop, pop, rect.centerX(), rect.centerY())
                // energia se concentrando em volta do card
                stroke.color = ColorUtils.withAlpha(color, (160 + 90 * sin(time * 14f)).toInt().coerceIn(0, 255))
                stroke.strokeWidth = 14f * u
                canvas.drawRoundRect(rect, 30f * u, 30f * u, stroke)
            }
            val a = if (dim) 90 else 255
            canvas.saveLayerAlpha(rect.left - 20f * u, rect.top - 20f * u, rect.right + 20f * u, rect.bottom + 20f * u, a)
            // aura
            stroke.color = ColorUtils.withAlpha(color, 70); stroke.strokeWidth = 9f * u
            canvas.drawRoundRect(rect, 30f * u, 30f * u, stroke)
            fill.shader = LinearGradient(rect.left, rect.top, rect.right, rect.bottom,
                ColorUtils.withAlpha(ColorUtils.darken(color, 0.55f), 235), 0xE6140A33.toInt(), Shader.TileMode.CLAMP)
            canvas.drawRoundRect(rect, 30f * u, 30f * u, fill)
            fill.shader = null
            stroke.color = ColorUtils.withAlpha(color, 230); stroke.strokeWidth = 3f * u
            canvas.drawRoundRect(rect, 30f * u, 30f * u, stroke)
            // brilho de vidro
            fill.color = 0x1AFFFFFF
            r2.set(rect.left + 6f * u, rect.top + 5f * u, rect.right - 6f * u, rect.top + ch * 0.42f)
            canvas.drawRoundRect(r2, 24f * u, 24f * u, fill)
            // ícone
            val ix = rect.left + 62f * u
            val iy = rect.centerY()
            fill.shader = RadialGradient(ix, iy, 46f * u, intArrayOf(ColorUtils.withAlpha(color, 150), ColorUtils.withAlpha(color, 0)), null, Shader.TileMode.CLAMP)
            canvas.drawCircle(ix, iy, 46f * u, fill)
            fill.shader = null
            text.textSize = 44f * u
            canvas.drawText(icon, ix, iy + 15f * u, text)
            // textos
            val tx = rect.left + 120f * u
            val maxW = rect.right - tx - 18f * u
            text.textAlign = Paint.Align.LEFT
            text.typeface = black; text.color = Color.WHITE
            text.textSize = fitSize(name, 31f * u, maxW)
            canvas.drawText(name, tx, rect.top + 52f * u, text)
            text.typeface = medium; text.color = 0xFFE6DBFF.toInt(); text.textSize = 22f * u
            wrapLeft(canvas, desc, tx, rect.top + 86f * u, maxW, 27f * u, 2)
            text.textAlign = Paint.Align.CENTER
            canvas.restore()
            canvas.restore()
            y += ch + gapY
        }
        // tempo para escolher
        if (ev.chosen < 0 && wz.acceptingChoice) {
            val remain = (1f - ev.t / VersusRules.CHOICE_SECONDS).coerceIn(0f, 1f)
            r1.set(left + 20f * u, y + 4f * u, right - 20f * u, y + 14f * u)
            fill.color = 0x44FFFFFF
            canvas.drawRoundRect(r1, 5f * u, 5f * u, fill)
            r1.right = r1.left + r1.width() * remain
            fill.color = accent
            canvas.drawRoundRect(r1, 5f * u, 5f * u, fill)
        } else if (ev.chosen >= 0 && curse) {
            text.typeface = bold; text.textSize = 24f * u; text.color = 0xFFFFD4E0.toInt()
            canvas.drawText("Preparando o ataque...", (left + right) / 2f, y + 24f * u, text)
        }
        canvas.restore()
    }

    /** Balão do bot escolhendo (cartas viradas, depois revela a escolhida). */
    private fun drawBotBubble(canvas: Canvas, e: VersusEngine, time: Float) {
        val ev = e.botEvent ?: return
        val l = e.layout
        val u = l.u
        val curse = ev.kind == EventKind.CURSE
        val cx = l.width * 0.75f
        val top = e.cardsTop() + 40f * u
        val bw = l.width / 2f - 60f * u
        val appear = (ev.t / 0.4f).coerceIn(0f, 1f)
        val fadeOut = if (ev.chosen >= 0) (1f - (ev.t - ev.chosenT - 1.2f) / 0.5f).coerceIn(0f, 1f) else 1f
        val a = appear * fadeOut
        if (a <= 0.01f) return
        canvas.saveLayerAlpha(0f, 0f, l.width, l.height, (a * 255).toInt())
        val accent = if (curse) 0xFFFF3D7A.toInt() else 0xFFFFE27A.toInt()
        r1.set(cx - bw / 2f, top, cx + bw / 2f, top + 200f * u)
        glass(canvas, r1, 28f * u, 0xE0200A3A.toInt(), accent, u)
        text.typeface = black; text.color = accent
        val label = if (ev.chosen < 0) {
            val dots = ".".repeat(1 + ((time * 3f).toInt() % 3))
            (if (curse) "😈 Escolhendo maldição" else "🔮 Escolhendo poder") + dots
        } else if (curse) "😈 Maldição a caminho!" else "✨ Poder escolhido!"
        text.textSize = fitSize(label, 25f * u, bw - 30f * u)
        canvas.drawText(label, cx, top + 42f * u, text)
        val n = ev.size
        val cw = (bw - 40f * u - (n - 1) * 12f * u) / n
        for (i in 0 until n) {
            val x = r1.left + 20f * u + i * (cw + 12f * u)
            r2.set(x, top + 62f * u, x + cw, top + 182f * u)
            val chosen = ev.chosen == i
            val hover = ev.chosen < 0 && ((time * 2.2f).toInt() % n) == i
            val lift = if (hover) -6f * u else 0f
            r2.offset(0f, lift)
            if (chosen) {
                val color = if (curse) ev.curses[i].color else powerColor(ev.powers[i])
                stroke.color = ColorUtils.withAlpha(color, 200); stroke.strokeWidth = 8f * u
                canvas.drawRoundRect(r2, 18f * u, 18f * u, stroke)
                fill.color = ColorUtils.withAlpha(ColorUtils.darken(color, 0.5f), 240)
                canvas.drawRoundRect(r2, 18f * u, 18f * u, fill)
                text.textSize = 40f * u
                canvas.drawText(if (curse) ev.curses[i].icon else powerIcon(ev.powers[i]), r2.centerX(), r2.centerY() + 4f * u, text)
                text.typeface = bold; text.color = Color.WHITE
                val nm = if (curse) ev.curses[i].title else ev.powers[i].title
                text.textSize = fitSize(nm, 18f * u, cw - 8f * u)
                canvas.drawText(nm, r2.centerX(), r2.bottom - 14f * u, text)
            } else {
                fill.shader = LinearGradient(r2.left, r2.top, r2.right, r2.bottom, 0xFF3A1670.toInt(), 0xFF1A0A3A.toInt(), Shader.TileMode.CLAMP)
                canvas.drawRoundRect(r2, 18f * u, 18f * u, fill)
                fill.shader = null
                stroke.color = if (ev.chosen >= 0) 0x33FFFFFF else 0x88FFFFFF.toInt(); stroke.strokeWidth = 2.5f * u
                canvas.drawRoundRect(r2, 18f * u, 18f * u, stroke)
                text.typeface = black; text.textSize = 40f * u; text.color = if (ev.chosen >= 0) 0x44FFFFFF else 0xCCFFFFFF.toInt()
                canvas.drawText("?", r2.centerX(), r2.centerY() + 14f * u, text)
            }
        }
        canvas.restore()
    }

    // ================================================================ contagem e resultado

    private fun drawCountdown(canvas: Canvas, e: VersusEngine, w: Float, h: Float) {
        val t = e.phaseT
        val u = e.layout.u
        val step = (t / (VersusEngine.COUNTDOWN_SECONDS / 4f)).toInt().coerceIn(0, 3)
        val local = (t % (VersusEngine.COUNTDOWN_SECONDS / 4f)) / (VersusEngine.COUNTDOWN_SECONDS / 4f)
        val label = arrayOf("3", "2", "1", "LUTEM!")[step]
        val s = 1.4f - 0.4f * min(1f, local * 3f)
        val a = (if (local < 0.75f) 255 else (255 * (1f - (local - 0.75f) / 0.25f)).toInt()).coerceIn(0, 255)
        val cy = e.layout.areaTop + (e.layout.areaBottom - e.layout.areaTop) * 0.3f
        canvas.save()
        canvas.scale(s, s, w / 2f, cy)
        fill.shader = RadialGradient(w / 2f, cy, 220f * u, intArrayOf(ColorUtils.withAlpha(0xFFB17EFF.toInt(), a / 2), 0x00B17EFF), null, Shader.TileMode.CLAMP)
        canvas.drawCircle(w / 2f, cy, 220f * u, fill)
        fill.shader = null
        bigText(canvas, label, w / 2f, cy + 40f * u, if (step == 3) 120f * u else 170f * u, 0xFFFFFFFF.toInt(), 0xFFFFC2F0.toInt(), a)
        canvas.restore()
    }

    private fun drawResult(canvas: Canvas, e: VersusEngine, time: Float) {
        val l = e.layout
        val u = l.u
        val w = l.width
        val h = l.height
        val t = e.phaseT - RESULT_DELAY
        val enter = easeOutBack((t / 0.55f).coerceIn(0f, 1f))
        val a = (t / 0.35f).coerceIn(0f, 1f)
        resultButtonsActive = t > 0.6f

        // fundo mágico: gradiente + aura
        fill.shader = LinearGradient(0f, 0f, 0f, h,
            intArrayOf(ColorUtils.withAlpha(0xFF160A3D.toInt(), (200 * a).toInt()), ColorUtils.withAlpha(0xFF3B0F5C.toInt(), (215 * a).toInt()), ColorUtils.withAlpha(0xFF7A1A63.toInt(), (225 * a).toInt())),
            null, Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, w, h, fill)
        val won = e.playerWon
        val auraColor = if (won) 0xFFFFD36B.toInt() else 0xFF7B9BFF.toInt()
        val cardTop = max(l.wizardFeetY + 70f * u, h * 0.30f)
        fill.shader = RadialGradient(w / 2f, cardTop + 60f * u, w * 0.7f, intArrayOf(ColorUtils.withAlpha(auraColor, (120 * a).toInt()), 0x00000000), null, Shader.TileMode.CLAMP)
        canvas.drawCircle(w / 2f, cardTop + 60f * u, w * 0.7f, fill)
        fill.shader = null
        // raios girando
        canvas.save()
        canvas.rotate(time * 8f, w / 2f, cardTop + 60f * u)
        fill.color = ColorUtils.withAlpha(auraColor, (28 * a).toInt())
        for (i in 0 until 12) {
            canvas.rotate(30f, w / 2f, cardTop + 60f * u)
            path.reset()
            path.moveTo(w / 2f, cardTop + 60f * u)
            path.lineTo(w / 2f - 60f * u, cardTop + 60f * u - h)
            path.lineTo(w / 2f + 60f * u, cardTop + 60f * u - h)
            path.close()
            canvas.drawPath(path, fill)
        }
        canvas.restore()
        // partículas
        for (i in 0 until 24) {
            val px = ((i * 0.618f + time * 0.02f * (1 + i % 3)) % 1f) * w
            val py = h - ((time * 0.05f + i * 0.13f) % 1f) * h
            fill.color = ColorUtils.withAlpha(if (i % 3 == 0) 0xFFFFE27A.toInt() else 0xFFFFFFFF.toInt(), (160 * a * (0.5f + 0.5f * sin(time * 3f + i))).toInt())
            canvas.drawCircle(px, py, (2f + i % 3) * u, fill)
        }

        canvas.save()
        val cx = w / 2f
        canvas.translate(0f, (1f - enter) * 80f * u)
        canvas.scale(0.85f + 0.15f * enter, 0.85f + 0.15f * enter, cx, cardTop + 300f * u)
        canvas.saveLayerAlpha(0f, 0f, w, h, (255 * a).toInt())

        // título
        val title = if (won) "VITÓRIA!" else "DERROTA"
        bigText(canvas, title, cx, cardTop + 90f * u, 112f * u,
            if (won) 0xFFFFF4B8.toInt() else 0xFFE9E1FF.toInt(), if (won) 0xFFFFB02E.toInt() else 0xFF9B7BFF.toInt(), 255)
        text.typeface = bold; text.textSize = 28f * u; text.color = 0xFFF2E8FF.toInt()
        canvas.drawText(if (won) "Seu mago venceu o duelo!" else "O mago rival venceu desta vez...", cx, cardTop + 140f * u, text)

        // card de estatísticas (vidro)
        val cw = min(w - 60f * u, 820f * u)
        r1.set(cx - cw / 2f, cardTop + 170f * u, cx + cw / 2f, cardTop + 470f * u)
        stroke.color = ColorUtils.withAlpha(auraColor, 90); stroke.strokeWidth = 12f * u
        canvas.drawRoundRect(r1, 40f * u, 40f * u, stroke)
        glass(canvas, r1, 40f * u, 0xB01A0C40.toInt(), 0x88FFFFFF.toInt(), u)
        val colW = cw / 2f
        statColumn(canvas, e.player, "VOCÊ", 0xFF39C6FF.toInt(), r1.left + colW / 2f, r1.top, won, u)
        statColumn(canvas, e.bot, "BOT · ${e.difficulty.label}", 0xFFFF4F9A.toInt(), r1.right - colW / 2f, r1.top, !won, u)
        stroke.color = 0x33FFFFFF; stroke.strokeWidth = 2f * u
        canvas.drawLine(cx, r1.top + 30f * u, cx, r1.bottom - 30f * u, stroke)

        var by = r1.bottom + 40f * u
        if (e.reward > 0) {
            r2.set(cx - 130f * u, by, cx + 130f * u, by + 60f * u)
            glass(canvas, r2, 30f * u, 0xC03A2A08.toInt(), 0xFFFFE27A.toInt(), u)
            text.typeface = black; text.textSize = 30f * u; text.color = 0xFFFFE27A.toInt()
            canvas.drawText("+${e.reward} 💎", cx, r2.centerY() + 11f * u, text)
            by += 84f * u
        }
        // botões
        playAgainBounds.set(cx - 260f * u, by, cx + 260f * u, by + 110f * u)
        stroke.color = 0x66FF7AD9; stroke.strokeWidth = 14f * u
        canvas.drawRoundRect(playAgainBounds, 55f * u, 55f * u, stroke)
        fill.shader = LinearGradient(playAgainBounds.left, 0f, playAgainBounds.right, 0f, 0xFFFF4FA3.toInt(), 0xFF9B4DFF.toInt(), Shader.TileMode.CLAMP)
        canvas.drawRoundRect(playAgainBounds, 55f * u, 55f * u, fill)
        fill.shader = null
        stroke.color = 0xCCFFFFFF.toInt(); stroke.strokeWidth = 3f * u
        canvas.drawRoundRect(playAgainBounds, 55f * u, 55f * u, stroke)
        text.typeface = black; text.textSize = 38f * u; text.color = Color.WHITE
        canvas.drawText("⚔ REVANCHE", cx, playAgainBounds.centerY() + 13f * u, text)
        menuBounds.set(cx - 170f * u, playAgainBounds.bottom + 24f * u, cx + 170f * u, playAgainBounds.bottom + 104f * u)
        glass(canvas, menuBounds, 40f * u, 0x80FFFFFF.toInt() and 0x55FFFFFF, 0x88FFFFFF.toInt(), u)
        text.typeface = bold; text.textSize = 30f * u
        canvas.drawText("MENU", cx, menuBounds.centerY() + 11f * u, text)

        canvas.restore()
        canvas.restore()
        // os botões se movem com a animação de entrada: compensa as áreas de toque
        val dy = (1f - enter) * 80f * u
        playAgainBounds.offset(0f, dy); menuBounds.offset(0f, dy)
    }

    private fun statColumn(canvas: Canvas, b: Builder, name: String, accent: Int, cx: Float, top: Float, winner: Boolean, u: Float) {
        text.typeface = black; text.color = accent
        text.textSize = fitSize(name, 30f * u, 330f * u)
        canvas.drawText(name, cx, top + 56f * u, text)
        if (winner) {
            text.textSize = 30f * u
            canvas.drawText("👑", cx, top + 18f * u, text)
        }
        for (i in 0 until VersusRules.HEARTS) {
            heart(canvas, cx - 56f * u + i * 56f * u, top + 104f * u, 20f * u, i < b.hearts, false, u)
        }
        val errors = VersusRules.HEARTS - b.hearts
        row(canvas, "Erros", "$errors/${VersusRules.HEARTS}", cx, top + 172f * u, u)
        row(canvas, "Altura", "${b.height}", cx, top + 220f * u, u)
        row(canvas, "Perfeitos", "${b.perfects}", cx, top + 268f * u, u)
    }

    private fun row(canvas: Canvas, label: String, value: String, cx: Float, y: Float, u: Float) {
        text.textAlign = Paint.Align.RIGHT
        text.typeface = medium; text.textSize = 25f * u; text.color = 0xFFD9CCFF.toInt()
        canvas.drawText(label, cx + 10f * u, y, text)
        text.textAlign = Paint.Align.LEFT
        text.typeface = black; text.textSize = 28f * u; text.color = Color.WHITE
        canvas.drawText(value, cx + 26f * u, y, text)
        text.textAlign = Paint.Align.CENTER
    }

    // ================================================================ escolha de dificuldade

    /** [panelTopOut] recebe o topo do painel (o GameView posiciona os magos acima dele). */
    fun drawSetup(canvas: Canvas, l: VersusLayout, selected: Difficulty, time: Float) {
        val u = l.u
        val w = l.width
        val h = l.height
        fill.color = 0x66100428
        canvas.drawRect(0f, 0f, w, h, fill)
        val cx = w / 2f
        val pw = min(w - 50f * u, 860f * u)
        val top = setupPanelTop(l)
        r1.set(cx - pw / 2f, top, cx + pw / 2f, top + 900f * u)
        stroke.color = 0x55B17EFF; stroke.strokeWidth = 14f * u
        canvas.drawRoundRect(r1, 46f * u, 46f * u, stroke)
        glass(canvas, r1, 46f * u, 0xD01A0C40.toInt(), 0x88FFFFFF.toInt(), u)
        closeBounds.set(r1.right - 96f * u, r1.top + 22f * u, r1.right - 22f * u, r1.top + 96f * u)
        glass(canvas, closeBounds, 37f * u, 0x40FFFFFF, 0x66FFFFFF, u)
        text.typeface = black; text.textSize = 32f * u; text.color = Color.WHITE
        canvas.drawText("✕", closeBounds.centerX(), closeBounds.centerY() + 12f * u, text)

        bigText(canvas, "DUELO DE MAGOS", cx, r1.top + 120f * u, 74f * u, 0xFFFFFFFF.toInt(), 0xFFFFA8E8.toInt(), 255)
        text.typeface = bold; text.textSize = 27f * u; text.color = 0xFFE3D4FF.toInt()
        canvas.drawText("1 VS 1 · Quem errar 3 vezes primeiro perde", cx, r1.top + 172f * u, text)
        text.typeface = medium; text.textSize = 23f * u; text.color = 0xFFCDBBFF.toInt()
        canvas.drawText("Na 2ª aparição do mago, lance maldições no rival!", cx, r1.top + 210f * u, text)

        text.typeface = black; text.textSize = 26f * u; text.color = 0xFFFFE27A.toInt()
        canvas.drawText("DIFICULDADE DO BOT", cx, r1.top + 276f * u, text)
        val gap = 18f * u
        val cw = (pw - 60f * u - 2 * gap) / 3f
        val colors = intArrayOf(0xFF4BE3A0.toInt(), 0xFF7BB8FF.toInt(), 0xFFFF5A7A.toInt())
        for (i in 0 until 3) {
            val d = Difficulty.values()[i]
            val rect = difficultyBounds[i]
            val x = r1.left + 30f * u + i * (cw + gap)
            rect.set(x, r1.top + 300f * u, x + cw, r1.top + 600f * u)
            val sel = d == selected
            val c = colors[i]
            if (sel) {
                stroke.color = ColorUtils.withAlpha(c, (150 + 70 * sin(time * 5f)).toInt()); stroke.strokeWidth = 12f * u
                canvas.drawRoundRect(rect, 30f * u, 30f * u, stroke)
            }
            fill.shader = LinearGradient(0f, rect.top, 0f, rect.bottom,
                ColorUtils.withAlpha(ColorUtils.darken(c, 0.45f), if (sel) 245 else 150), 0xE0140A33.toInt(), Shader.TileMode.CLAMP)
            canvas.drawRoundRect(rect, 30f * u, 30f * u, fill)
            fill.shader = null
            stroke.color = if (sel) c else 0x55FFFFFF; stroke.strokeWidth = 3f * u
            canvas.drawRoundRect(rect, 30f * u, 30f * u, stroke)
            text.textSize = 60f * u
            canvas.drawText(d.icon, rect.centerX(), rect.top + 92f * u, text)
            text.typeface = black; text.textSize = fitSize(d.label, 36f * u, cw - 20f * u); text.color = Color.WHITE
            canvas.drawText(d.label, rect.centerX(), rect.top + 160f * u, text)
            text.typeface = medium; text.textSize = 21f * u; text.color = 0xFFE3D4FF.toInt()
            wrapCenter(canvas, d.blurb, rect.centerX(), rect.top + 204f * u, cw - 26f * u, 26f * u)
            if (sel) {
                text.textSize = 30f * u
                canvas.drawText("✔", rect.centerX(), rect.bottom - 18f * u, text)
            }
        }

        startBounds.set(cx - 270f * u, r1.top + 660f * u, cx + 270f * u, r1.top + 780f * u)
        val pulse = 1f + 0.03f * sin(time * 4f)
        canvas.save()
        canvas.scale(pulse, pulse, startBounds.centerX(), startBounds.centerY())
        stroke.color = 0x66FF7AD9; stroke.strokeWidth = 16f * u
        canvas.drawRoundRect(startBounds, 60f * u, 60f * u, stroke)
        fill.shader = LinearGradient(startBounds.left, 0f, startBounds.right, 0f, 0xFF4B7BFF.toInt(), 0xFFFF4FA3.toInt(), Shader.TileMode.CLAMP)
        canvas.drawRoundRect(startBounds, 60f * u, 60f * u, fill)
        fill.shader = null
        stroke.color = 0xDDFFFFFF.toInt(); stroke.strokeWidth = 3f * u
        canvas.drawRoundRect(startBounds, 60f * u, 60f * u, stroke)
        text.typeface = black; text.textSize = 44f * u; text.color = Color.WHITE
        canvas.drawText("⚔ BATALHAR!", cx, startBounds.centerY() + 16f * u, text)
        canvas.restore()

        text.typeface = medium; text.textSize = 22f * u; text.color = 0xFFCDBBFF.toInt()
        wrapCenter(canvas, "Toque para encaixar seus blocos. Errou o bloco inteiro? Perde uma chance ❤", cx, r1.top + 840f * u, pw - 80f * u, 28f * u)
    }

    fun setupPanelTop(l: VersusLayout): Float = max(l.safeTop + 300f * l.u, (l.height - 900f * l.u) * 0.62f)

    // ================================================================ utilitários

    private fun glass(canvas: Canvas, r: RectF, radius: Float, fillColor: Int, border: Int, u: Float) {
        fill.shader = null
        fill.color = fillColor
        canvas.drawRoundRect(r, radius, radius, fill)
        stroke.color = border
        stroke.strokeWidth = max(1.5f, 2.5f * u)
        canvas.drawRoundRect(r, radius, radius, stroke)
    }

    private fun banner(canvas: Canvas, s: String, cx: Float, cy: Float, maxW: Float, color: Int, alpha: Int, u: Float) {
        text.typeface = black
        text.textSize = fitSize(s, 40f * u, maxW - 40f * u)
        val tw = text.measureText(s)
        r2.set(cx - tw / 2f - 24f * u, cy - 40f * u, cx + tw / 2f + 24f * u, cy + 26f * u)
        fill.color = ColorUtils.withAlpha(0xFF1A0630.toInt(), (alpha * 0.85f).toInt())
        canvas.drawRoundRect(r2, 30f * u, 30f * u, fill)
        stroke.color = ColorUtils.withAlpha(color, alpha); stroke.strokeWidth = 3f * u
        canvas.drawRoundRect(r2, 30f * u, 30f * u, stroke)
        text.color = ColorUtils.withAlpha(Color.WHITE, alpha)
        canvas.drawText(s, cx, cy + 4f * u, text)
    }

    private fun bigText(canvas: Canvas, s: String, cx: Float, baseline: Float, size: Float, top: Int, bottom: Int, alpha: Int) {
        text.typeface = black
        text.textSize = size
        text.textSkewX = -0.1f
        text.style = Paint.Style.STROKE
        text.strokeJoin = Paint.Join.ROUND
        text.strokeWidth = size * 0.16f
        text.color = ColorUtils.withAlpha(0xFF2A0B52.toInt(), alpha)
        canvas.drawText(s, cx, baseline + size * 0.06f, text)
        canvas.drawText(s, cx, baseline, text)
        text.style = Paint.Style.FILL
        text.shader = LinearGradient(0f, baseline - size * 0.75f, 0f, baseline, top, bottom, Shader.TileMode.CLAMP)
        text.alpha = alpha
        canvas.drawText(s, cx, baseline, text)
        text.shader = null
        text.textSkewX = 0f
        text.alpha = 255
    }

    private fun fitSize(s: String, size: Float, maxW: Float): Float {
        text.textSize = size
        val m = text.measureText(s)
        return if (m > maxW && m > 0f) size * maxW / m else size
    }

    private fun wrapLeft(canvas: Canvas, s: String, x: Float, y: Float, maxW: Float, lineH: Float, maxLines: Int) {
        var line = ""
        var yy = y
        var n = 0
        for (word in s.split(" ")) {
            val test = if (line.isEmpty()) word else "$line $word"
            if (text.measureText(test) > maxW && line.isNotEmpty()) {
                canvas.drawText(line, x, yy, text)
                yy += lineH; n++
                if (n >= maxLines) return
                line = word
            } else line = test
        }
        if (line.isNotEmpty()) canvas.drawText(line, x, yy, text)
    }

    private fun wrapCenter(canvas: Canvas, s: String, cx: Float, y: Float, maxW: Float, lineH: Float) {
        var line = ""
        var yy = y
        for (word in s.split(" ")) {
            val test = if (line.isEmpty()) word else "$line $word"
            if (text.measureText(test) > maxW && line.isNotEmpty()) {
                canvas.drawText(line, cx, yy, text)
                yy += lineH
                line = word
            } else line = test
        }
        if (line.isNotEmpty()) canvas.drawText(line, cx, yy, text)
    }

    private fun easeOutBack(p: Float): Float {
        val c1 = 1.70158f
        val c3 = c1 + 1f
        val q = p - 1f
        return 1f + c3 * q * q * q + c1 * q * q
    }

    private fun powerIcon(p: PowerUpType) = when (p) {
        PowerUpType.SECOND_CHANCE -> "💫"
        PowerUpType.FREEZE -> "❄️"
        PowerUpType.AUTO_PERFECT -> "✨"
        PowerUpType.EXTRA_LIFE -> "🛡️"
        else -> "🔮"
    }

    private fun powerDesc(p: PowerUpType) = when (p) {
        PowerUpType.SECOND_CHANCE -> "Salva seu próximo erro: o bloco não cai"
        PowerUpType.FREEZE -> "Seu bloco fica bem mais lento por 5 s"
        PowerUpType.AUTO_PERFECT -> "Seu próximo bloco encaixa perfeito sozinho"
        PowerUpType.EXTRA_LIFE -> "Escudo que bloqueia um erro"
        else -> p.description
    }

    private fun powerColor(p: PowerUpType) = when (p) {
        PowerUpType.FREEZE, PowerUpType.EXTRA_LIFE -> 0xFF00D8FF.toInt()
        PowerUpType.AUTO_PERFECT -> 0xFFFFD24A.toInt()
        else -> 0xFF9B5DE5.toInt()
    }

    private object IsoHelper {
        val ux: Float get() = com.henry.towerrush.entities.IsoProjection.ux
    }

    companion object {
        const val RESULT_DELAY = 1.6f
    }
}
