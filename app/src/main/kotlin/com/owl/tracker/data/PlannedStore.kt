package com.owl.tracker.data

import com.owl.tracker.core.Every
import com.owl.tracker.core.PaidHow
import com.owl.tracker.core.PlannedPay
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate

/**
 * Subscriptions and bills the user added (1.9.41), and the repeating payments they said aren't subscriptions, as
 * the settings value "planned": {"items":[…],"notSubs":[merchant keys]}. Kept in backups: names, amounts and dates
 * only, never a card or account number.
 */
data class PlannedState(val items: List<PlannedPay> = emptyList(), val notSubs: Set<String> = emptySet())

object PlannedStore {
    const val MAX = 60

    private fun clean(s: String, n: Int) = s.filter { !it.isISOControl() }.trim().take(n)
    private fun date(s: String?) = s?.takeIf { it.isNotEmpty() }?.let { runCatching { LocalDate.parse(it) }.getOrNull() }

    fun fromJson(raw: String?): PlannedState = runCatching {
        val o = JSONObject(raw?.takeIf { it.isNotBlank() } ?: "{}")
        val a = o.optJSONArray("items") ?: JSONArray()
        val items = (0 until minOf(a.length(), MAX)).mapNotNull { i ->
            val j = a.optJSONObject(i) ?: return@mapNotNull null
            val id = j.optString("id").filter { it.isLetterOrDigit() || it == '-' }.take(40).ifEmpty { return@mapNotNull null }
            val name = clean(j.optString("name"), 40).ifEmpty { return@mapNotNull null }
            val next = date(j.optString("next")) ?: return@mapNotNull null
            PlannedPay(
                id = id, name = name,
                paise = j.optLong("paise", 0).coerceIn(0, 1_000_000_000_00L),
                every = Every.of(j.optString("every")),
                next = next,
                bill = j.optBoolean("bill", false),
                how = PaidHow.of(j.optString("how")),
                categoryId = clean(j.optString("cat"), 40).ifEmpty { com.owl.tracker.core.Cat.SUBSCRIPTIONS },
                match = clean(j.optString("match"), 60),
                trialEnds = date(j.optString("trial")),
                remind = j.optBoolean("remind", true),
                askUse = j.optBoolean("ask", true),
            )
        }.distinctBy { it.id }
        val n = o.optJSONArray("notSubs") ?: JSONArray()
        PlannedState(items, (0 until minOf(n.length(), 200)).map { clean(n.optString(it), 60) }.filter { it.isNotEmpty() }.toSet())
    }.getOrDefault(PlannedState())

    fun toJson(s: PlannedState): String = JSONObject()
        .put("items", JSONArray().apply {
            s.items.take(MAX).forEach { p ->
                put(
                    JSONObject().put("id", p.id).put("name", p.name).put("paise", p.paise).put("every", p.every.key).put("next", p.next.toString())
                        .put("bill", p.bill).put("how", p.how.key).put("cat", p.categoryId).put("match", p.match)
                        .put("remind", p.remind).put("ask", p.askUse).apply { p.trialEnds?.let { put("trial", it.toString()) } },
                )
            }
        })
        .put("notSubs", JSONArray(s.notSubs.take(200)))
        .toString()

    /** A backup's and the phone's together: the phone's own first, then any the backup adds. */
    fun merge(phone: String?, backup: String?): String {
        val a = fromJson(phone); val b = fromJson(backup)
        return toJson(PlannedState((a.items + b.items).distinctBy { it.id }, a.notSubs + b.notSubs))
    }
}
