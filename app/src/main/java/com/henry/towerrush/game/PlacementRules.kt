package com.henry.towerrush.game

import kotlin.math.abs

/**
 * Regra única de encaixe de um bloco sobre o topo da torre (modo clássico e modo 1v1).
 * Pura (sem Android), testável em JUnit.
 *
 * - Bloco do mesmo tamanho do topo (caso normal): mantém exatamente a regra original do jogo.
 * - Bloco MENOR que o topo (ex.: maldição de encolhimento): o que fica é a interseção real
 *   entre os dois, então o bloco nunca "cresce" ao ser encaixado.
 * - Bloco MAIOR que o topo (Bloco Mágico do modo clássico): mantém a regra original.
 */
object PlacementRules {
    enum class Kind { PERFECT, CUT, MISS }

    class Result(
        val kind: Kind,
        /** Posição/largura finais do bloco encaixado (iguais à entrada quando MISS). */
        val x: Float,
        val width: Float,
        /** Pedaço cortado que cai (largura 0 quando não há corte). */
        val cutX: Float,
        val cutWidth: Float
    )

    fun resolve(cx: Float, cw: Float, tx: Float, tw: Float, tolerance: Float): Result {
        val diff = cx - tx
        if (cw < tw) {
            // interseção real [max(cx,tx), min(cx+cw, tx+tw)]
            if (abs(diff) <= tolerance && cx + cw <= tx + tw + tolerance) {
                return Result(Kind.PERFECT, cx.coerceIn(tx, tx + tw - cw), cw, 0f, 0f)
            }
            val l = maxOf(cx, tx)
            val r = minOf(cx + cw, tx + tw)
            if (r - l <= 0f) return Result(Kind.MISS, cx, cw, 0f, 0f)
            val cutW = cw - (r - l)
            if (cutW <= 0.5f) return Result(Kind.PERFECT, cx.coerceIn(tx, tx + tw - cw), cw, 0f, 0f)
            val cutX = if (cx < tx) cx else r
            return Result(Kind.CUT, l, r - l, cutX, cutW)
        }
        // regra original (bloco do tamanho do topo ou maior)
        return when {
            abs(diff) <= tolerance -> Result(Kind.PERFECT, tx, cw, 0f, 0f)
            diff > 0 && diff < tw -> {
                val newWidth = tw - diff
                Result(Kind.CUT, cx, newWidth, cx + newWidth, (cw - newWidth).coerceAtLeast(0f))
            }
            diff < 0 && abs(diff) < cw -> Result(Kind.CUT, tx, cw - abs(diff), cx, abs(diff))
            else -> Result(Kind.MISS, cx, cw, 0f, 0f)
        }
    }
}
