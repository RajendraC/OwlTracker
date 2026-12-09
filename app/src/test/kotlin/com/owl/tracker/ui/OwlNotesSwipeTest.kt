package com.owl.tracker.ui

import androidx.compose.foundation.layout.height
import androidx.compose.material3.Text
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.unit.dp
import com.owl.tracker.ui.screens.OwlNote
import com.owl.tracker.ui.screens.OwlNotes
import androidx.compose.ui.platform.testTag
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** 2.5 fix (the user, 5 Dec): with notes that arrive after the first one, a swipe still moves on to the next note. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w393dp-h852dp-xxhdpi")
class OwlNotesSwipeTest {
    @get:Rule
    val compose = createComposeRule()

    private fun note(k: String, tall: Int = 120) = OwlNote(k) { m -> Text("Note $k", m.height(tall.dp)) }

    @Test
    fun aSwipeMovesOnEvenWhenNotesArriveLater() {
        val notes = mutableStateListOf(note("a"))
        compose.setContent { OwlNotes(notes.toList()) }
        compose.waitForIdle()
        notes += note("b"); notes += note("c")
        compose.waitForIdle()
        compose.onNodeWithTag("owl_notes").performTouchInput { swipeLeft(startX = right - 20f, endX = left + 20f, durationMillis = 200) }
        compose.waitForIdle()
        compose.onNodeWithTag("owl_notes_count").assertTextEquals("2 of 3")
    }

    /** 2.13 (the user, 9 Dec): no gap under a short note: the row is as tall as the note you're on, not the tallest. */
    @Test
    fun theRowIsAsTallAsTheNoteYoureOn() {
        compose.setContent { androidx.compose.foundation.layout.Column { OwlNotes(listOf(note("short", 100), note("tall", 300))); Text("under", Modifier.testTag("under")) } }
        compose.waitForIdle()
        val shortTop = compose.onNodeWithTag("under").fetchSemanticsNode().boundsInRoot.top
        compose.onNodeWithTag("owl_notes").performTouchInput { swipeLeft(startX = right - 20f, endX = left + 20f, durationMillis = 200) }
        compose.waitForIdle()
        compose.onNodeWithTag("owl_notes_count").assertTextEquals("2 of 2")
        val tallTop = compose.onNodeWithTag("under").fetchSemanticsNode().boundsInRoot.top
        val px = compose.density.density
        assertEquals(200f, (tallTop - shortTop) / px, 2f)
    }
}
