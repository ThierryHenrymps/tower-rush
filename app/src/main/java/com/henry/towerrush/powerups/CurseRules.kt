package com.henry.towerrush.powerups

/**
 * Regras puras das maldições (sem dependência de Android, testáveis em JUnit).
 */
object CurseRules {
    /** Fator da maldição "Bloco Encolhido". */
    const val SHRINK_FACTOR = 0.75f

    /**
     * Largura do próximo bloco sob a maldição "Bloco Encolhido".
     *
     * - Encolhe proporcionalmente ([SHRINK_FACTOR]).
     * - [minWidth] é só um piso para o encolhimento (evita blocos impossíveis), NUNCA um
     *   tamanho mínimo garantido: um bloco que já é menor que o piso permanece como está.
     * - O resultado nunca é maior que a largura original.
     *
     * Antes, o código fazia `(w * 0.75f).coerceAtLeast(80 * unit)`, o que fazia blocos
     * pequenos (< 80 unidades) CRESCEREM ao receber a maldição.
     */
    fun shrunkWidth(width: Float, minWidth: Float): Float {
        if (width <= 0f) return width
        val shrunk = width * SHRINK_FACTOR
        return when {
            width <= minWidth -> width          // já pequeno: não encolhe mais e não cresce
            shrunk < minWidth -> minWidth        // encolhe só até o piso
            else -> shrunk
        }.coerceAtMost(width)
    }
}
