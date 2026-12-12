package com.owl.tracker.ui

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement

/*
 * Helpers for the Robolectric journeys.
 *
 * Lists are lazy, so a row below the fold doesn't exist until it is scrolled into view: every wait
 * also scrolls any list on screen towards what it is looking for, the way a person would.
 * Taps check the target is really on screen, then trigger its click action directly, so a snackbar
 * that happens to be passing over a button doesn't swallow the tap.
 */

private fun ComposeTestRule.exists(m: SemanticsMatcher): Boolean =
    onAllNodes(m, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

/** Scrolls each scrollable list until one shows a node matching [m]. */
private fun ComposeTestRule.scrollListsTo(m: SemanticsMatcher): Boolean {
    val lists = onAllNodes(hasScrollToNodeAction())
    val count = runCatching { lists.fetchSemanticsNodes().size }.getOrDefault(0)
    for (i in 0 until count) {
        try {
            lists[i].performScrollToNode(m)
            waitForIdle()
            if (exists(m)) return true
        } catch (e: Throwable) {
            // Not in this list
        }
    }
    return false
}

/** Waits for background database work, scrolling lists as needed, until a node matching [m] exists. */
fun ComposeTestRule.waitForNode(m: SemanticsMatcher, timeoutMs: Long = 10_000) {
    val end = System.currentTimeMillis() + timeoutMs
    while (true) {
        try {
            waitUntil(250) { exists(m) }
            return
        } catch (e: Throwable) {
            // keep looking
        }
        if (scrollListsTo(m)) return
        if (System.currentTimeMillis() > end) throw AssertionError("Nothing on screen matches ${m.description} after ${timeoutMs} ms")
    }
}

fun ComposeTestRule.waitForText(text: String, substring: Boolean = true, timeoutMs: Long = 10_000) =
    waitForNode(hasText(text, substring = substring), timeoutMs)

fun ComposeTestRule.waitForTag(tag: String, timeoutMs: Long = 10_000) =
    waitForNode(hasTestTag(tag), timeoutMs)

fun ComposeTestRule.tapText(text: String, substring: Boolean = false) {
    waitForText(text, substring)
    tap(onAllNodes(hasText(text, substring = substring))[0])
}

fun ComposeTestRule.tapTag(tag: String) {
    waitForTag(tag)
    tap(onNode(hasTestTag(tag)), hasTestTag(tag))
}

fun ComposeTestRule.typeInto(tag: String, value: String) {
    waitForTag(tag)
    onNode(hasTestTag(tag)).performScrollToSafe().performTextReplacement(value)
    waitForIdle()
}

/**
 * The first-time budget as one monthly total. With a month or more of payments the setup opens on a slider for each
 * category, so this switches to the single amount first.
 */
fun ComposeTestRule.setMonthlyTotal(rupees: String) {
    waitForNode(hasTestTag("one_total") or hasTestTag("budget_input"), 20_000)
    if (exists(hasTestTag("one_total"))) tapTag("one_total")
    typeInto("budget_input", rupees)
}

private fun ComposeTestRule.tap(node: SemanticsNodeInteraction, m: SemanticsMatcher? = null) {
    // Just after typing, the keyboard (and a screen's ime padding with it) can still be moving: give the scroll a few tries
    val end = System.currentTimeMillis() + 3_000
    var tries = 0
    val before = if (m != null) where() else ""
    while (true) {
        node.performScrollToSafe()
        waitForIdle()
        // 2.18: inside a row that scrolls sideways (Home's cards), that row takes the scroll: scroll the page too
        if (m != null && tries++ > 0 && runCatching { node.assertIsDisplayed() }.isFailure) { scrollPageTowards(node); node.performScrollToSafe(); waitForIdle() }
        if (runCatching { node.assertIsDisplayed() }.isSuccess || System.currentTimeMillis() > end) break
        Thread.sleep(200)
    }
    if (runCatching { node.assertIsDisplayed() }.isFailure) {
        val b = runCatching { node.fetchSemanticsNode().boundsInRoot }.getOrNull()
        val root = runCatching { onRoot().fetchSemanticsNode().boundsInRoot }.getOrNull()
        val scrollers = runCatching {
            onAllNodes(androidx.compose.ui.test.SemanticsMatcher.keyIsDefined(SemanticsActions.ScrollBy)).fetchSemanticsNodes().map {
                (it.config.getOrElseNullable(androidx.compose.ui.semantics.SemanticsProperties.TestTag) { null } ?: "?") + " " + it.boundsInRoot +
                    " v=" + it.config.getOrElseNullable(androidx.compose.ui.semantics.SemanticsProperties.VerticalScrollAxisRange) { null }?.let { r -> r.value() to r.maxValue() } +
                    " h=" + it.config.getOrElseNullable(androidx.compose.ui.semantics.SemanticsProperties.HorizontalScrollAxisRange) { null }?.let { r -> r.value() to r.maxValue() }
            }
        }.getOrNull()
        throw AssertionError("${m?.description ?: "node"} not displayed: at $b, root $root, scrollers $scrollers\nBEFORE: $before\nAFTER: ${where()}")
    }
    node.performSemanticsAction(SemanticsActions.OnClick)
    waitForIdle()
}

private fun ComposeTestRule.where(): String = runCatching {
    onAllNodes(androidx.compose.ui.test.SemanticsMatcher("cards and jars") { n ->
        n.config.getOrElseNullable(androidx.compose.ui.semantics.SemanticsProperties.TestTag) { null }?.let { t -> t.startsWith("cat_") || t.startsWith("where_") || t.startsWith("orbit_") || t == "ring_up" } == true
    }, useUnmergedTree = true).fetchSemanticsNodes().joinToString("; ") {
        it.config[androidx.compose.ui.semantics.SemanticsProperties.TestTag] + " " + it.boundsInRoot.let { r -> "(${r.left.toInt()},${r.top.toInt()},${r.right.toInt()},${r.bottom.toInt()})" }
    }
}.getOrDefault("?")

/** Scrolls the page (the list that scrolls up and down) by however far [node] is from its middle. */
private fun ComposeTestRule.scrollPageTowards(node: SemanticsNodeInteraction) {
    // boundsInRoot is clipped to what's on screen (0,0 when below the fold): use the node's own place and size
    val sn = runCatching { node.fetchSemanticsNode() }.getOrNull() ?: return
    val target = androidx.compose.ui.geometry.Rect(sn.positionInRoot, androidx.compose.ui.geometry.Size(sn.size.width.toFloat(), sn.size.height.toFloat()))
    val vertical = androidx.compose.ui.test.SemanticsMatcher.keyIsDefined(androidx.compose.ui.semantics.SemanticsProperties.VerticalScrollAxisRange) and
        androidx.compose.ui.test.SemanticsMatcher.keyIsDefined(SemanticsActions.ScrollBy)
    val pages = onAllNodes(vertical)
    val n = runCatching { pages.fetchSemanticsNodes().size }.getOrDefault(0)
    for (i in 0 until n) {
        val page = runCatching { pages[i].fetchSemanticsNode().boundsInRoot }.getOrNull() ?: continue
        val dy = target.center.y - page.center.y
        runCatching { pages[i].performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, dy) } }
        waitForIdle()
        return
    }
}

