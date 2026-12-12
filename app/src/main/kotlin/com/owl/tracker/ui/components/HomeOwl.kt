package com.owl.tracker.ui.components

import android.content.Context
import android.provider.Settings
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.owl.tracker.i18n.tr
import com.owl.tracker.nudge.WidgetMood
import kotlinx.coroutines.delay
import java.time.LocalDate

/** The widget owl's frames for a mood (Home plays the very same pictures, outline and all). */
private fun framesOf(m: WidgetMood): Pair<IntArray, IntArray> = when (m) {
    WidgetMood.PROUD -> OwlFrames.PROUD to OwlFrames.PROUD_MS
    WidgetMood.HAPPY -> OwlFrames.HAPPY to OwlFrames.HAPPY_MS
    WidgetMood.CALM -> OwlFrames.CALM to OwlFrames.CALM_MS
    WidgetMood.ANXIOUS -> OwlFrames.ANXIOUS to OwlFrames.ANXIOUS_MS
    WidgetMood.WORRIED -> OwlFrames.WORRIED to OwlFrames.WORRIED_MS
    WidgetMood.SAD -> OwlFrames.SAD to OwlFrames.SAD_MS
    WidgetMood.ANGRY -> OwlFrames.ANGRY to OwlFrames.ANGRY_MS
}

/** Plays [frames] for [ms] each, looping; the first frame only when not [play]. */
@Composable
private fun FrameOwl(frames: IntArray, ms: IntArray, play: Boolean, modifier: Modifier = Modifier) {
    var i by remember(frames) { mutableIntStateOf(0) }
    if (play) LaunchedEffect(frames) { while (true) { delay(ms[i].toLong()); i = (i + 1) % frames.size } }
    Image(painterResource(frames[i.coerceIn(0, frames.size - 1)]), contentDescription = null, modifier = modifier)
}

/** The mood owl from the widget's frames, playing unless animations are off (or under test). Used by the welcome. */
@Composable
fun FramedOwl(mood: WidgetMood, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val still = remember { Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f || !com.owl.tracker.ui.AppViewModel.greetingsOn }
    val (frames, ms) = framesOf(mood)
    FrameOwl(frames, ms, play = !still, modifier = modifier)
}

/**
 * 2.7: the optional morning check-in (off unless turned on in Settings → Owl nudges). Once a day the owl asks how the
 * person feels about money; an answer or a "Not today" puts it away until tomorrow. Kept on the phone only.
 */
object OwlCheckIn {
    private fun prefs(c: Context) = c.getSharedPreferences("owl", Context.MODE_PRIVATE)
    fun isOn(c: Context) = prefs(c).getBoolean("checkin_on", false)
    fun setOn(c: Context, on: Boolean) = prefs(c).edit().putBoolean("checkin_on", on).apply()
    fun doneToday(c: Context, today: LocalDate) = prefs(c).getString("checkin_day", null) == today.toString()
    fun answer(c: Context, today: LocalDate, feel: String) {
        val p = prefs(c)
        // The last 90 answers, "2026-12-06:tight", for the owl to look back on later
        val past = (p.getString("checkin_log", "") ?: "").split(';').filter { it.isNotBlank() }.takeLast(89)
        p.edit().putString("checkin_day", today.toString()).putString("checkin_log", (past + "$today:$feel").joinToString(";")).apply()
    }
}

/** What the owl can say: its one thing, the answers to the questions, and its replies to the check-in. */
class OwlTalk(
    val mood: WidgetMood,
    val oneThing: String,
    val questions: List<Pair<String, String>>,
    val replyCalm: String,
    val replyOkay: String,
    val replyTight: String,
)

/**
 * 2.7 (the user's pick, 6 Dec): one owl on Home, sitting on a branch above the budget card. Its face shows the month's
 * mood (the widget's frames); it says nothing by itself. A "…" means it has one thing to say: tap it and it says it,
 * then goes quiet. Tap the owl and you can ask it a few things, answered from the phone's own data. With the morning
 * check-in turned on, it asks once a day how you feel about money. The strip is tall enough for the owl and a bubble
 * of any length, so nothing is cut off.
 */
