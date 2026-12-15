package com.henry.towerrush.versus

import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * Decide QUANDO o bot toca para encaixar. Ele não trapaceia: só observa a posição atual do
 * bloco e do topo (o mesmo que o jogador vê), escolhe um ponto de mira com erro humano,
 * percebe o bloco cruzando esse ponto e "toca" alguns quadros depois (tempo de reação).
 * O toque passa pela mesma regra de encaixe do jogador ([Builder.place]).
 *
 * Maldições recebidas atrapalham o bot do mesmo jeito que atrapalham uma pessoa:
 * a instabilidade pode inverter o bloco durante o tempo de reação, o turbo aumenta o erro
 * do atraso, e a névoa piora a mira.
 */
class BotBrain(private val rng: Random = Random) {
    private var waitT = 0f
    private var aimOffset = 0f
    private var tapIn = -1
    private var lastSign = 0
    private var trackedBlock: Any? = null

    fun reset() {
        waitT = 0f; tapIn = -1; lastSign = 0; trackedBlock = null
    }

    /** Retorna true quando o bot "toca" neste quadro. */
    fun update(b: Builder, d: Difficulty, unit: Float, dt: Float): Boolean {
        val block = b.moving
        val top = b.tower.getTopBlock()
        if (block == null || top == null || b.paused || b.isOut) {
            tapIn = -1
            trackedBlock = null
            return false
        }
        if (block !== trackedBlock) {
            // bloco novo: pausa de "leitura" e um ponto de mira com erro gaussiano
            trackedBlock = block
            waitT = d.waitMin + rng.nextFloat() * (d.waitMax - d.waitMin)
            var sigma = d.aimSigma
            if (VersusCurse.FOG in b.activeCurses) sigma *= 1.6f
            if (VersusCurse.WOBBLE in b.activeCurses) sigma *= 1.3f
            // o centro do bloco mira o centro do topo
            aimOffset = gaussian() * sigma * unit + (top.width - block.width) / 2f
            tapIn = -1
            lastSign = 0
        }
        if (tapIn >= 0) {
            if (tapIn == 0) { tapIn = -1; return true }
            tapIn--
            return false
        }
        if (waitT > 0f) { waitT -= dt; return false }

        // onde o bloco estará quando o toque acontecer (compensação imperfeita do atraso)
        val dir = if (b.movingRight) 1f else -1f
        val predicted = block.x + dir * b.currentSpeed * d.latencyFrames * d.anticipation
        val target = top.x + aimOffset
        val sign = if (predicted - target >= 0f) 1 else -1
        val crossing = lastSign != 0 && sign != lastSign
        lastSign = sign
        if (crossing || abs(predicted - target) < b.currentSpeed * 0.5f) {
            tapIn = d.latencyFrames
        }
        return false
    }

    private fun gaussian(): Float {
        val u1 = rng.nextFloat().coerceAtLeast(1e-6f)
        val u2 = rng.nextFloat()
        return (sqrt(-2f * ln(u1)) * kotlin.math.cos(2f * Math.PI.toFloat() * u2)).coerceIn(-3f, 3f)
    }
}