private fun SemanticsNodeInteraction.performScrollToSafe(): SemanticsNodeInteraction = try {
    performScrollTo()
} catch (e: Throwable) {
    this
}

/**
 * Text on screen that doesn't fit, as a list of findings: a word or an amount broken across lines ("Groce / ries",
 * "₹6,00,7 / 99"), or an amount or a short label cut off with "…" ("₹1,14…", "Novem…"). Long tokens (SMS text, UPI
 * IDs) may still break and long names may still end in "…": those are expected.
 */
fun ComposeTestRule.textProblems(): List<String> {
    val found = mutableListOf<String>()
    val nodes = onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsActions.GetTextLayoutResult), useUnmergedTree = true).fetchSemanticsNodes()
    for (node in nodes) {
        val results = mutableListOf<androidx.compose.ui.text.TextLayoutResult>()
        runCatching { node.config[SemanticsActions.GetTextLayoutResult].action?.invoke(results) }
        val r = results.firstOrNull() ?: continue
        val text = r.layoutInput.text.text
        for (i in 0 until r.lineCount - 1) {
            val end = r.getLineEnd(i)
            if (end in 1 until text.length && text[end - 1].isLetterOrDigit() && text[end].isLetterOrDigit()) {
                val from = text.lastIndexOfAny(charArrayOf(' ', '\n'), end - 1) + 1
                val to = text.indexOfAny(charArrayOf(' ', '\n'), end).let { if (it < 0) text.length else it }
                val word = text.substring(from, to)
                if (word.length <= 16) found += "\"${text.substring(from, end)} / ${text.substring(end, to)}\" in \"${text.take(60)}\""
            }
        }
        val last = r.lineCount - 1
        if (last >= 0 && r.isLineEllipsized(last) && ('₹' in text || text.length <= 12)) found += "cut off: \"${text.take(60)}\""
        if (!r.layoutInput.softWrap && r.didOverflowWidth && r.layoutInput.overflow == androidx.compose.ui.text.style.TextOverflow.Clip &&
            ('₹' in text || text.length <= 12)) found += "clipped: \"${text.take(60)}\""
    }
    return found.distinct()
}

/** 2.8: with Home offers on, setup ends with the owl's bell (Android 13+) and "Your tijori is ready": step past both. */
fun ComposeTestRule.passSetupSteps() {
    waitUntil(10_000) {
        onAllNodes(hasTestTag("setup_nudges_later")).fetchSemanticsNodes().isNotEmpty() ||
            onAllNodes(hasTestTag("ready_home")).fetchSemanticsNodes().isNotEmpty() ||
            onAllNodes(hasTestTag("budget_hero")).fetchSemanticsNodes().isNotEmpty()
    }
    if (onAllNodes(hasTestTag("setup_nudges_later")).fetchSemanticsNodes().isNotEmpty()) tapTag("setup_nudges_later")
    waitUntil(10_000) { onAllNodes(hasTestTag("ready_home")).fetchSemanticsNodes().isNotEmpty() || onAllNodes(hasTestTag("budget_hero")).fetchSemanticsNodes().isNotEmpty() }
    if (onAllNodes(hasTestTag("ready_home")).fetchSemanticsNodes().isNotEmpty()) tapTag("ready_home")
}

/** 2.18: picks a category's jar in Home's "Where it went" (bringing its card), unless it's picked already: a tap on the picked jar opens it. */
fun ComposeTestRule.pickJar(id: String) {
    waitForTag("orbit_$id")
    val picked = onNode(hasTestTag("orbit_$id")).fetchSemanticsNode().config.getOrElseNullable(androidx.compose.ui.semantics.SemanticsProperties.Selected) { null } == true
    if (!picked) tapTag("orbit_$id")
    waitForIdle()
}
