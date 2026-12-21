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
    /**
     * Faixa "de vitrine" logo abaixo do HUD: onde os magos ficam na tela de resultado e de onde
     * o mago do bot escolhe as cartas. [wizardFeetY] = pés nessa faixa, [stripScale] = escala nela.
     */
    var wizardFeetY = 0f; private set
    var stripScale = 1f; private set
    /** Escala dos magos durante a batalha (maiores que na faixa: eles flutuam sobre as torres). */
    var wizardScale = 1f; private set
    /** Área das torres (a câmera de cada lado enquadra o mundo dentro dela). */
    var areaTop = 0f; private set
    var areaBottom = 0f; private set
    /** Topo de referência dos painéis de cartas (mesma posição de antes da câmera nova). */
    var panelTop = 0f; private set

    /** Escala mundo → tela das torres. */
    var k = 0.5f; private set
    private var worldCenterX = 0f
    private var windowTop = 0f
    private var anchorY = 0f
    private var camMin = 0f
    /** Quanto (mundo) o bloco em movimento sobe acima do topo da torre, no ponto mais alto do trajeto. */
    private var riseAbove = 0f
    /** Espaço (px de tela) que o mago ocupa acima e abaixo da linha dos pés. */
    private var wizardAbovePx = 0f
    private var wizardBelowPx = 0f
    /** Pés do mago no ponto mais alto permitido (cabeça logo abaixo do HUD). */
    private var battleFeetMin = 0f

    val camera = FloatArray(2)

    fun sideCenterX(side: Int): Float = if (side == 0) width * 0.25f + safeLeft * 0.5f else width * 0.75f - safeRight * 0.5f
    fun sideLeft(side: Int): Float = if (side == 0) 0f else width / 2f
    fun sideRight(side: Int): Float = if (side == 0) width / 2f else width

    /**
     * Enquadramento do duelo.
     *
     * A escala das torres ([k]) é limitada pela LARGURA: o bloco em movimento percorre toda a
     * faixa (m.left..m.right) e precisa caber inteiro na metade da tela. Na altura sobrava muito
     * espaço vazio, então ele agora é usado pelos magos: cada um flutua, maior, logo acima do
     * trajeto do bloco da própria torre e sobe junto com ela (ver [wizardFeetAbove]).
     * A câmera de cada torre reserva esse espaço ([anchorY]), então mago e bloco nunca se cobrem.
     */
    fun update(
        w: Float, h: Float, ui: Float, sTop: Float, sBottom: Float, sLeft: Float, sRight: Float,
        worldScale: Float, m: WorldMetrics
    ) {
        width = w; height = h; u = ui
        safeTop = sTop; safeBottom = sBottom; safeLeft = sLeft; safeRight = sRight
        hudTop = safeTop + 14f * u
        hudBottom = hudTop + 168f * u

        // faixa abaixo do HUD (resultado / cartas do bot): mesma medida de antes
        stripScale = min(worldScale * 0.42f, (w / 2f) / 900f)
        wizardFeetY = hudBottom + 30f * u + 372f * stripScale
        panelTop = wizardFeetY + 40f * stripScale

        // magos de batalha maiores (arte recortada em peças), sem invadir a metade do rival
        wizardScale = min(worldScale * 0.74f, (w / 2f) / 540f)
        wizardAbovePx = WIZARD_ABOVE * wizardScale + 12f * u
        wizardBelowPx = WIZARD_BELOW * wizardScale + 24f * u
        battleFeetMin = hudBottom + wizardAbovePx

        areaTop = hudBottom + 10f * u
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
        riseAbove = m.blockHeight + (m.right - IsoProjection.xRef) * uy + 16f * u
        // abaixo da base: ponta esquerda + profundidade
        // + espaço para a plataforma mágica sob a torre
        val belowBase = m.blockHeight + (IsoProjection.xRef - m.left) * uy + depth * uy + 70f * u / 0.5f
        val minWindow = riseAbove + 4f * m.blockHeight + belowBase
        val areaH = (areaBottom - areaTop).coerceAtLeast(1f)
        // o mago (em px de tela, não escala com o mundo) precisa caber acima do trajeto do bloco
        val headroomPx = wizardAbovePx + wizardBelowPx
        k = min(kx, ((areaH - headroomPx) / minWindow).coerceAtLeast(0.05f))

        val windowH = areaH / k
        windowTop = 0f
        // o topo da torre para logo abaixo do espaço do mago + trajeto do bloco
        anchorY = riseAbove + headroomPx / k
        // cam mínima: base no fundo da janela
        camMin = (windowH - belowBase) - m.baseY
    }

    /**
     * Linha dos pés do mago do lado [side] quando o topo da torre está em [topY] (mundo):
     * logo acima do ponto mais alto do bloco em movimento, nunca invadindo o HUD.
     */
    fun wizardFeetAbove(side: Int, topY: Float): Float =
        maxOf(battleFeetMin, worldToScreenY(side, topY - riseAbove) - wizardBelowPx)

    /** Câmera alvo (mundo) para que o topo [topY] não suba além do ponto de ancoragem. */
    fun cameraTarget(topY: Float): Float = maxOf(camMin, anchorY - topY + windowTop)

    private companion object {
        /** Altura do mago acima dos pés (chapéu incluído) e da nuvem abaixo deles, em unidades do mago. */
        const val WIZARD_ABOVE = 385f
        const val WIZARD_BELOW = 80f
    }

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
