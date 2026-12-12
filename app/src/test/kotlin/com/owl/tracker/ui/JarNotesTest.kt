package com.owl.tracker.ui

import com.owl.tracker.core.TrendKind
import com.owl.tracker.ui.components.OwlMood
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 2.18: the owl's line and face for each jar in "Where it went", with the user's December as the example (12 Dec). */
class JarNotesTest {
    private fun say(spent: Long, budget: Long?, top: Pair<String, Long>?, trend: TrendKind? = null, day: Int = 12, days: Int = 31): Pair<JarState, String> {
        val st = JarNotes.state(spent, budget, day, days)
        return st to JarNotes.say(st, spent, budget, day, days, "31 Dec", top, trend)
    }

    @Test
    fun aSinglePayeeThatPushedItOverIsNamed() {
        val (st, line) = say(10_644_00, 5_500_00, "ICICI Prudential Life" to 10_245_00)
        assertEquals(JarState.OVER, st)
        assertEquals("ICICI Prudential Life (₹10,245) pushed this over. Without it, just ₹399.", line)
        assertEquals(OwlMood.UPSET, JarNotes.mood(st, 10_644_00, 5_500_00, TrendKind.UP_AND_DOWN))
    }

    @Test
    fun overWithoutOneBigPayeeSaysByHowMuchAndHowLong() {
        val (st, line) = say(7_000_00, 6_000_00, "Swiggy" to 2_000_00)
        assertEquals(JarState.OVER, st)
        assertEquals("₹1,000 over budget, with 19 days to go.", line)
        assertEquals("₹1,000 over budget this month.", say(7_000_00, 6_000_00, "Swiggy" to 2_000_00, day = 31).second)
    }

    @Test
    fun aheadOfTheMonth() {
        // 84% used, 39% of the month gone, one payee most of it
        val (st, line) = say(21_467_00, 25_600_00, "MakeMyTrip" to 14_200_00, TrendKind.RISING)
        assertEquals(JarState.AHEAD, st)
        assertEquals("MakeMyTrip is most of it. ₹4,133 left until 31 Dec.", line)
        assertEquals(OwlMood.WORRIED, JarNotes.mood(st, 21_467_00, 25_600_00, TrendKind.RISING))
        // No one payee: what a day keeps it on budget (20 days left, today included)
        val (_, spread) = say(10_000_00, 15_000_00, "Instamart" to 3_000_00)
        assertEquals("66% used with 38% of the month gone. About ₹250 a day keeps it on budget.", spread)
    }

    @Test
    fun onTrackAndFalling() {
        val (st, line) = say(6_325_00, 16_425_00, "Instamart" to 2_890_00, TrendKind.STEADY)
        assertEquals(JarState.ON_TRACK, st)
        assertEquals("On track: ₹10,100 left, about ₹505 a day.", line)
        assertEquals(OwlMood.HAPPY, JarNotes.mood(st, 6_325_00, 16_425_00, TrendKind.STEADY))
        val (_, less) = say(500_00, 4_000_00, "Decathlon" to 500_00, TrendKind.FALLING)
        assertEquals("Less than usual. ₹3,500 left for the month.", less)
        assertEquals(OwlMood.CHEERING, JarNotes.mood(JarState.ON_TRACK, 500_00, 4_000_00, TrendKind.FALLING))
    }

    @Test
    fun noBudgetAndInvesting() {
        val (st, line) = say(2_200_00, null, "Books" to 1_200_00)
        assertEquals(JarState.NO_BUDGET, st)
        assertEquals("No budget yet. Books is the biggest part so far.", line)
        assertEquals(OwlMood.CURIOUS, JarNotes.mood(st, 2_200_00, null, null))
        val inv = JarNotes.state(10_000_00, null, 12, 31, investment = true)
        assertEquals(JarState.INVESTED, inv)
        assertTrue(JarNotes.say(inv, 10_000_00, null, 12, 31, "31 Dec", null, null).startsWith("₹10,000 put away"))
    }
}
