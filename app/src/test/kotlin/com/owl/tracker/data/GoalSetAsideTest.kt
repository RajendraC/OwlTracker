package com.owl.tracker.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

@org.junit.runner.RunWith(androidx.test.ext.junit.runners.AndroidJUnit4::class)
@org.robolectric.annotation.Config(application = com.owl.tracker.TestApp::class)
/** 1.9.55: put-ins are dated, so a month's set-aside comes off that month's budget, and each goal knows its share. */
class GoalSetAsideTest {
    private val dec1 = LocalDate.of(2026, 12, 1)
    private val jan1 = LocalDate.of(2027, 1, 1)
    private val bag = Goal("g1", "Cricket Kit Bag", "🐷", 2_500_00, 0, LocalDate.of(2027, 3, 28))

    @Test
    fun theMonthsShareIsWhatWasLeftSpreadOverTheMonthsToItsDate() {
        // Dec, Jan, Feb to save ₹2,500 by March: ₹834 a month (rounded up)
        assertEquals(83_334L, bag.needThisMonth(dec1, jan1))
        assertEquals(false, bag.onTrack(dec1, jan1))
        assertEquals(83_334L, bag.stillThisMonth(dec1, jan1))
        // Put in this month: on track, and the share stays what it was when the month began
        val put = bag.copy(savedPaise = 83_400, puts = listOf(LocalDate.of(2026, 12, 4) to 83_400L))
        assertEquals(83_334L, put.needThisMonth(dec1, jan1))
        assertEquals(true, put.onTrack(dec1, jan1))
        assertEquals(0L, put.stillThisMonth(dec1, jan1))
        assertEquals(83_400L, Goals.setAside(listOf(put), dec1, jan1))
        assertEquals(0L, Goals.setAside(listOf(put), jan1, LocalDate.of(2027, 2, 1)))
        assertEquals(mapOf(LocalDate.of(2026, 12, 4) to 83_400L), Goals.setAsideByDay(listOf(put), dec1, jan1))
        // No date: no share, no status
        assertNull(bag.copy(by = null).onTrack(dec1, jan1))
    }

    @Test
    fun putInsSurviveTheRoundTrip() {
        val g = bag.copy(savedPaise = 1_000_00, puts = listOf(LocalDate.of(2026, 11, 2) to 20_000L, LocalDate.of(2026, 12, 4) to 80_000L))
        val back = Goals.fromJson(Goals.toJson(listOf(g))).single()
        assertEquals(g.puts, back.puts)
        assertTrue(Goals.fromJson("""[{"id":"a","name":"Old","target":100,"saved":50}]""").single().puts.isEmpty())
        assertFalse(back.done)
    }
}
