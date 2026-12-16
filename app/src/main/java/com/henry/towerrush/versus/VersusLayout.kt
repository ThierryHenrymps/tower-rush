package com.henry.towerrush.versus

import android.graphics.Canvas
import com.henry.towerrush.entities.IsoProjection
import kotlin.math.min

/**
 * Composição da tela 1v1: HUD no topo, faixa dos magos, e as duas torres lado a lado.
 *
 * As torres são simuladas nas MESMAS coordenadas de mundo do modo clássico (mesma física e
 * mesmos blocos); aqui só calculamos como cada mundo é enquadrado na sua metade da tela:
 * uma escala uniforme (sem distorcer os blocos) e uma câmera vertical própria por torre.
 */
class VersusLayout {
    var width = 0f; private set
    var height = 0f; private set
    /** Unidade da interface (941 = largura de referência), igual à do resto do jogo. */
    var u = 1f; private set
    var safeTop = 0f; private set
    var safeBottom = 0f; private set
    var safeLeft = 0f; private set
    var safeRight = 0f; private set

    var hudTop = 0f; private set
    var hudBottom = 0f; private set
    /** Pés dos magos (linha da nuvem) e escala dos magos. */
    var wizardFeetY = 0f; private set
    var wizardScale = 1f; private set
    var areaTop = 0f; private set
    var areaBottom = 0f; private set

    /** Escala mundo → tela das torres. */
    var k = 0.5f; private set
    private var worldCenterX = 0f
    private var windowTop = 0f
    private var anchorY = 0f
    private var camMin = 0f

    val camera = FloatArray(2)

    fun sideCenterX(side: Int): Float = if (side == 0) width * 0.25f + safeLeft * 0.5f else width * 0.75f - safeRight * 0.5f
    fun sideLeft(side: Int): Float = if (side == 0) 0f else width / 2f
    fun sideRight(side: Int): Float = if (side == 0) width / 2f else width

    fun update(
        w: Float, h: Float, ui: Float, sTop: Float, sBottom: Float, sLeft: Float, sRight: Float,
        worldScale: Float, m: WorldMetrics
    ) {
        width = w; height = h; u = ui
        safeTop = sTop; safeBottom = sBottom; safeLeft = sLeft; safeRight = sRight
        hudTop = safeTop + 14f * u
        hudBottom = hudTop + 168f * u
        wizardScale = min(worldScale * 0.42f, (w / 2f) / 900f)
        wizardFeetY = hudBottom + 30f * u + 372f * wizardScale
        areaTop = wizardFeetY + 40f * wizardScale
        areaBottom = h - safeBottom - 10f * u

        // extensão horizontal (na tela do mundo) da faixa de movimento dos blocos
        val ux = IsoProjection.ux
        val uy = IsoProjection.uy
        val depth = IsoProjection.depth
        val minX = IsoProjection.ox + m.left * ux
        val maxX = IsoProjection.ox + (m.right + depth) * ux
        worldCenterX = (minX + maxX) / 2f
        val half = w / 2f - (safeLeft + safeRight) / 2f
        val kx = (half - 26f * u) / (maxX - minX)

        // acima do topo: bloco em movimento no ponto mais alto do trajeto
        val riseAbove = m.blockHeight + (m.right - IsoProjection.xRef) * uy + 16f * u
        // abaixo da base: ponta esquerda + profundidade
        // + espaço para a plataforma mágica sob a torre
        val belowBase = m.blockHeight + (IsoProjection.xRef - m.left) * uy + depth * uy + 70f * u / 0.5f
        val minWindow = riseAbove + 4f * m.blockHeight + belowBase
        val areaH = (areaBottom - areaTop).coerceAtLeast(1f)
        k = min(kx, areaH / minWindow)

        val windowH = areaH / k
        // a base começa encostada no fim da área; depois o topo fica preso no "anchor"
        windowTop = 0f
        // o topo da torre fica preso a ~42% da área (o bloco em movimento sobe a diagonal acima dele)
        anchorY = maxOf(riseAbove, windowH * 0.42f)
        // cam mínima: base no fundo da janela
        camMin = (windowH - belowBase) - m.baseY
        // com cam = camMin a base fica no fundo; o topo sobe até anchor antes da câmera andar
    }

    /** Câmera alvo (mundo) para que o topo [topY] não suba além do ponto de ancoragem. */
    fun cameraTarget(topY: Float): Float = maxOf(camMin, anchorY - topY + windowTop)

    fun followCamera(side: Int, topY: Float) {
        val target = cameraTarget(topY)
        val c = camera[side]
        camera[side] = if (c == 0f) target else c + (target - c) * 0.10f
    }

    fun resetCameras(baseTopY: Float) {
        camera[0] = cameraTarget(baseTopY)
        camera[1] = camera[0]
        camStart = camera[0]
    }

    private var camStart = 0f

    /** Quanto (px de tela) as câmeras já subiram desde o início do duelo (média dos dois lados). Só para paralaxe do cenário. */
    fun climbPx(): Float = ((camera[0] + camera[1]) / 2f - camStart).coerceAtLeast(0f) * k

    /** Aplica a transformação mundo → tela do lado [side] (chame dentro de save/restore). */
    fun applyWorld(canvas: Canvas, side: Int) {
        canvas.translate(sideCenterX(side), areaTop)
        canvas.scale(k, k)
        canvas.translate(-worldCenterX, camera[side] - windowTop)
    }

    /** Base da torre (mundo) → tela, para a plataforma. */
    fun baseScreen(side: Int, m: WorldMetrics, out: FloatArray) {
        val ax = IsoProjection.ox + m.baseX * IsoProjection.ux
        val w = (m.defaultWidth + IsoProjection.depth) * IsoProjection.ux
        out[0] = worldToScreenX(side, ax + w / 2f)
        out[1] = worldToScreenY(side, m.baseY + m.blockHeight + IsoProjection.depth * IsoProjection.uy * 0.5f)
        out[2] = w * k
    }

    fun worldToScreenX(side: Int, wx: Float): Float = sideCenterX(side) + (wx - worldCenterX) * k
    fun worldToScreenY(side: Int, wy: Float): Float = areaTop + (wy + camera[side] - windowTop) * k

    /** Faixa vertical visível (mundo) do lado [side], para não desenhar blocos fora da tela. */
    fun viewTop(side: Int): Float = windowTop - camera[side] - (areaTop / k)
    fun viewBottom(side: Int): Float = windowTop - camera[side] + (height - areaTop) / k
}
