package com.owl.tracker.sms

import kotlinx.coroutines.sync.withLock
import com.owl.tracker.data.MerchantOverride
import com.owl.tracker.data.NewTxn
import com.owl.tracker.data.Repository
import com.owl.tracker.data.Source
import com.owl.tracker.core.Cat
import com.owl.tracker.core.Categorizer
import com.owl.tracker.core.CategoryGroups
import com.owl.tracker.core.RuleMatch
import com.owl.tracker.core.Deduper
import com.owl.tracker.core.Direction
import com.owl.tracker.core.ImportFilters
import com.owl.tracker.core.Institutions
import com.owl.tracker.core.KnownMerchant
import com.owl.tracker.core.MerchantRegistry
import com.owl.tracker.core.ParseResult
import com.owl.tracker.core.ParsedTransaction
import com.owl.tracker.core.PaymentNotifications
import com.owl.tracker.core.RejectReason
import com.owl.tracker.core.SampleSms
import com.owl.tracker.core.SmsParser
import com.owl.tracker.core.TxKind
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId

/**
 * Reads the inbox, keeps only bank/card/UPI transactions, applies the user's import choices,
 * removes duplicates and writes the result. Personal messages and OTPs are dropped in memory and
 * never stored.
 */
class ImportEngine(
    private val sms: SmsSource,
    private val repo: Repository,
    private val clock: Clock,
    /** The installed app of a bank (by sender id), if any: a card bill payment shows that bank's icon. */
    private val bankApp: (String?) -> String? = { null },
) {

    private val zone: ZoneId get() = clock.zone

    data class Candidate(
        val tx: ParsedTransaction,
        val known: KnownMerchant?,
        val merchantName: String,
        val merchantKey: String,
    ) {
        val smsId: Long get() = tx.smsId
    }

    data class SenderGroup(val id: String, val name: String, val detail: String)

    /**
     * A message the parser left out, kept in memory only for the "See what was skipped" list.
     * Messages from people keep neither sender nor text, and OTPs keep no text.
     */
    data class Skipped(val sender: String?, val reason: RejectReason, val body: String?, val timestamp: Long)

    /** One read of the inbox covering the longest range the user can pick (12 months). */
    data class Scan(
        val candidates: List<Candidate>,   // newest first
        val messagesRead: List<Long>,      // timestamps of every message read, for "ignored" counts
        val groups: List<SenderGroup>,
        val skipped: List<Skipped> = emptyList(),  // newest first
    )

    /**
     * Reads the inbox, or with [sample] the 21 built-in example messages instead (for trying the app,
     * store screenshots and Play review). Sample messages get negative ids so they can never collide
     * with a real message's id.
     */
    suspend fun scan(months: Int = MAX_MONTHS, sample: Boolean = false): Scan {
        val since = LocalDate.now(clock).minusMonths(months.toLong()).atStartOfDay(zone).toInstant().toEpochMilli()
        val messages = if (sample) {
            SampleSms.messages(clock.millis()).map { it.copy(id = -it.id) }.filter { it.timestamp >= since }
        } else {
            sms.read(since)
        }
        val candidates = ArrayList<Candidate>()
        val skipped = ArrayList<Skipped>()
        val rates = repo.settings().rates
        for (m in messages) {
            when (val r = SmsParser.parse(m, rates)) {
                is ParseResult.Accepted -> candidates += toCandidate(r.tx)
                is ParseResult.Rejected -> skipped += Skipped(
                    sender = if (r.reason == RejectReason.PERSONAL_SENDER) null else m.address,
                    reason = r.reason,
                    body = if (r.reason == RejectReason.PERSONAL_SENDER || r.reason == RejectReason.OTP) null else m.body,
                    timestamp = m.timestamp,
                )
            }
        }
        candidates.sortByDescending { it.tx.timestamp }
        skipped.sortByDescending { it.timestamp }
        val groups = candidates.groupBy { it.tx.senderGroup }.map { (id, list) ->
            val name = list.first().tx.institutionName ?: "Unrecognised senders"
            val accounts = list.mapNotNull { c -> c.tx.accountLast4?.let { (if (c.tx.isCard) "Card ••" else "A/c ••") + it } }
                .groupingBy { it }.eachCount().entries.sortedByDescending { it.value }.take(2).map { it.key }
            val headers = list.map { it.tx.sender }.groupingBy { it }.eachCount().entries.sortedByDescending { it.value }
            val detail = if (id == Institutions.UNRECOGNISED) "${headers.size} senders · may not be transactions"
            else (accounts + listOfNotNull(headers.firstOrNull()?.key)).joinToString(" · ")
            SenderGroup(id, name, detail)
        }.sortedWith(compareBy<SenderGroup> { it.id == Institutions.UNRECOGNISED }.thenByDescending { g -> candidates.count { it.tx.senderGroup == g.id } })
        return Scan(candidates, messages.map { it.timestamp }, groups, skipped)
    }

    fun toCandidate(t: ParsedTransaction): Candidate {
        val known = MerchantRegistry.match(t.merchantRaw, t.vpa)
        // No shop name, only a UPI ID ("At *5287@ca"): the UPI ID is the payee, never the bank that sent the SMS
        val upiOnly = known == null && t.merchantRaw == null && t.vpa != null && t.kind == TxKind.NORMAL
        val name = known?.takeUnless { it.keepName && t.merchantRaw != null }?.displayName
            ?: t.merchantRaw
            ?: if (upiOnly) "UPI ${t.vpa}" else null
            ?: when (t.kind) {
                TxKind.CASH_WITHDRAWAL -> "ATM withdrawal"
                TxKind.CARD_BILL_PAYMENT -> "Card bill payment"
                TxKind.SALARY -> "Salary"
                else -> t.institutionName ?: "Unknown"
            }
        return Candidate(t, known, name, MerchantRegistry.keyFor(known, if (upiOnly) null else t.merchantRaw ?: name, t.vpa))
    }

    fun rangeStart(filters: ImportFilters): Long =
        filters.startDate(LocalDate.now(clock)).atStartOfDay(zone).toInstant().toEpochMilli()

    /** Candidates that pass the filters and the date range, newest first. */
    fun selectable(scan: Scan, filters: ImportFilters): List<Candidate> {
        val from = rangeStart(filters)
        return scan.candidates.filter { it.tx.timestamp >= from && filters.accepts(it.tx) }
    }

    fun messagesInRange(scan: Scan, filters: ImportFilters, group: String): Int {
        val from = rangeStart(filters)
        return scan.candidates.count { it.tx.senderGroup == group && it.tx.timestamp >= from }
    }

    fun ignoredInRange(scan: Scan, filters: ImportFilters): Int {
        val from = rangeStart(filters)
        val read = scan.messagesRead.count { it >= from }
        val tx = scan.candidates.count { it.tx.timestamp >= from }
        return (read - tx).coerceAtLeast(0)
    }

    fun skippedInRange(scan: Scan, filters: ImportFilters): List<Skipped> {
        val from = rangeStart(filters)
        return scan.skipped.filter { it.timestamp >= from }
    }

    fun monthOf(c: Candidate): YearMonth = YearMonth.from(Instant.ofEpochMilli(c.tx.timestamp).atZone(zone))

    data class Result(val saved: Int, val needsReview: Int, val duplicates: Int, val leftOut: Int, val removed: Int, val byGroup: Map<String, Int>)

    /**
     * Writes the chosen candidates. With [replaceRange] (re-import from Settings), SMS transactions in the
     * range that are no longer chosen are removed first; transactions you edited and still chose are kept as they are.
     */
    suspend fun commit(
        chosen: List<Candidate>,
        filters: ImportFilters,
        leftOut: Int,
        replaceRange: Boolean,
        sample: Boolean = false,
        onProgress: (Float) -> Unit = {},
    ): Result {
        val from = rangeStart(filters)
        val removed = if (replaceRange) repo.removeSmsTransactionsNotIn(from, chosen.map { it.smsId }.toSet()) else 0
        val known = repo.existingSmsIds()
        val existing = repo.smsTransactionsSince(from - Deduper.WINDOW_MS)
        val deduper = Deduper(existing.map { Deduper.DedupeEntry(it.amountPaise, it.direction, it.occurredAt, it.accountLabel?.filter { ch -> ch.isDigit() }?.takeLast(4), it.refNo) })
        val categorizer = Categorizer(repo.rules(), repo.settings().kids)
        val chosenNames = repo.merchantOverrides()
        val accountFor = repo.settings().accountFor

        var duplicates = 0
        val rows = ArrayList<NewTxn>()
        // Oldest first, so the first copy of a duplicated payment is the one kept.
        for (c in chosen.sortedBy { it.tx.timestamp }) {
            if (c.smsId in known) continue
            if (!deduper.offer(Deduper.entryOf(c.tx))) { duplicates++; continue }
            rows += c.toNewTxn(categorizer, chosenNames, accountFor)
        }
        var saved = 0
        val chunks = rows.chunked(100)
        chunks.forEachIndexed { i, chunk ->
            saved += repo.insertAll(chunk)
            onProgress((i + 1).toFloat() / chunks.size)
        }
        if (chunks.isEmpty()) onProgress(1f)
        saved -= runCatching { foldFees(from) }.getOrDefault(0)

        val latest = chosen.maxOfOrNull { it.tx.timestamp } ?: 0L
        repo.updateSettings { s ->
            if (sample) {
                // Sample data never turns on inbox sync.
                s.copy(filters = filters, smsEnabled = false, sampleData = true, parserVersion = SmsParser.VERSION, categoriesVersion = CATEGORIES_VERSION)
            } else {
                // A full import reads everything with today's parser: nothing to look back for later
                s.copy(
                    filters = filters,
                    smsEnabled = true,
                    lastSyncAt = clock.millis(),
                    lastSmsTimestamp = maxOf(s.lastSmsTimestamp, latest, clock.millis() - 60_000),
                    parserVersion = SmsParser.VERSION,
                    categoriesVersion = CATEGORIES_VERSION,
                )
            }
        }
        return Result(
            saved = saved,
            needsReview = rows.count { it.needsReview },
            duplicates = duplicates,
            leftOut = leftOut,
            removed = removed,
            byGroup = rows.groupingBy { it.senderGroup ?: Institutions.UNRECOGNISED }.eachCount(),
        )
    }

    /**
     * Incremental sync with the saved filters: on app open, pull to refresh and every 6 hours.
     * Returns how many new transactions were added.
     */
    suspend fun syncNew(): Int = SYNC.withLock { syncNewLocked() }

    private suspend fun syncNewLocked(): Int {
        val s = repo.settings()
        if (s.onboarded) { fixMoneyIn(); dropReminders(); sortIntoNewCategories(); separateUpiPayees(); runCatching { fixNotificationPayments() } }
        if (!s.onboarded || !s.smsEnabled || !sms.hasPermission()) return 0
        val rangeFrom = rangeStart(s.filters)
        val since = maxOf(rangeFrom, s.lastSmsTimestamp - OVERLAP_MS)
        // After an update that reads more kinds of message, look back over the whole import period once, but only
        // for messages of the new kinds: anything an older version read and the user has since deleted stays deleted.
        val catchUp = s.parserVersion < SmsParser.VERSION
        val messages = sms.read(if (catchUp) rangeFrom else since)
        val known = repo.existingSmsIds()
        val fresh = messages.filter { it.id !in known }
            .mapNotNull { (SmsParser.parse(it, s.rates) as? ParseResult.Accepted)?.tx }
            .filter { it.timestamp >= since || it.format > s.parserVersion }
            .filter { s.filters.accepts(it) }
            .map { toCandidate(it) }
        var added = 0
        if (fresh.isNotEmpty()) {
            val oldest = minOf(since, fresh.minOf { it.tx.timestamp })
            val existing = repo.smsTransactionsSince(oldest - Deduper.WINDOW_MS)
            val deduper = Deduper(existing.map { Deduper.DedupeEntry(it.amountPaise, it.direction, it.occurredAt, it.accountLabel?.filter { ch -> ch.isDigit() }?.takeLast(4), it.refNo) })
            val categorizer = Categorizer(repo.rules(), repo.settings().kids)
            val chosenNames = repo.merchantOverrides()
            val accountFor = repo.settings().accountFor
            val rows = fresh.sortedBy { it.tx.timestamp }.filter { deduper.offer(Deduper.entryOf(it.tx)) }.map { it.toNewTxn(categorizer, chosenNames, accountFor) }
            // 2.14: a payment already read from a payment app's notification: its SMS takes its place, not a second one.
            // 2.15: only within 2 minutes (more payments can come in 20); read the other way round, the SMS is right;
            // 2 to 30 minutes apart, both are kept and the later one is a possible double.
            val fromApps = repo.notificationTransactionsSince(oldest - PaymentNotifications.DOUBLE_WINDOW_MS).toMutableList()
            val doubles = mutableListOf<Pair<NewTxn, Long>>()
            val toAdd = rows.filter { r ->
                fun near(window: Long, sameWay: Boolean) = fromApps
                    .filter { it.amountPaise == r.amountPaise && (it.direction == r.direction) == sameWay && kotlin.math.abs(it.occurredAt - r.occurredAt) <= window }
                    .minByOrNull { kotlin.math.abs(it.occurredAt - r.occurredAt) }
                near(PaymentNotifications.MATCH_WINDOW_MS, true)?.let { n -> fromApps.remove(n); repo.becomeSms(n.id, r); return@filter false }
                near(PaymentNotifications.MATCH_WINDOW_MS, false)?.let { n -> fromApps.remove(n); repo.deleteTransaction(n.id); return@filter true }
                near(PaymentNotifications.DOUBLE_WINDOW_MS, true)?.let { n -> fromApps.remove(n); doubles += r to n.id; return@filter false }
                true
            }
            added = repo.insertAll(toAdd)
            for ((r, earlier) in doubles) {
                val id = repo.addManual(r)
                if (id > 0) { added++; repo.markDouble(id, earlier) }
            }
            added -= runCatching { foldFees(oldest) }.getOrDefault(0)
        }
        // AutoPay news (1.9.42): set up, coming debits, cancelled. The first time, over the whole import period.
        runCatching {
            val mandateMessages = if (s.mandatesRead < 1) sms.read(rangeFrom) else messages
            val seen = mandateMessages.mapNotNull { com.owl.tracker.core.Mandates.parse(it, zone) }
            if (seen.isNotEmpty() || s.mandatesRead < 1) repo.updateSettings { st -> st.copy(mandates = com.owl.tracker.data.MandateStore.merge(st.mandates, seen), mandatesRead = 1) }
        }
        // Payments imported before this version learned their app (or before a bank app was installed)
        repo.fillMissingIcons()
        val latest = messages.maxOfOrNull { it.timestamp } ?: s.lastSmsTimestamp
        repo.updateSettings { it.copy(lastSyncAt = clock.millis(), lastSmsTimestamp = maxOf(it.lastSmsTimestamp, latest), parserVersion = SmsParser.VERSION) }
        return added
    }

    /**
     * 2.14: a payment read from a UPI or bank app's notification ([PaymentNotifications]), for the small ones banks no
     * longer text about. Not added if one like it is already there (its SMS came first); if its SMS comes later, the SMS
     * takes its place (see [syncNew]). Returns the new payment's id, or null.
     */
    suspend fun addFromNotification(p: ParsedTransaction): Long? = SYNC.withLock {
        val s = repo.settings()
        if (!s.onboarded) return@withLock null
        // 2.15: above ₹500 the bank's SMS is the payment
        if (!PaymentNotifications.small(p)) return@withLock null
        val w = PaymentNotifications.MATCH_WINDOW_MS
        if (repo.anySimilar(p.amountPaise, p.direction, p.timestamp - w, p.timestamp + w)) return@withLock null
        val d = PaymentNotifications.DOUBLE_WINDOW_MS
        // An SMS (or one added by hand) minutes away may be this payment; two notifications are two payments
        val near = repo.similar(p.amountPaise, p.direction, p.timestamp - d, p.timestamp + d).filter { it.source != Source.NOTIFICATION }
            .minByOrNull { kotlin.math.abs(it.occurredAt - p.timestamp) }
        val c = toCandidate(p)
        val row = c.toNewTxn(Categorizer(repo.rules(), s.kids), repo.merchantOverrides(), emptyMap())
            .copy(source = Source.NOTIFICATION, smsId = null, sender = p.sender)
        repo.addManual(row).takeIf { it > 0 }?.also { id -> if (near != null) repo.markDouble(id, near.id) }
    }

    /**
     * 2.15, once: payments read from notifications before 2.15. One read as money going out "to you" ("PhonePe has
     * sent ₹2 to you") becomes money in, from the app; one above ₹500 that an SMS also has is merged into the SMS's.
     * The rest stay as they are.
     */
    suspend fun fixNotificationPayments(): Int {
        if (repo.settings().notifFix >= 1) return 0
        var fixed = 0
        val categorizer = Categorizer(repo.rules(), repo.settings().kids)
        for (t in repo.notificationTransactionsSince(0)) {
            val pkg = PaymentNotifications.APPS.firstOrNull { it.name == t.sender }?.pkg
            val again = if (pkg != null && t.smsBody != null) PaymentNotifications.parseAll(pkg, null, t.smsBody, null, t.occurredAt).firstOrNull { it.amountPaise == t.amountPaise } else null
            if (again != null && again.direction == Direction.CREDIT && t.direction == Direction.DEBIT) {
                val c = toCandidate(again)
                repo.setMoneyIn(t.id, if (t.categoryId == com.owl.tracker.core.Cat.OTHERS) categorizer.categorize(again, c.merchantKey, c.known) else null)
                again.merchantRaw?.let { repo.renameMerchant(t.id, it, false) }
                fixed++
                continue
            }
            if (t.amountPaise > PaymentNotifications.SMALL_MAX) {
                val d = PaymentNotifications.DOUBLE_WINDOW_MS
                val sms = repo.similar(t.amountPaise, t.direction, t.occurredAt - d, t.occurredAt + d).filter { it.source == Source.SMS }.minByOrNull { kotlin.math.abs(it.occurredAt - t.occurredAt) }
                if (sms != null && repo.mergeDouble(sms.id, t.id) != null) fixed++
            }
        }
        repo.updateSettings { it.copy(notifFix = 1) }
        return fixed
    }

    /**
     * Payments imported before 0.8.0 whose message says the money came to you ("sent to your A/c",
     * "paid to you by") but were stored as spending. Reads only the stored text of those payments.
     * Their category moves to what money in gets, unless the user had picked one. Returns how many changed.
     */
    suspend fun fixMoneyIn(): Int {
        val rows = repo.smsMoneyOutMentioningYou()
        if (rows.isEmpty()) return 0
        val categorizer = Categorizer(repo.rules(), repo.settings().kids)
        var fixed = 0
        for (t in rows) {
            val parsed = (SmsParser.parse(com.owl.tracker.core.SmsMessage(t.smsId ?: 0L, t.sender ?: continue, t.smsBody ?: continue, t.occurredAt)) as? ParseResult.Accepted)?.tx
                ?: continue
            if (parsed.direction != Direction.CREDIT) continue
            val c = toCandidate(parsed)
            val asSpending = categorizer.categorize(c.merchantKey, parsed.merchantRaw, parsed.vpa, Direction.DEBIT, parsed.kind, c.known, parsed.body)
            val userPicked = t.categoryId != asSpending
            repo.setMoneyIn(t.id, if (userPicked) null else categorizer.categorize(parsed, c.merchantKey, c.known))
            fixed++
        }
        return fixed
    }

    /**
     * Payment reminders that versions before 1.5.2 stored as spending ("Rs.12923 EMI … is due on 07-Nov-26 …
     * Ignore if paid."). Reads only the stored text of payments that mention "due", "paid" or "to be"; removes the
     * ones the parser now skips as reminders, and remembers them as deleted so no later scan brings them back.
     * Returns how many were removed.
     */
    /**
     * Once per change to the built-in categories: payments the usual rules (and the user's own) now put in a new
     * category are moved there. A payment the user moves back later stays where they put it: this runs once.
     *
     * 2, Holiday: stays and holiday packages leave Travel (Club Mahindra, Airbnb, OYO, resorts…).
     * 3, groups: what the old categories were split into ([CategoryGroups.SPLIT_FROM]): Myntra from Shopping to Fashion &
     * Clothing, Uber from Transport to Daily Commute, Netflix from Recharge to OTT & Subscriptions. First the user's
     * rules that point at a category that became a group are pointed at the group's category those payments belong in
     * ("Swiggy → Food & Dining" becomes "Swiggy → Food Delivery"), so payments they cover move too.
     * 4, more Kids categories (1.9.12), for those who pay for children: FirstCry to Baby Essentials, Hamleys to Toys,
     * Rainbow Children's Hospital to Kids' Health & Vaccines, a creche to Daycare & Nanny.
     */
    suspend fun sortIntoNewCategories(): Int {
        val s = repo.settings()
        if (s.categoriesVersion >= CATEGORIES_VERSION) return 0
        var moved = 0
        if (s.categoriesVersion < 2) {
            val categorizer = Categorizer(repo.rules(), s.kids)
            // Only what came from SMS: a payment typed in by hand is in Travel because the user put it there
            val ids = repo.unsplitMoneyOutIn(Cat.TRAVEL).filter { it.source == Source.SMS }.filter { t ->
                categorizer.categorize(t.merchantKey, t.merchantName, t.vpa, t.direction, t.kind, knownOf(t), t.smsBody ?: "") == Cat.HOLIDAY
            }.map { it.id }
            if (ids.isNotEmpty()) moved += repo.moveTo(ids, Cat.HOLIDAY)
        }
        if (s.categoriesVersion < 3) {
            val usual = Categorizer(emptyList(), s.kids)
            // Rules pointing at an old category that's now a group: at the category in it the rule's payments belong in
            for (r in repo.ruleRows()) {
                if (r.categoryId !in CategoryGroups.GROUPS) continue
                val sample = repo.latestFor(r.match, r.pattern)
                val name = sample?.merchantName ?: r.pattern.takeIf { r.match != RuleMatch.MERCHANT }
                val vpa = sample?.vpa ?: r.pattern.takeIf { r.match == RuleMatch.VPA }
                val known = sample?.let(::knownOf) ?: MerchantRegistry.all.firstOrNull { it.key == r.pattern } ?: MerchantRegistry.match(name, vpa)
                val to = usual.categorize(r.pattern, name, vpa, Direction.DEBIT, TxKind.NORMAL, known)
                if (to != r.categoryId && CategoryGroups.top(to) == r.categoryId) repo.repointRule(r.id, to)
            }
            val categorizer = Categorizer(repo.rules(), s.kids)
            for ((from, into) in CategoryGroups.SPLIT_FROM) {
                val moves = repo.unsplitMoneyOutIn(from).mapNotNull { t ->
                    val to = categorizer.categorize(t.merchantKey, t.merchantName, t.vpa, t.direction, t.kind, knownOf(t), t.smsBody ?: "")
                    if (to != from && to in into) t.id to to else null
                }
                moves.groupBy({ it.second }, { it.first }).forEach { (to, ids) -> moved += repo.moveTo(ids, to) }
            }
        }
        if (s.categoriesVersion < 4 && s.kids) {
            // Only what came from SMS, and only out of the categories these payments were sorted into before
            val categorizer = Categorizer(repo.rules(), s.kids)
            for (from in KIDS_FROM_4) {
                val moves = repo.unsplitMoneyOutIn(from).filter { it.source == Source.SMS }.mapNotNull { t ->
                    val to = categorizer.categorize(t.merchantKey, t.merchantName, t.vpa, t.direction, t.kind, knownOf(t), t.smsBody ?: "")
                    if (to != from && to in CategoryGroups.NEW_KIDS) t.id to to else null
                }
                moves.groupBy({ it.second }, { it.first }).forEach { (to, ids) -> moved += repo.moveTo(ids, to) }
            }
        }
        // Metro rides were in Daily Commute (or Others, before the metro systems were known)
        if (s.categoriesVersion < 5) moved += moveOnceTo(Cat.METRO, listOf(Cat.COMMUTE, Cat.OTHERS, Cat.TRAVEL), s.kids)
        // Uber, Ola, Rapido and taxis were in Daily Commute
        if (s.categoriesVersion < 6) moved += moveOnceTo(Cat.CABS, listOf(Cat.COMMUTE, Cat.OTHERS, Cat.TRAVEL), s.kids)
        // Groww, brokers and the clearing houses they collect through ("ACH*GROWW INV", "ICCL") were often in Others (1.9.42)
        if (s.categoriesVersion < 7) moved += investmentsOnce(s.kids)
        // FASTag recharges, toll plazas and the NHAI annual pass were in Car & Bike (2.10)
        if (s.categoriesVersion < 8) moved += tollsOnce(s.kids)
        // HDFC's "Toll Paid! … Wallet Bal" (no "FASTag" in it) was missed by 2.10: look again (2.11)
        if (s.categoriesVersion in 8 until 9) moved += tollsOnce(s.kids)
        repo.updateSettings { it.copy(categoriesVersion = CATEGORIES_VERSION) }
        return moved
    }

    /**
     * Once (1.9.5): payments whose SMS named no shop, only a UPI ID ("Txn Rs.250.00 On HDFC Bank Card 9110 At
     * *5287@ca"), were all named and grouped after the bank ("HDFC Bank"), so renaming or re-categorising one changed
     * every one of them. Each now gets its own payee, the UPI ID. Everything that shared that bank name (other payments
     * named after the bank too) goes back to its own name, icon and usual category: the name and rule made on the
     * shared name are dropped, since they were meant for one payment. Returns how many payments were separated.
     */
    suspend fun separateUpiPayees(): Int {
        val s = repo.settings()
        if (s.keysVersion >= KEYS_VERSION) return 0
        val all = repo.transactions(0, Long.MAX_VALUE).filter { it.source == Source.SMS }
        fun parsed(t: com.owl.tracker.data.Txn): ParsedTransaction? {
            val sender = t.sender ?: return null
            val body = t.smsBody ?: return null
            return (SmsParser.parse(com.owl.tracker.core.SmsMessage(t.smsId ?: 0L, sender, body, t.occurredAt)) as? ParseResult.Accepted)?.tx
        }
        // The shared keys: payments with only a UPI ID that were keyed some other way
        val wrong = all.mapNotNull { t ->
            val p = parsed(t) ?: return@mapNotNull null
            val c = toCandidate(p)
            if (p.merchantRaw == null && p.vpa != null && c.known == null && c.merchantKey != t.merchantKey) t.merchantKey else null
        }.toSet()
        var separated = 0
        if (wrong.isNotEmpty()) {
            val rules = repo.rules()
            val dropped = rules.filter { it.match == RuleMatch.MERCHANT && wrong.any { k -> k.equals(it.pattern, ignoreCase = true) } }
            val categorizer = Categorizer(rules - dropped.toSet(), s.kids)
            val fixes = all.filter { it.merchantKey in wrong }.mapNotNull { t ->
                val p = parsed(t) ?: return@mapNotNull null
                val c = toCandidate(p)
                val ruleCat = dropped.firstOrNull { it.pattern.equals(t.merchantKey, ignoreCase = true) }?.categoryKey
                // Moved by the shared rule: back to its usual category; put somewhere else by hand: left there
                val cat = if (ruleCat != null && t.categoryId == ruleCat && t.parts.isEmpty()) categorizer.categorize(p, c.merchantKey, c.known) else null
                if (c.merchantKey != t.merchantKey) separated++
                com.owl.tracker.data.Repository.Rekey(t.id, c.merchantKey, c.merchantName, c.known?.packageName, cat)
            }
            repo.rekey(fixes, wrong)
        }
        repo.updateSettings { it.copy(keysVersion = KEYS_VERSION) }
        return separated
    }

    private fun knownOf(t: com.owl.tracker.data.Txn): KnownMerchant? =
        MerchantRegistry.all.firstOrNull { it.key == t.merchantKey } ?: MerchantRegistry.match(t.merchantName, t.vpa)

    suspend fun dropReminders(): Int {
        var dropped = 0
        for (t in repo.smsMaybeReminders()) {
            val r = SmsParser.parse(com.owl.tracker.core.SmsMessage(t.smsId ?: 0L, t.sender ?: continue, t.smsBody ?: continue, t.occurredAt))
            if ((r as? ParseResult.Rejected)?.reason != RejectReason.FUTURE_OR_REMINDER) continue
            if (repo.deleteTransaction(t.id) != null) dropped++
        }
        return dropped
    }

    /**
     * For the Rules screen: the payments a rule covers (still in its category, not split) and the category each
     * would get without it, from the other rules and the usual defaults. Only those that would change.
     */
    suspend fun usualCategories(rule: com.owl.tracker.data.RuleInfo): Map<Long, String> {
        val others = repo.rules().filterNot { it.match == rule.match && it.pattern.equals(rule.pattern, ignoreCase = true) }
        val categorizer = Categorizer(others, repo.settings().kids)
        return repo.ruleCovered(rule).associate { t ->
            val known = MerchantRegistry.all.firstOrNull { it.key == t.merchantKey } ?: MerchantRegistry.match(t.merchantName, t.vpa)
            t.id to categorizer.categorize(t.merchantKey, t.merchantName, t.vpa, t.direction, t.kind, known, t.smsBody ?: "")
        }.filterValues { it != rule.categoryId }
    }

    /**
     * [chosen]: names and icons the user picked for merchants; they win over what the SMS says. [accountFor]: the card or
     * account the user picked for a bank's messages that don't say which.
     */
    private fun Candidate.toNewTxn(categorizer: Categorizer, chosen: Map<String, MerchantOverride>, accountFor: Map<String, String> = emptyMap()): NewTxn {
        val t = tx
        val mine = chosen[merchantKey]
        val account = t.accountLast4?.let { last4 ->
            val prefix = t.institutionName ?: "Account"
            if (t.isCard) "$prefix card ••$last4" else "$prefix ••$last4"
        } ?: accountFor[t.senderGroup]?.takeIf { t.senderGroup != com.owl.tracker.core.Institutions.UNRECOGNISED }
        return NewTxn(
            amountPaise = t.amountPaise,
            direction = t.direction,
            occurredAt = t.timestamp,
            merchantName = mine?.name ?: merchantName,
            merchantKey = merchantKey,
            merchantPackage = when (val logo = mine?.logo) {
                null -> known?.packageName ?: if (t.kind == TxKind.CARD_BILL_PAYMENT) bankApp(t.senderGroup) else null
                "" -> null
                else -> logo
            },
            vpa = t.vpa,
            categoryId = categorizer.categorize(t, merchantKey, known),
            accountLabel = account,
            senderGroup = t.senderGroup,
            sender = t.sender,
            refNo = t.reference,
            source = Source.SMS,
            smsId = t.smsId,
            needsReview = t.needsReview,
            kind = t.kind,
            smsBody = t.body,
            // 2.10: a toll out of the FASTag balance was already counted when the FASTag was recharged: a trip, not spending
            excluded = t.fromFastagBalance,
            fx = t.foreign,
        )
    }

    /**
     * 2.18: a bank's separate SMS for the fee on a foreign payment ("forex markup fee of Rs 62.50") is added to that
     * payment: the one in another currency on the same card or account, up to a week before. The fee's own payment is
     * removed and its SMS remembered as handled, so it is never counted twice. Returns how many were folded in.
     */
    suspend fun foldFees(fromMs: Long): Int {
        val since = fromMs - com.owl.tracker.core.Fx.FEE_DAYS * 86_400_000L
        val foreign = repo.foreignSince(since)
        if (foreign.isEmpty()) return 0
        var folded = 0
        val fees = repo.smsTransactionsSince(fromMs).filter {
            it.source == Source.SMS && it.fx == null && it.direction == Direction.DEBIT && com.owl.tracker.core.Fx.isFee(it.smsBody ?: "")
        }
        for (f in fees) {
            val target = foreign.filter {
                it.direction == Direction.DEBIT && it.accountLabel == f.accountLabel &&
                    it.occurredAt <= f.occurredAt && f.occurredAt - it.occurredAt <= com.owl.tracker.core.Fx.FEE_DAYS * 86_400_000L &&
                    f.amountPaise * 5 <= it.amountPaise
            }.maxByOrNull { it.occurredAt } ?: continue
            if (repo.addForeignFee(target.id, f.amountPaise, f.smsId)) {
                repo.deleteTransaction(f.id)
                folded++
            }
        }
        return folded
    }

    /**
     * Once (2.10): payments today's rules put in Tolls & FASTag move there from Car & Bike or Others, and tolls paid out of
     * the FASTag balance stop counting as spending (the recharge from the bank already did). Ones the user moved
     * elsewhere by hand stay where they are.
     */
    private suspend fun tollsOnce(kids: Boolean): Int {
        val moved = moveOnceTo(Cat.TOLLS, listOf(Cat.CAR_BIKE, Cat.OTHERS, Cat.TRANSPORT), kids)
        repo.unsplitMoneyOutIn(Cat.TOLLS).filter { it.source == Source.SMS && !it.excluded && SmsParser.isFastagToll(it.smsBody ?: "") }
            .forEach { repo.setExcluded(it.id, true) }
        return moved
    }

    /** Moves the SMS payments in [from] that today's rules put in [to] (a new built-in category), once. */
    /**
     * Once (1.9.42): money out to investments that was sorted into Others or Transfers, read again from its message.
     * Those that now read as an investment (Groww, a broker, ICCL…) move to Investments and get the payee the message
     * names ("ICICI Bank" becomes "Groww"). Ones the user put in another category stay where they are.
     */
    private suspend fun investmentsOnce(kids: Boolean): Int {
        val categorizer = Categorizer(repo.rules(), kids)
        val fixes = listOf(Cat.OTHERS, Cat.TRANSFERS).flatMap { f -> repo.unsplitMoneyOutIn(f).filter { it.source == Source.SMS } }.mapNotNull { t ->
            val p = (SmsParser.parse(com.owl.tracker.core.SmsMessage(t.smsId ?: 0L, t.sender ?: return@mapNotNull null, t.smsBody ?: return@mapNotNull null, t.occurredAt)) as? ParseResult.Accepted)?.tx
                ?: return@mapNotNull null
            val c = toCandidate(p)
            if (categorizer.categorize(p, c.merchantKey, c.known) != Cat.INVESTMENTS) return@mapNotNull null
            val keep = c.known == null && c.merchantKey == t.merchantKey
            com.owl.tracker.data.Repository.Rekey(t.id, if (keep) t.merchantKey else c.merchantKey, if (keep) t.merchantName else c.merchantName, c.known?.packageName ?: t.merchantPackage, Cat.INVESTMENTS)
        }
        return if (fixes.isEmpty()) 0 else repo.rekey(fixes, emptySet())
    }

    private suspend fun moveOnceTo(to: String, from: List<String>, kids: Boolean): Int {
        val categorizer = Categorizer(repo.rules(), kids)
        var moved = 0
        for (f in from) {
            val ids = repo.unsplitMoneyOutIn(f).filter { it.source == Source.SMS }.filter { t ->
                categorizer.categorize(t.merchantKey, t.merchantName, t.vpa, t.direction, t.kind, knownOf(t), t.smsBody ?: "") == to
            }.map { it.id }
            if (ids.isNotEmpty()) moved += repo.moveTo(ids, to)
        }
        return moved
    }

    companion object {
        /** 2.5: one sync at a time (a new SMS, the 6-hourly sync and opening the app can all start one). */
        private val SYNC = kotlinx.coroutines.sync.Mutex()
        /** 2.14: a notification and the SMS for the same payment arrive within minutes of each other. */

        const val MAX_MONTHS = 12

        /** See [AppSettings.categoriesVersion]: 2 since Holiday, 3 since groups (1.8), 4 since more Kids categories (1.9.12), 5 since Metro (1.9.13), 6 since Cabs & Bike Taxis (1.9.15), 7 since investments are read better (1.9.42). */
        const val CATEGORIES_VERSION = 9

        /**
         * Where payments for the 1.9.12 Kids categories were before: FirstCry and toy shops in Kids' Shopping & Care,
         * children's hospitals in Doctor & Tests, baby shops in Shopping, Medicines or Others.
         */
        private val KIDS_FROM_4 = listOf(
            Cat.KIDS_CARE, Cat.SHOPPING, Cat.FASHION, Cat.DOCTOR, Cat.HEALTH, Cat.MEDICINES, Cat.HOME_HELP, Cat.KIDS_ACTIVITIES, Cat.OTHERS,
        )

        /** See [AppSettings.keysVersion]: 1 since payments with only a UPI ID are keyed by it (1.9.5). */
        const val KEYS_VERSION = 1
        private const val OVERLAP_MS = 24 * 60 * 60_000L

        /** A cash or other manual expense. */
        fun manual(amountPaise: Long, merchant: String, categoryId: String, occurredAt: Long, direction: Direction = Direction.DEBIT): NewTxn {
            val name = merchant.trim()
            return NewTxn(
                amountPaise = amountPaise, direction = direction, occurredAt = occurredAt, merchantName = name,
                merchantKey = MerchantRegistry.keyFor(null, name, null), merchantPackage = MerchantRegistry.match(name, null)?.packageName,
                vpa = null, categoryId = categoryId, accountLabel = "Cash", senderGroup = null, sender = null, refNo = null,
                source = Source.MANUAL, smsId = null, needsReview = false,
            )
        }
    }
}
