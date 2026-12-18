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
    fun offerNeverHasTwoStrongCurses() {
        repeat(500) {
            val c = VersusRules.curseOffer(Random(it))
            assertTrue(c.count { x -> x.tier == CurseTier.STRONG } <= 1)
        }
    }

    @Test
    fun strongBlockedOfferHasNoStrongCurse() {
        repeat(300) {
            val c = VersusRules.curseOffer(Random(it), strongBlocked = true)
            assertEquals(3, c.toSet().size)
            assertTrue(c.none { x -> x.tier == CurseTier.STRONG })
        }
    }

    @Test
    fun offerSkipsActiveAndCoolingCurses() {
        val excluded = setOf(VersusCurse.FOG, VersusCurse.TURBO, VersusCurse.STORM, VersusCurse.INVERT)
        repeat(300) {
            val c = VersusRules.curseOffer(Random(it), excluded)
            assertEquals(3, c.toSet().size)
            assertTrue(c.none { x -> x in excluded })
        }
    }

    @Test
    fun offerNeverEmptyEvenIfAlmostEverythingIsExcluded() {
        val excluded = VersusCurse.values().toSet() - VersusCurse.WIND
        repeat(50) {
            val c = VersusRules.curseOffer(Random(it), excluded)
            assertEquals(3, c.toSet().size)
        }
    }

    @Test
    fun lighterCursesAreOfferedMoreOften() {
        val seen = HashMap<CurseTier, Int>()
        repeat(4000) { VersusRules.curseOffer(Random(it)).forEach { c -> seen[c.tier] = (seen[c.tier] ?: 0) + 1 } }
        val perCurse = CurseTier.values().associateWith { t -> seen[t]!!.toFloat() / VersusCurse.values().count { it.tier == t } }
        assertTrue(perCurse[CurseTier.LIGHT]!! > perCurse[CurseTier.STRONG]!!)
    }

    @Test
    fun everyTimedCurseHasShortBalancedDuration() {
        for (c in VersusCurse.values()) {
            val d = VersusRules.curseSeconds(c)
            if (c == VersusCurse.SHRINK) assertEquals(0f, d, 0f) else assertTrue("$c", d in 3f..7f)
        }
        // inversão de controles: curta para não frustrar
        assertTrue(VersusRules.curseSeconds(VersusCurse.INVERT) <= 4f)
        assertTrue(VersusRules.CURSE_SPEED_MIN > 0.3f && VersusRules.CURSE_SPEED_MAX < 2f)
    }

    @Test
    fun botScoresEveryCurse() {
        val rival = RivalView(2, 0.6f, 1.3f, 2, emptySet())
        for (c in VersusCurse.values()) assertTrue("$c", VersusRules.curseScore(c, rival) > 0f)
    }

    @Test
    fun leaderByHeartsThenHeight() {
        assertEquals(-1, VersusRules.leader(3, 2, 2, 10))
        assertEquals(1, VersusRules.leader(2, 9, 2, 10))
        assertEquals(0, VersusRules.leader(1, 4, 1, 4))
    }
}
