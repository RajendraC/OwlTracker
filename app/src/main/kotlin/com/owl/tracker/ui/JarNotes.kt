package com.owl.tracker.ui

import com.owl.tracker.core.Money
import com.owl.tracker.core.TrendKind
import com.owl.tracker.i18n.tr
import com.owl.tracker.i18n.trn
import com.owl.tracker.ui.components.OwlMood

/** 2.18: how a category's month is going, for its jar's colour, its card and the owl. */
enum class JarState { OVER, AHEAD, ON_TRACK, NO_BUDGET, INVESTED }

/**
 * 2.18 (the user, 12 Dec): the owl sits on the jar picked in "Where it went" and says one line about that category.
 * The line explains rather than repeats the numbers: a single payee that pushed it over, how far ahead of the month it
 * is and what a day keeps it on budget, or that it's on track. Its mood goes by the budget first, then the trend.
 */
object JarNotes {
    /** Ahead of the month: this much more of the budget used than of the month gone. */
    const val AHEAD_BY = 0.15
    /** One payee this share of the spending or more is "most of it". */
    const val MOST = 0.6

    fun state(spent: Long, budget: Long?, day: Int, days: Int, investment: Boolean = false): JarState = when {
        investment -> JarState.INVESTED
        budget == null || budget <= 0 -> JarState.NO_BUDGET
        spent > budget -> JarState.OVER
        spent.toDouble() / budget > day.toDouble() / days.coerceAtLeast(1) + AHEAD_BY -> JarState.AHEAD
        else -> JarState.ON_TRACK
    }

    fun mood(state: JarState, spent: Long, budget: Long?, trend: TrendKind?): OwlMood = when (state) {
        JarState.OVER -> OwlMood.of(spent, budget)
        JarState.AHEAD -> OwlMood.WORRIED
        JarState.ON_TRACK -> if (trend == TrendKind.FALLING) OwlMood.CHEERING else OwlMood.HAPPY
        JarState.NO_BUDGET -> OwlMood.CURIOUS
        JarState.INVESTED -> OwlMood.CHEERING
    }

    /**
     * The owl's line. [top] is the biggest payee this month and what went to it; [endLabel] the month's last day
     * ("31 Dec"); [day] today's place in the month (1-based), [days] the month's length.
     */
    fun say(state: JarState, spent: Long, budget: Long?, day: Int, days: Int, endLabel: String, top: Pair<String, Long>?, trend: TrendKind?): String {
        val inr = { p: Long -> Money.formatInr(p) }
        val most = top?.takeIf { spent > 0 && it.second.toDouble() / spent >= MOST }
        val daysLeft = (days - day + 1).coerceAtLeast(1)
        return when (state) {
            JarState.INVESTED -> tr("{0} put away this month. Investing isn't spending.", inr(spent))
            JarState.NO_BUDGET -> if (top != null) tr("No budget yet. {0} is the biggest part so far.", top.first)
                else tr("No budget yet. Give it one in Budgets and I'll keep watch.")
            JarState.OVER -> {
                val b = budget ?: 0L
                when {
                    most != null -> tr("{0} ({1}) pushed this over. Without it, just {2}.", most.first, inr(most.second), inr(spent - most.second))
                    day >= days -> tr("{0} over budget this month.", inr(spent - b))
                    else -> tr("{0} over budget, with {1} to go.", inr(spent - b), trn(days - day, "{0} day", "{0} days"))
                }
            }
            JarState.AHEAD -> {
                val left = (budget ?: 0L) - spent
                if (most != null) tr("{0} is most of it. {1} left until {2}.", most.first, inr(left), endLabel)
                else tr("{0}% used with {1}% of the month gone. About {2} a day keeps it on budget.",
                    (spent * 100 / (budget ?: 1L).coerceAtLeast(1)).toInt(), day * 100 / days.coerceAtLeast(1), inr(left / daysLeft))
            }
            JarState.ON_TRACK -> {
                val left = (budget ?: 0L) - spent
                if (trend == TrendKind.FALLING) tr("Less than usual. {0} left for the month.", inr(left))
                else tr("On track: {0} left, about {1} a day.", inr(left), inr(left / daysLeft))
            }
        }
    }
}
