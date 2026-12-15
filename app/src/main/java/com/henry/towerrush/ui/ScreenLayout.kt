package com.henry.towerrush.ui

import kotlin.math.max
import kotlin.math.min

/**
 * Viewport adaptativo do Tower Rush.
 *
 * - O cenário (fundo, ilhas, nuvens) sempre ocupa a tela inteira (sem letterbox).
 * - A interface é desenhada numa "área de conteúdo" com proporção mínima garantida:
 *   escala uniforme [u] = min(largura/941, altura/1600), centralizada e dentro das áreas
 *   seguras (notch, câmera frontal, barras do sistema). Nada é esticado.
 * - O mundo (torre/blocos/mago) usa [worldScale] = min(largura/1080, altura/1900),
 *   preservando a proporção dos sprites em telas largas (tablets, dobráveis).
 */
class ScreenLayout {
    var width = 0f; private set
    var height = 0f; private set

    var safeLeft = 0f; private set
    var safeTop = 0f; private set
    var safeRight = 0f; private set
    var safeBottom = 0f; private set

    /** Unidade da interface (941 = largura de referência). */
    var u = 1f; private set
    var contentLeft = 0f; private set
    var contentTop = 0f; private set
    var contentWidth = 0f; private set
    var contentHeight = 0f; private set

    /** Escala do mundo (1080 = largura de referência), limitada pela altura. */
    var worldScale = 1f; private set

    private var insetL = 0f
    private var insetT = 0f
    private var insetR = 0f
    private var insetB = 0f

    fun setInsets(left: Float, top: Float, right: Float, bottom: Float) {
        insetL = left; insetT = top; insetR = right; insetB = bottom
        if (width > 0f) update(width, height)
    }

    fun update(w: Float, h: Float) {
        width = w
        height = h
        if (w <= 0f || h <= 0f) return
        // pequena margem extra nas bordas arredondadas, mas nunca menos que o inset real
        val edge = min(w, h) * 0.012f
        safeLeft = max(insetL, 0f)
        safeRight = max(insetR, 0f)
        safeTop = max(insetT, edge)
        safeBottom = max(insetB, edge)

        val availW = (w - safeLeft - safeRight).coerceAtLeast(1f)
        val availH = (h - safeTop - safeBottom).coerceAtLeast(1f)
        u = min(availW / REF_UI_W, availH / MIN_UI_H)
        contentWidth = REF_UI_W * u
        contentHeight = availH
        contentLeft = safeLeft + (availW - contentWidth) / 2f
        contentTop = safeTop
        worldScale = min(w / 1080f, h / 1900f)
    }

    /** Converte um toque da tela para as coordenadas da área de conteúdo da UI. */
    fun toUiX(x: Float) = x - contentLeft
    fun toUiY(y: Float) = y - contentTop

    companion object {
        const val REF_UI_W = 941f
        const val MIN_UI_H = 1600f
    }
}
