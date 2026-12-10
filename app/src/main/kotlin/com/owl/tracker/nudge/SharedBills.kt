package com.owl.tracker.nudge

import com.owl.tracker.data.pickedUp
import android.content.Context
import com.owl.tracker.OwlTrackerApp
import com.owl.tracker.core.Cat
import com.owl.tracker.core.Direction
import com.owl.tracker.data.Category
import com.owl.tracker.data.Source
import com.owl.tracker.data.Txn
import com.owl.tracker.data.TxnPart
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.abs

/**
 * 2.11: bills shared with friends. A bigger payment at a restaurant or a food app is asked about once ("shared?"); when
 * it was, the payment is split: your share stays in its own category and counts, the friends' shares go to
 * To get back, which never counts as spending. A UPI credit from a person close to one share is offered as that
 * share paid back. Kept in its own small store on the phone; the split itself is in the payment, like any split.
 */
object SharedBills {
    private const val PREFS = "shared_bills"
    private const val BILLS = "bills"
    private const val ASKED = "asked"
    private const val JUST_ME = "just_me"
    private const val NOT_PAYBACK = "not_payback"
    private const val MIN = "min_paise"
    const val DEFAULT_MIN = 1_500_00L
    val MIN_CHOICES = listOf(1_000_00L, 1_500_00L, 2_000_00L, 3_000_00L)
    /** 2.16: an amount of the user's own, from ₹100 to ₹1,00,000. */
    const val MIN_OWN_FROM = 100_00L
    const val MIN_OWN_TO = 1_00_000_00L

    /** Payments in these categories are the ones asked about. */
    val FOOD_OUT = setOf(Cat.DINING, Cat.FOOD_DELIVERY)

    /** How long after the bill a payback is looked for. */
    const val PAYBACK_DAYS = 14L

    data class Share(val name: String?, val paise: Long, val paid: Boolean = false, val creditTxId: Long? = null)
    data class Bill(val txId: Long, val merchant: String, val at: Long, val total: Long, val mine: Long, val shares: List<Share>) {
        val owed: Long get() = shares.filterNot { it.paid }.sumOf { it.paise }
        val settled: Boolean get() = shares.all { it.paid }
    }

    private fun prefs(c: Context) = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun minPaise(c: Context): Long = prefs(c).getLong(MIN, DEFAULT_MIN)
    fun setMinPaise(c: Context, paise: Long) = prefs(c).edit().putLong(MIN, paise).apply()

    // ---- the store ----

    fun bills(c: Context): List<Bill> = runCatching {
        val a = JSONArray(prefs(c).getString(BILLS, "[]"))
        (0 until a.length()).map { i ->
            val o = a.getJSONObject(i)
            val sh = o.getJSONArray("shares")
            Bill(
                o.getLong("tx"), o.optString("merchant"), o.optLong("at"), o.getLong("total"), o.getLong("mine"),
                (0 until sh.length()).map { j ->
                    val s = sh.getJSONObject(j)
                    Share(s.optString("name").takeIf { it.isNotBlank() }, s.getLong("paise"), s.optBoolean("paid"), if (s.has("credit")) s.getLong("credit") else null)
                },
            )
        }
    }.getOrDefault(emptyList())

    private fun save(c: Context, bills: List<Bill>) {
        val a = JSONArray()
        bills.takeLast(100).forEach { b ->
            val sh = JSONArray()
            b.shares.forEach { s ->
                sh.put(JSONObject().put("name", s.name ?: "").put("paise", s.paise).put("paid", s.paid).apply { s.creditTxId?.let { put("credit", it) } })
            }
            a.put(JSONObject().put("tx", b.txId).put("merchant", b.merchant).put("at", b.at).put("total", b.total).put("mine", b.mine).put("shares", sh))
        }
        prefs(c).edit().putString(BILLS, a.toString()).apply()
    }

    private fun set(c: Context, key: String) = prefs(c).getStringSet(key, emptySet()).orEmpty()
    private fun add(c: Context, key: String, v: String) {
        val now = (set(c, key).toList() + v).takeLast(300).toSet()
        prefs(c).edit().putStringSet(key, now).apply()
    }

    fun asked(c: Context, txId: Long) = txId.toString() in set(c, ASKED)
    fun markAsked(c: Context, txId: Long) = add(c, ASKED, txId.toString())

    /** Owed to you now: bills with a share still to come back, newest first. */
    fun owed(c: Context): List<Bill> = bills(c).filterNot { it.settled }.sortedByDescending { it.at }

    // ---- the money ----

    /**
     * [total] split between [people] (you included), in whole rupees: your share is the total over people, rounded;
     * the friends' shares share the rest, the last one taking what rounding leaves. ₹3,200 by 3: 1,067 · 1,067 · 1,066.
     */
    fun shares(total: Long, people: Int): Pair<Long, List<Long>> {
        require(people >= 2)
        fun rupees(p: Double) = Math.round(p / 100.0) * 100
        val mine = rupees(total.toDouble() / people).coerceAtMost(total)
        val rest = total - mine
        val each = rupees(rest.toDouble() / (people - 1))
        val friends = List(people - 1) { i -> if (i < people - 2) each else rest - each * (people - 2) }
        return mine to friends
    }

    // ---- which payments to ask about ----