@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
fun OwlPerch(talk: OwlTalk, today: LocalDate, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val still = remember { Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f || !com.owl.tracker.ui.AppViewModel.greetingsOn }
    var speaking by rememberSaveable { mutableStateOf<String?>(null) }
    var asking by rememberSaveable { mutableStateOf(false) }
    var checkIn by remember { mutableStateOf(OwlCheckIn.isOn(context) && !OwlCheckIn.doneToday(context, today)) }
    // A line said goes away by itself after a while
    LaunchedEffect(speaking) { if (speaking != null && !still) { delay(6_000); speaking = null } }
    val brown = Color(0xFF5A2F14)
    val cream = Color(0xFFFFFBF3)
    // On the cream bubble, whatever the theme: brown on a light tan chip 9:1, the muted brown 6:1
    val chip = Color(0xFFF1E4D0)
    val chipEdge = Color(0xFFE2CFB3)
    val muted = Color(0xFF7A5A44)
    val bubble = Modifier.shadow(3.dp, RoundedCornerShape(18.dp)).clip(RoundedCornerShape(18.dp)).background(cream)
    Box(modifier.fillMaxWidth().heightIn(min = 92.dp).testTag("owl_perch")) {
        // The branch, from the left edge, with two leaves
        Canvas(Modifier.matchParentSize()) {
            val y = size.height - 10.dp.toPx()
            val bark = Color(0xFF7A4E2E)
            drawLine(bark, Offset(0f, y + 4.dp.toPx()), Offset(size.width * 0.5f, y - 6.dp.toPx()), 7.dp.toPx(), StrokeCap.Round)
            val twig = Offset(size.width * 0.33f, y - 3.dp.toPx())
            drawLine(bark, twig, Offset(twig.x + 18.dp.toPx(), twig.y - 16.dp.toPx()), 4.dp.toPx(), StrokeCap.Round)
            for ((dx, dy) in listOf(20f to -18f, 28f to -12f, -48f to 2f)) {
                drawOval(Color(0xFF6EAA6E), Offset(twig.x + dx.dp.toPx() - 7.dp.toPx(), twig.y + dy.dp.toPx() - 4.dp.toPx()), androidx.compose.ui.geometry.Size(14.dp.toPx(), 8.dp.toPx()))
            }
        }
        val (frames, ms) = framesOf(talk.mood)
        FrameOwl(
            frames, ms, play = !still,
            modifier = Modifier.align(Alignment.BottomStart).padding(start = 22.dp, bottom = 6.dp).size(66.dp, 74.dp)
                .clickable(onClickLabel = tr("Ask the owl")) { asking = true }
                .semantics { contentDescription = tr("The owl. Tap to ask it something.") }
                .testTag("home_owl"),
        )
        val side = Modifier.align(Alignment.BottomStart).padding(start = 96.dp, end = 12.dp, bottom = 20.dp)
        when {
            checkIn -> Column(side.then(bubble).padding(horizontal = 14.dp, vertical = 10.dp).testTag("owl_checkin"), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(tr("Good morning! How do you feel about money today?"), style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold), color = brown)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(Triple("calm", tr("Calm"), talk.replyCalm), Triple("okay", tr("Okay"), talk.replyOkay), Triple("tight", tr("A bit tight"), talk.replyTight)).forEach { (key, label, reply) ->
                        // The bubble is always cream, so its buttons use its own colours, not the theme's (12 Dec: white on cream in dark mode)
                        Text(label, style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold), color = brown,
                            modifier = Modifier.clip(RoundedCornerShape(50)).background(chip).border(1.dp, chipEdge, RoundedCornerShape(50)).clickable {
                                OwlCheckIn.answer(context, today, key); checkIn = false; speaking = reply
                            }.padding(horizontal = 12.dp, vertical = 6.dp).testTag("checkin_$key"))
                    }
                    Text(tr("Not today"), style = MaterialTheme.typography.labelLarge, color = muted,
                        modifier = Modifier.clip(RoundedCornerShape(50)).clickable { OwlCheckIn.answer(context, today, "skip"); checkIn = false }
                            .padding(horizontal = 8.dp, vertical = 6.dp).testTag("checkin_skip"))
                }
            }
            speaking != null -> Text(
                speaking!!, style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold), color = brown,
                modifier = side.then(bubble).clickable(onClickLabel = tr("Close")) { speaking = null }.padding(horizontal = 14.dp, vertical = 9.dp).testTag("owl_bubble"),
            )
            else -> Row(
                Modifier.align(Alignment.BottomStart).padding(start = 92.dp, bottom = 52.dp).then(bubble).clickable(onClickLabel = tr("Hear what the owl has to say")) { speaking = talk.oneThing }
                    .padding(horizontal = 12.dp, vertical = 9.dp).semantics { contentDescription = tr("The owl has something to say") }.testTag("owl_more"),
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) { repeat(3) { Box(Modifier.size(6.dp).clip(CircleShape).background(brown)) } }
        }
    }
    if (asking) {
        var picked by rememberSaveable { mutableIntStateOf(-1) }
        ModalBottomSheet(onDismissRequest = { asking = false }, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 24.dp).navigationBarsPadding().testTag("ask_owl"), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(tr("Ask the owl"), style = MaterialTheme.typography.titleLarge)
                Text(tr("Answers come from your own data, on this phone."), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    talk.questions.forEachIndexed { i, (q, _) ->
                        val on = i == picked
                        Text(q, style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold), color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.clip(RoundedCornerShape(50)).background(if (on) INVESTED.copy(alpha = 0.14f) else MaterialTheme.colorScheme.surfaceVariant)
                                .then(if (on) Modifier.border(2.dp, INVESTED, RoundedCornerShape(50)) else Modifier)
                                .clickable { picked = i }.padding(horizontal = 14.dp, vertical = 9.dp).testTag("ask_$i"))
                    }
                }
                if (picked in talk.questions.indices) Column(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Color(0xFFFFF6E4)).padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(tr("The owl says"), style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold), color = Color(0xFFB8741F))
                    Text(talk.questions[picked].second, style = MaterialTheme.typography.titleSmall, color = brown, modifier = Modifier.testTag("owl_answer"))
                }
            }
        }
    }
}
