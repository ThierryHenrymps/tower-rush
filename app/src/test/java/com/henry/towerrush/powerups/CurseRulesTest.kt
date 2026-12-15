package com.henry.towerrush.powerups

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CurseRulesTest {
    private val min = 80f // piso de referência (unit = 1)

    @Test
    fun blocoMuitoPequeno_naoCresce() {
        for (w in listOf(5f, 20f, 40f, 60f, 79f, 80f)) {
            val r = CurseRules.shrunkWidth(w, min)
            assertEquals("bloco $w não pode mudar de tamanho", w, r, 0.0001f)
        }
    }

    @Test
    fun blocoPequenoPertoDoPiso_encolheSoAtePiso() {
        // 100 * 0.75 = 75 < 80 -> fica no piso, que ainda é MENOR que o original
        val r = CurseRules.shrunkWidth(100f, min)
        assertEquals(80f, r, 0.0001f)
        assertTrue(r < 100f)
    }

    @Test
    fun blocoMedioEGrande_encolhemProporcionalmente() {
        assertEquals(150f, CurseRules.shrunkWidth(200f, min), 0.0001f)
        assertEquals(225f, CurseRules.shrunkWidth(300f, min), 0.0001f)
        assertEquals(427.5f, CurseRules.shrunkWidth(570f, min), 0.0001f)
    }

    @Test
    fun nuncaAumenta_paraQualquerLargura() {
        var w = 0.5f
        while (w < 2000f) {
            assertTrue("largura $w aumentou", CurseRules.shrunkWidth(w, min) <= w)
            assertTrue(CurseRules.shrunkWidth(w * 1.9f, min * 1.9f) <= w * 1.9f) // outra escala de tela
            w *= 1.07f
        }
    }
}