    /** A bigger bank payment at a restaurant or a food app, not split yet, not asked about, not at a "just me" place. */
    fun shouldAsk(c: Context, t: Txn, cats: Map<String, Category>): Boolean =
        t.direction == Direction.DEBIT && t.source.pickedUp && !t.excluded && !t.isSplit &&
            t.categoryId in FOOD_OUT && t.isSpending(cats[t.categoryId]) &&
            t.amountPaise >= minPaise(c) && !asked(c, t.id) && t.merchantKey !in set(c, JUST_ME)

    /** Ones of the last [days] days still to ask about, newest first (the Home note, when the app picked them up itself). */
    suspend fun waiting(c: Context, days: Int = 3): List<Txn> {
        val app = c.applicationContext as? OwlTrackerApp ?: return emptyList()
        if (!Nudges.isOn(c, Nudges.SHARED)) return emptyList()
        val repo = app.container.repo
        val cats = repo.categories().associateBy { it.id }
        val now = app.container.clock.millis()
        return repo.transactions(now - days * 86_400_000L, now + 86_400_000L).filter { shouldAsk(c, it, cats) }.sortedByDescending { it.occurredAt }
    }

    /** "Just me": not asked again for this payment, nor for this place. */
    fun justMe(c: Context, t: Txn) {
        markAsked(c, t.id)
        add(c, JUST_ME, t.merchantKey)
    }

    /** Splits the bill between [people]; [names] are the friends', any of them may be blank. */
    suspend fun split(c: Context, txId: Long, people: Int, names: List<String?> = emptyList()): Boolean {
        val app = c.applicationContext as? OwlTrackerApp ?: return false
        val repo = app.container.repo
        val t = repo.transaction(txId) ?: return false
        markAsked(c, txId)
        val (mine, friends) = shares(t.amountPaise, people.coerceIn(2, 20))
        val ok = repo.setParts(txId, listOf(TxnPart(t.categoryId, mine), TxnPart(Cat.TO_GET_BACK, friends.sum())), keepCategory = true)
        if (!ok) return false
        val bills = bills(c).filterNot { it.txId == txId }
        save(c, bills + Bill(txId, t.merchantName, t.occurredAt, t.amountPaise, mine, friends.mapIndexed { i, p -> Share(names.getOrNull(i)?.trim()?.takeIf { it.isNotEmpty() }, p) }))
        return true
    }

    /** Not shared after all: joined back into its own category, nothing to get back. */
    suspend fun unsplit(c: Context, txId: Long) {
        val app = c.applicationContext as? OwlTrackerApp ?: return
        val t = app.container.repo.transaction(txId) ?: return
        val own = t.parts.firstOrNull { it.categoryId != Cat.TO_GET_BACK }?.categoryId ?: t.categoryId
        app.container.repo.setParts(txId, emptyList(), joinTo = own)
        save(c, bills(c).filterNot { it.txId == txId })
    }

    /**
     * Share [index] of the bill [billTx] paid back; with [creditTxId], that money in goes to To get back, so it's
     * neither income nor spending. [paid] false takes it back.
     */
    suspend fun markPaid(c: Context, billTx: Long, index: Int, paid: Boolean = true, creditTxId: Long? = null, name: String? = null) {
        val app = c.applicationContext as? OwlTrackerApp ?: return
        val bills = bills(c)
        val b = bills.firstOrNull { it.txId == billTx } ?: return
        val s = b.shares.getOrNull(index) ?: return
        if (creditTxId != null && paid) app.container.repo.setCategory(creditTxId, Cat.TO_GET_BACK, rememberForMerchant = false)
        val now = s.copy(paid = paid, creditTxId = if (paid) creditTxId ?: s.creditTxId else null, name = s.name ?: name)
        save(c, bills.map { if (it.txId == billTx) it.copy(shares = it.shares.mapIndexed { i, x -> if (i == index) now else x }) else it })
    }

    /** "No" to a payback: that money in isn't offered again. */
    fun notPayback(c: Context, creditTxId: Long) = add(c, NOT_PAYBACK, creditTxId.toString())

    data class Match(val credit: Txn, val bill: Bill, val index: Int)

    /**
     * Money in from a person (a UPI credit with a sender) within two weeks after a shared bill, close to one share
     * still owed (within ₹10, or 5% for bigger ones): offered as that share paid back.
     */
    fun matchPayback(c: Context, credit: Txn): Match? {
        if (credit.direction != Direction.CREDIT || !credit.source.pickedUp || credit.excluded) return null
        if (credit.id.toString() in set(c, NOT_PAYBACK)) return null
        if (credit.categoryId == Cat.TO_GET_BACK) return null
        if (credit.vpa.isNullOrBlank() && credit.merchantName.isBlank()) return null
        for (b in owed(c)) {
            if (credit.occurredAt < b.at || credit.occurredAt - b.at > PAYBACK_DAYS * 86_400_000L) continue
            val i = b.shares.indexOfFirst { s -> !s.paid && abs(s.paise - credit.amountPaise) <= maxOf(10_00L, s.paise / 20) }
            if (i >= 0) return Match(credit, b, i)
        }
        return null
    }

    /** Money in of the last two weeks that looks like a share paid back, not answered yet (the Home note). */
    suspend fun paybacks(c: Context): List<Match> {
        val app = c.applicationContext as? OwlTrackerApp ?: return emptyList()
        if (owed(c).isEmpty()) return emptyList()
        val now = app.container.clock.millis()
        return app.container.repo.transactions(now - PAYBACK_DAYS * 86_400_000L, now + 86_400_000L)
            .filter { it.direction == Direction.CREDIT }
            .sortedBy { it.occurredAt }
            .mapNotNull { matchPayback(c, it) }
            .distinctBy { it.bill.txId to it.index }
    }

}
