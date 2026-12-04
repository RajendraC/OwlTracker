package com.owl.tracker.data

import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/**
 * A savings goal: a jar the user fills by noting what they've set aside. The money itself stays in their bank;
 * the jar only tracks it. [by] is optional.
 */
data class Goal(
    val id: String, val name: String, val emoji: String, val targetPaise: Long, val savedPaise: Long, val by: LocalDate?,
    /** 1.9.55: each put-in and its day (the last year's), so a month's set-aside comes off that month's budget. */
    val puts: List<Pair<LocalDate, Long>> = emptyList(),
) {
    val fraction: Float get() = if (targetPaise > 0) (savedPaise.toFloat() / targetPaise).coerceIn(0f, 1f) else 0f
    val done: Boolean get() = savedPaise >= targetPaise && targetPaise > 0

    /** What's needed each month from [today] to reach it by [by] (null without a date, or once done). */
    fun perMonth(today: LocalDate): Long? {
        val end = by ?: return null
        if (done) return null
        val months = ChronoUnit.MONTHS.between(today.withDayOfMonth(1), end.withDayOfMonth(1)).coerceAtLeast(1)
        return (targetPaise - savedPaise + months - 1) / months
    }

    /** What was put in from [from] up to (not including) [until]. */
    fun putIn(from: LocalDate, until: LocalDate): Long = puts.filter { !it.first.isBefore(from) && it.first.isBefore(until) }.sumOf { it.second }

    /**
     * This budget month's share of the goal (1.9.55): what was still to save when the month began, spread over the
     * months to [by] (this one included). Null without a date, or once it was full before the month began.
     */
    fun needThisMonth(start: LocalDate, until: LocalDate): Long? {
        val end = by ?: return null
        val before = savedPaise - putIn(start, LocalDate.MAX)
        val still = targetPaise - before
        if (still <= 0) return null
        val months = ChronoUnit.MONTHS.between(start.withDayOfMonth(1), end.withDayOfMonth(1)).coerceAtLeast(1)
        return (still + months - 1) / months
    }

    /** True when this month's share is in (or the goal is full); false when it's behind; null without a date. */
    fun onTrack(start: LocalDate, until: LocalDate): Boolean? {
        if (done) return true
        val need = needThisMonth(start, until) ?: return null
        return putIn(start, until) >= need
    }

    /** Still to put in this month to be on track (0 when on track). */
    fun stillThisMonth(start: LocalDate, until: LocalDate): Long =
        ((needThisMonth(start, until) ?: 0) - putIn(start, until)).coerceIn(0, (targetPaise - savedPaise).coerceAtLeast(0))
}

object Goals {
    const val MAX = 12
    /** Put-ins kept per goal: a year of weekly ones, and more. */
    const val MAX_PUTS = 80

    /** All goals' put-ins from [from] up to [until]: money set aside from that budget month (1.9.55). */
    fun setAside(goals: List<Goal>, from: LocalDate, until: LocalDate): Long = goals.sumOf { it.putIn(from, until) }

    /** Put-ins by day, from [from] up to [until], for the calendar. */
    fun setAsideByDay(goals: List<Goal>, from: LocalDate, until: LocalDate): Map<LocalDate, Long> =
        goals.flatMap { it.puts }.filter { !it.first.isBefore(from) && it.first.isBefore(until) }.groupBy({ it.first }, { it.second }).mapValues { it.value.sum() }
    val PICTURES = listOf("🏖️", "📱", "🚗", "🏠", "🎓", "💍", "✈️", "🛵", "💻", "🎁", "🩺", "🐷")

    fun fromJson(raw: String?): List<Goal> = runCatching {
        val a = JSONArray(raw ?: "[]")
        (0 until minOf(a.length(), MAX)).mapNotNull { i ->
            val o = a.optJSONObject(i) ?: return@mapNotNull null
            val id = o.optString("id").filter { it.isLetterOrDigit() || it == '-' }.take(40).ifEmpty { return@mapNotNull null }
            val name = o.optString("name").filter { !it.isISOControl() }.trim().take(40).ifEmpty { return@mapNotNull null }
            val emoji = o.optString("emoji").takeIf { it in PICTURES } ?: "🐷"
            val target = o.optLong("target", 0).coerceIn(0, 1_000_000_000_00L)
            val saved = o.optLong("saved", 0).coerceIn(0, 1_000_000_000_00L)
            val by = o.optString("by").takeIf { it.isNotEmpty() }?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
            val puts = o.optJSONArray("puts")?.let { pa ->
                (0 until minOf(pa.length(), MAX_PUTS)).mapNotNull { j ->
                    val e = pa.optJSONArray(j) ?: return@mapNotNull null
                    val day = runCatching { LocalDate.parse(e.optString(0)) }.getOrNull() ?: return@mapNotNull null
                    val p = e.optLong(1, 0).takeIf { it > 0 && it <= 1_000_000_000_00L } ?: return@mapNotNull null
                    day to p
                }
            }.orEmpty()
            if (target <= 0) null else Goal(id, name, emoji, target, saved, by, puts)
        }
    }.getOrDefault(emptyList())

    fun toJson(goals: List<Goal>): String = JSONArray().apply {
        goals.take(MAX).forEach { g ->
            put(JSONObject().put("id", g.id).put("name", g.name).put("emoji", g.emoji).put("target", g.targetPaise).put("saved", g.savedPaise).apply {
                g.by?.let { put("by", it.toString()) }
                if (g.puts.isNotEmpty()) put("puts", JSONArray().apply { g.puts.takeLast(MAX_PUTS).forEach { (d, p) -> put(JSONArray().put(d.toString()).put(p)) } })
            })
        }
    }.toString()
}
