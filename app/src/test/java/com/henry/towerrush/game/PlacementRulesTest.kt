package com.henry.towerrush.game

import com.henry.towerrush.game.PlacementRules.Kind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class PlacementRulesTest {
    private val tol = 8f

    /** Regra original do GameEngine (antes da extração), para comparar. */
    private fun legacy(cx: Float, cw: Float, tx: Float, tw: Float): Triple<Kind, Float, Float> {
        val diff = cx - tx
        return when {
            abs(diff) <= tol -> Triple(Kind.PERFECT, tx, cw)
            diff > 0 && diff < tw -> Triple(Kind.CUT, cx, tw - diff)
            diff < 0 && abs(diff) < cw -> Triple(Kind.CUT, tx, cw - abs(diff))
            else -> Triple(Kind.MISS, cx, cw)
        }
    }

    @Test
    fun sameWidth_matchesOriginalRule() {
        for (w in listOf(40f, 120f, 300f, 570f)) {
            var cx = -700f
            while (cx < 900f) {
                val r = PlacementRules.resolve(cx, w, 100f, w, tol)
                val l = legacy(cx, w, 100f, w)
                assertEquals(l.first, r.kind)
                assertEquals(l.second, r.x, 0.001f)
                assertEquals(l.third, r.width, 0.001f)
                cx += 7.3f
            }
        }
    }

    @Test
    fun smallerBlock_neverGrowsWhenPlaced() {
        val tw = 300f
        for (cw in listOf(30f, 90f, 225f)) {
            var cx = -400f
            while (cx < 500f) {
                val r = PlacementRules.resolve(cx, cw, 100f, tw, tol)
                assertTrue("cw=$cw cx=$cx -> ${r.width}", r.width <= cw + 0.001f)
                if (r.kind != Kind.MISS) {
                    assertTrue(r.x >= 100f - 0.001f && r.x + r.width <= 100f + tw + 0.001f)
                    assertEquals(cw, r.width + r.cutWidth, 0.01f)
                }
                cx += 5.1f
            }
        }
    }

    @Test
    fun smallerBlock_fullyInside_keepsSize() {
        val r = PlacementRules.resolve(150f, 100f, 100f, 300f, tol)
        assertEquals(Kind.PERFECT, r.kind)
        assertEquals(100f, r.width, 0.001f)
        assertEquals(150f, r.x, 0.001f)
    }

    @Test
    fun smallerBlock_noOverlap_isMiss() {
        assertEquals(Kind.MISS, PlacementRules.resolve(401f, 100f, 100f, 300f, tol).kind)
        assertEquals(Kind.MISS, PlacementRules.resolve(-1f, 100f, 100f, 300f, tol).kind)
    }
}
