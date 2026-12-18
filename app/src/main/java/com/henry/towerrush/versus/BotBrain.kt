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
 * do atraso, a névoa/sombra/tempestade pioram a mira, a gravidade e o vento mudam a
 * velocidade no meio do caminho (ele prevê com a velocidade que vê, então erra mais),
 * o escorregadio ele compensa só em parte, e nos controles invertidos o primeiro toque
 * dele também só vira o bloco.
 */
class BotBrain(private val rng: Random = Random) {
    private var waitT = 0f
    /** Erro de mira sorteado para este bloco (unidades de tela do mundo). */
    private var aimError = 0f
    private var tapIn = -1
    private var lastSign = 0
    private var trackedBlock: Any? = null
    private var seenFlip = 0L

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
            val curses = b.activeCurses
            for (c in curses) sigma *= sigmaFactor(c)
            aimError = gaussian() * sigma.coerceAtMost(d.aimSigma * 3f) * unit
            tapIn = -1
            lastSign = 0
        }
        if (b.flipAtMs != seenFlip) {
            // o toque só virou o bloco (Controles Invertidos): um instante de surpresa e mira de novo
            seenFlip = b.flipAtMs
            tapIn = -1
            lastSign = 0
            waitT = 0.2f + rng.nextFloat() * 0.25f
        }
        if (tapIn >= 0) {
            if (tapIn == 0) { tapIn = -1; return true }
            tapIn--
            return false
        }
        if (waitT > 0f) { waitT -= dt; return false }

        // onde o bloco estará quando o toque acontecer (compensação imperfeita do atraso)
        val dir = if (b.movingRight) 1f else -1f
        val speed = b.instantSpeed
        var predicted = block.x + dir * speed * d.latencyFrames * d.anticipation
        // escorregadio: sabe que o bloco vai deslizar e adianta o toque (só em parte)
        if (b.hasCurse(VersusCurse.SLIPPERY)) predicted += dir * speed * Builder.SLIP_FRAMES * d.anticipation
        // o centro do bloco mira o centro do topo (a largura pode mudar: Pequeno Feiticeiro)
        val target = top.x + (top.width - block.width) / 2f + aimError
        val sign = if (predicted - target >= 0f) 1 else -1
        val crossing = lastSign != 0 && sign != lastSign
        lastSign = sign
        if (crossing || abs(predicted - target) < speed * 0.5f) {
            tapIn = d.latencyFrames
        }
        return false
    }

    /** Quanto cada maldição piora a mira (1 = não piora). */
    private fun sigmaFactor(c: VersusCurse): Float = when (c) {
        VersusCurse.FOG -> 1.6f
        VersusCurse.WOBBLE -> 1.3f
        VersusCurse.SHADOW -> 1.35f
        VersusCurse.STORM -> 1.4f
        VersusCurse.HEAVY -> 1.2f
        VersusCurse.WIND -> 1.15f
        VersusCurse.TINY -> 1.2f
        VersusCurse.SLIPPERY -> 1.25f
        else -> 1f
    }

    private fun gaussian(): Float {
        val u1 = rng.nextFloat().coerceAtLeast(1e-6f)
        val u2 = rng.nextFloat()
        return (sqrt(-2f * ln(u1)) * kotlin.math.cos(2f * Math.PI.toFloat() * u2)).coerceIn(-3f, 3f)
    }
}
