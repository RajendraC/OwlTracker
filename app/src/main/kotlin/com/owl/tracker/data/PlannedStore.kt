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
data class PlannedState(
    val items: List<PlannedPay> = emptyList(),
    val notSubs: Set<String> = emptySet(),
    /** AutoPay news the user answered ("Not now", "Keep it"): "<payee key>|<event>|<message time>". */
    val dismissed: Set<String> = emptySet(),
)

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
                fx = com.owl.tracker.core.Foreign.decode(j.optString("fx").take(40)),
            )
        }.distinctBy { it.id }
        val n = o.optJSONArray("notSubs") ?: JSONArray()
        val dm = o.optJSONArray("dismissed") ?: JSONArray()
        PlannedState(
            items, (0 until minOf(n.length(), 200)).map { clean(n.optString(it), 60) }.filter { it.isNotEmpty() }.toSet(),
            (0 until minOf(dm.length(), 300)).map { clean(dm.optString(it), 100) }.filter { it.isNotEmpty() }.toSet(),
        )
    }.getOrDefault(PlannedState())

    fun toJson(s: PlannedState): String = JSONObject()
        .put("items", JSONArray().apply {
            s.items.take(MAX).forEach { p ->
                put(
                    JSONObject().put("id", p.id).put("name", p.name).put("paise", p.paise).put("every", p.every.key).put("next", p.next.toString())
                        .put("bill", p.bill).put("how", p.how.key).put("cat", p.categoryId).put("match", p.match)
                        .put("remind", p.remind).put("ask", p.askUse).apply { p.trialEnds?.let { put("trial", it.toString()) }; p.fx?.let { put("fx", it.encode()) } },
                )
            }
        })
        .put("notSubs", JSONArray(s.notSubs.take(200)))
        .put("dismissed", JSONArray(s.dismissed.toList().takeLast(300)))
        .toString()

    /** A backup's and the phone's together: the phone's own first, then any the backup adds. */
    fun merge(phone: String?, backup: String?): String {
        val a = fromJson(phone); val b = fromJson(backup)
        return toJson(PlannedState((a.items + b.items).distinctBy { it.id }, a.notSubs + b.notSubs, a.dismissed + b.dismissed))
    }
}

/** AutoPay messages read from the bank SMS (1.9.42), as the settings value "mandates": newest 400 kept. */
object MandateStore {
    fun fromJson(raw: String?): List<com.owl.tracker.core.MandateSeen> = runCatching {
        val a = JSONArray(raw?.takeIf { it.isNotBlank() } ?: "[]")
        (0 until minOf(a.length(), 400)).mapNotNull { i ->
            val j = a.optJSONObject(i) ?: return@mapNotNull null
            fun d(k: String) = j.optString(k).takeIf { it.isNotEmpty() }?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
            com.owl.tracker.core.MandateSeen(
                event = runCatching { com.owl.tracker.core.MandateEvent.valueOf(j.optString("e")) }.getOrNull() ?: return@mapNotNull null,
                payee = j.optString("p").filter { !it.isISOControl() }.take(40).ifEmpty { return@mapNotNull null },
                paise = j.optLong("a", 0).coerceIn(0, 1_000_000_000_00L),
                bank = j.optString("b").takeIf { it.isNotEmpty() }?.take(40),
                onCard = j.optBoolean("c", false),
                every = j.optString("f").takeIf { it.isNotEmpty() }?.take(20),
                start = d("s"), end = d("x"), debitOn = d("d"),
                at = j.optLong("t", 0),
            )
        }
    }.getOrDefault(emptyList())

    fun toJson(list: List<com.owl.tracker.core.MandateSeen>): String = JSONArray().apply {
        list.sortedBy { it.at }.takeLast(400).forEach { m ->
            put(JSONObject().put("e", m.event.name).put("p", m.payee).put("a", m.paise).put("c", m.onCard).put("t", m.at).apply {
                m.bank?.let { put("b", it) }; m.every?.let { put("f", it) }
                m.start?.let { put("s", it.toString()) }; m.end?.let { put("x", it.toString()) }; m.debitOn?.let { put("d", it.toString()) }
            })
        }
    }.toString()

    fun merge(old: String?, fresh: List<com.owl.tracker.core.MandateSeen>): String =
        toJson((fromJson(old) + fresh).distinctBy { Triple(it.key, it.event, it.at) })
}
