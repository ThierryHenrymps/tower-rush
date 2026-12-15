package com.henry.towerrush.versus

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class VersusRulesTest {
    @Test
    fun firstAppearanceIsPowerUp_secondIsCurse() {
        assertEquals(EventKind.POWER_UP, VersusRules.eventKind(1))
        assertEquals(EventKind.CURSE, VersusRules.eventKind(2))
        assertEquals(EventKind.POWER_UP, VersusRules.eventKind(3))
        assertEquals(EventKind.CURSE, VersusRules.eventKind(4))
    }

    @Test
    fun summonEveryNBlocks() {
        assertFalse(VersusRules.shouldSummon(0))
        assertFalse(VersusRules.shouldSummon(VersusRules.EVENT_EVERY - 1))
        assertTrue(VersusRules.shouldSummon(VersusRules.EVENT_EVERY))
        assertTrue(VersusRules.shouldSummon(VersusRules.EVENT_EVERY * 2))
    }

    @Test
    fun offersHaveThreeDistinctOptions() {
        repeat(50) {
            val c = VersusRules.curseOffer(Random(it))
            assertEquals(3, c.size); assertEquals(3, c.toSet().size)
            val p = VersusRules.powerOffer(Random(it))
            assertEquals(3, p.size); assertEquals(3, p.toSet().size)
            assertTrue(p.all { x -> x in VersusRules.POWER_POOL })
        }
    }

    @Test
    fun hardBotAvoidsCurseAlreadyActive() {
        val offer = listOf(VersusCurse.SHRINK, VersusCurse.TURBO, VersusCurse.WOBBLE)
        val rival = RivalView(3, 1f, 1f, 0, setOf(VersusCurse.SHRINK, VersusCurse.TURBO))
        repeat(20) { assertEquals(2, VersusRules.botPickCurse(offer, Difficulty.HARD, rival, Random(it))) }
    }

    @Test
    fun hardBotPrefersShrinkAgainstWideTower_notNarrow() {
        val offer = listOf(VersusCurse.SHRINK, VersusCurse.FOG, VersusCurse.TURBO)
        val wide = RivalView(3, 1f, 1.6f, 0, emptySet())
        val narrow = RivalView(3, 0.15f, 1.6f, 0, emptySet())
        assertEquals(0, VersusRules.botPickCurse(offer, Difficulty.HARD, wide, Random(1)))
        assertTrue(VersusRules.botPickCurse(offer, Difficulty.HARD, narrow, Random(1)) != 0)
    }

    @Test
    fun leaderByHeartsThenHeight() {
        assertEquals(-1, VersusRules.leader(3, 2, 2, 10))
        assertEquals(1, VersusRules.leader(2, 9, 2, 10))
        assertEquals(0, VersusRules.leader(1, 4, 1, 4))
    }
}
