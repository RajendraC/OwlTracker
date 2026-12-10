package com.owl.tracker.core

/**
 * 2.14 (the user, 9 Dec): from 1 Jan 2027 banks need not send an SMS for payments of ₹500 or less (RBI, para 76D), so
 * those are read from the payment notifications of UPI and bank apps instead, on the phone. Only the apps in [APPS] are
 * looked at; the text is read for an amount, a direction and a payee, nothing else is kept.
 */
object PaymentNotifications {
    data class App(val pkg: String, val name: String, val bankSender: String? = null)

    /** UPI apps, and bank apps whose notifications read like their SMS (their sender id lets the SMS reader take them). */
    val APPS: List<App> = listOf(
        App("com.google.android.apps.nbu.paisa.user", "Google Pay"),
        App("com.phonepe.app", "PhonePe"),
        App("net.one97.paytm", "Paytm"),
        App("in.org.npci.upiapp", "BHIM"),
        App("com.dreamplug.androidapp", "CRED"),
        App("com.mobikwik_new", "MobiKwik"),
        App("com.naviapp", "Navi"),
        App("money.super.payments", "super.money"),
        App("com.whatsapp", "WhatsApp Pay"),
        App("com.snapwork.hdfc", "HDFC Bank", "VM-HDFCBK"),
        App("com.sbi.lotusintouch", "SBI YONO", "VM-SBIINB"),
        App("com.sbi.upi", "BHIM SBI Pay", "VM-SBIINB"),
        App("com.csam.icici.bank.imobile", "ICICI iMobile", "VM-ICICIB"),
        App("com.axis.mobile", "Axis Mobile", "VM-AXISBK"),
        App("com.msf.kbank.mobile", "Kotak", "VM-KOTAKB"),
        App("com.bankofbaroda.mconnect", "Bank of Baroda", "VM-BOBTXN"),
        App("com.infrasofttech.indianbank", "Indian Bank", "VM-INDBNK"),
        App("com.canarabank.mobility", "Canara Bank", "VM-CANBNK"),
        App("com.pnb.pnbone", "PNB ONE", "VM-PNBSMS"),
        App("com.idfcfirstbank.optimus", "IDFC FIRST", "VM-IDFCFB"),
        App("com.fss.indus", "IndusInd", "VM-INDUSB"),
        App("com.yesbank.yesmobile", "YES Bank", "VM-YESBNK"),
    )
    private val BY_PKG = APPS.associateBy { it.pkg }
    fun app(pkg: String): App? = BY_PKG[pkg]

    private const val AMT = """(?:₹|rs\.?|inr)\s*([0-9][0-9,]*(?:\.[0-9]{1,2})?)"""
    private const val WHO = """([^\n]{2,60}?)"""
    private const val END = """(?=\s*(?:$|\n|[.!|](?:\s|$)|\s+on\s|\s+via\s|\s+using\s|\s+from\s+(?:your|a/c|account)|\s+upi\b|\s+ref\b|\s+successful|\s+is\s+successful|\s+was\s+successful))"""

    /** "You", "your account", "me": the person reading it, never a payee. */
    private val SELF = """(?:you|yourself|me|your\s+(?:bank\s+)?(?:account|a/c|acct|wallet)(?:\s+\S+)?)"""

    private val OUT = listOf(
        Regex("""(?i)\b(?:you\s+)?(?:have\s+)?(?:paid|sent)\s+$AMT\s+to\s+$WHO$END"""),
        // 2.15: "₹648 has been sent to pinelabs.1169@pineaxis", "₹80 paid to X", "₹50 sent to X successfully"
        Regex("""(?i)$AMT\s+(?:has\s+been\s+|was\s+)?(?:paid|sent|transferred)\s+(?:successfully\s+)?to\s+$WHO$END"""),
        Regex("""(?i)\bpayment\s+of\s+$AMT\s+to\s+$WHO$END"""),
        Regex("""(?i)\bpaid\s+to\s+$WHO\s*[:\-–]\s*$AMT"""),
    )
    private val IN = listOf(
        // 2.15 (the user, 10 Dec): "PhonePe has sent ₹2 to you" is money in, from PhonePe (it was saved as ₹2 paid to "You")
        Regex("""(?i)^\s*$WHO\s+(?:has\s+)?(?:sent|paid|credited|transferred)\s+$AMT\s+(?:in)?to\s+$SELF\b"""),
        Regex("""(?i)$AMT\s+(?:has\s+been\s+|was\s+|is\s+)?(?:sent|paid|credited|transferred|added)\s+(?:in)?to\s+$SELF\b(?:\s+(?:by|from)\s+$WHO$END)?"""),
        Regex("""(?i)\b(?:you\s+)?(?:have\s+)?(?:received|got)\s+$AMT\s+from\s+$WHO$END"""),
        Regex("""(?i)$AMT\s+received\s+(?:successfully\s+)?from\s+$WHO$END"""),
        Regex("""(?i)\b$WHO\s+(?:has\s+)?(?:sent|paid)\s+you\s+$AMT"""),
    )
    private val SELF_ONLY = Regex("""(?i)^\s*$SELF\s*$""")

    /** Not a payment that happened: asks, offers, rewards, failures, reminders. */
    private val NOT_PAID = Regex(
        """(?i)\b(request(?:ed|s)?|requesting|collect|cashback|reward|scratch\s*card|offer|coupon|failed|failure|declined|pending|processing|""" +
            """reminder|due\s+(?:on|today|tomorrow)|will\s+be|scheduled|expir|refund|reversed|otp|win\b|won\b|bill\s+(?:is\s+)?generated)"""
    )

    /** 2.15: the heading and the tail of a notification that lists several payments: "7 new completed transaction updates", "+ 5 more". */
    private val NOT_A_PAYMENT_LINE = Regex("""(?i)^\s*(?:\d+\s+new\b.*|\+\s*\d+\s+more\b.*|.*\bupdates?\s*$)""")
    private val BULLET = Regex("""^\s*[·•●▪*\-–]\s*""")

    /**
     * 2.15 (the user, 10 Dec): notifications read for payments only up to this amount. Above it the bank still sends
     * an SMS, and only the SMS counts.
     */
    const val SMALL_MAX = 500_00L
    fun small(p: ParsedTransaction): Boolean = p.amountPaise <= SMALL_MAX

    /** 2.15: an SMS and a notification this close (same amount, same way) are the same payment. */
    const val MATCH_WINDOW_MS = 2 * 60_000L
    /** 2.15: further apart than [MATCH_WINDOW_MS] but within this, both are kept and the later one is a possible double. */
    const val DOUBLE_WINDOW_MS = 30 * 60_000L

    /** The first payment in a notification (see [parseAll]), whatever its amount. */
    fun parse(pkg: String, title: String?, text: String?, postedAt: Long, id: Long = 0): ParsedTransaction? =
        parseAll(pkg, title, text, null, postedAt, id).firstOrNull()

    /**
     * Every payment in a notification from [pkg], whatever its amount ([small] says which are read): [title] and
     * [text] as shown, [lines] the lines of one that lists several (Android's text lines), if it has them. Each line is
     * read on its own (2.15: PhonePe lists "PhonePe has sent ₹2 to you" and "₹648 has been sent to …" in one), the
     * heading and "+ 5 more" left out. Bank apps are read like their SMS; UPI apps by their own wording.
     */
    fun parseAll(pkg: String, title: String?, text: String?, lines: List<String>?, postedAt: Long, id: Long = 0): List<ParsedTransaction> {
        val app = app(pkg) ?: return emptyList()
        val t = title?.trim()?.takeIf { it.isNotEmpty() }
        val x = text?.trim()?.takeIf { it.isNotEmpty() }
        val body = listOfNotNull(t, x).joinToString("\n")
        if (body.isEmpty() || (t != null && NOT_PAID.containsMatchIn(t))) return emptyList()
        val each = (lines?.map { it.trim() }?.filter { it.isNotEmpty() }?.takeIf { it.isNotEmpty() } ?: listOfNotNull(t) + (x?.lines() ?: emptyList()))
            .map { it.replace(BULLET, "").trim() }
            .filter { it.isNotEmpty() && !NOT_A_PAYMENT_LINE.matches(it) && !NOT_PAID.containsMatchIn(it) }
        val found = each.mapNotNull { one(app, it, postedAt, id) }
        if (found.isNotEmpty()) return found.distinctBy { Triple(it.amountPaise, it.direction, it.merchantRaw ?: it.vpa) }
        // A payment told across the title and the text ("Paid to Ramesh" / "₹120"), read together
        if (NOT_PAID.containsMatchIn(body)) return emptyList()
        return listOfNotNull(one(app, body, postedAt, id))
    }

    private fun one(app: App, body: String, postedAt: Long, id: Long): ParsedTransaction? {
        app.bankSender?.let { sender ->
            (SmsParser.parse(SmsMessage(id, sender, body.replace('\n', ' '), postedAt)) as? ParseResult.Accepted)?.let { return it.tx.copy(body = body) }
        }
        fun take(rx: List<Regex>, dir: Direction): ParsedTransaction? {
            for (r in rx) {
                val m = r.find(body) ?: continue
                val (a, b) = m.groupValues[1] to m.groupValues.getOrElse(2) { "" }
                // "X sent you ₹" has the payee first
                val amountText = if (a.firstOrNull()?.isDigit() == true) a else b
                val whoRaw = (if (a.firstOrNull()?.isDigit() == true) b else a).trim()
                val paise = Money.parseRupeesToPaise(amountText) ?: continue
                if (paise <= 0) continue
                // Money going out "to you" is a misreading; money coming in names who sent it, or the app
                if (dir == Direction.DEBIT && (whoRaw.isEmpty() || SELF_ONLY.matches(whoRaw))) continue
                val who = whoRaw.takeUnless { it.isEmpty() || SELF_ONLY.matches(it) } ?: app.name
                val vpa = Regex("""[a-zA-Z0-9.\-_]{2,}@[a-zA-Z]{2,}""").find(who)?.value
                // the app itself (cashback, "PhonePe has sent ₹2 to you") keeps its own spelling
                val name = if (who.equals(app.name, ignoreCase = true)) app.name else SmsParser.cleanMerchant(who.takeUnless { vpa != null && it.trim() == vpa })
                return ParsedTransaction(
                    smsId = id, sender = app.name, senderGroup = Institutions.UNRECOGNISED, institutionName = null,
                    timestamp = postedAt, amountPaise = paise, direction = dir, accountLast4 = null, isCard = false,
                    merchantRaw = name, vpa = vpa, reference = null, balancePaise = null, kind = TxKind.NORMAL,
                    confidence = 0.8, body = body,
                )
            }
            return null
        }
        return take(IN.take(2), Direction.CREDIT) ?: take(OUT, Direction.DEBIT) ?: take(IN.drop(2), Direction.CREDIT)
    }
}

/**
 * 2.15 (the user, 10 Dec): until 1 Jan banks still text about small payments, so each payment read from a notification
 * can be checked against its SMS. Kept on the phone: how many agreed, differed (the same amount, the other way) or were
 * missed (an SMS for a UPI payment with no notification read for it).
 */
object NotificationCheck {
    data class Read(val at: Long, val paise: Long, val direction: Direction, val text: String)
    data class Sms(val at: Long, val paise: Long, val direction: Direction)
    data class Score(val matched: Int, val differed: Int, val missed: Int, val differedTexts: List<String>) {
        val checked get() = matched + differed + missed
    }

    /**
     * Each SMS from [since] to [until] (less the last few minutes, whose notification may still come) against the
     * nearest notification read for the same amount within [PaymentNotifications.MATCH_WINDOW_MS].
     */
    fun score(reads: List<Read>, sms: List<Sms>, since: Long, until: Long): Score {
        val left = reads.toMutableList()
        var matched = 0; var differed = 0; var missed = 0
        val texts = mutableListOf<String>()
        for (s in sms.filter { it.at in since..(until - 5 * 60_000L) }.sortedBy { it.at }) {
            val r = left.filter { it.paise == s.paise && kotlin.math.abs(it.at - s.at) <= PaymentNotifications.MATCH_WINDOW_MS }.minByOrNull { kotlin.math.abs(it.at - s.at) }
            when {
                r == null -> missed++
                r.direction == s.direction -> { matched++; left.remove(r) }
                else -> { differed++; left.remove(r); texts += r.text }
            }
        }
        return Score(matched, differed, missed, texts.takeLast(5))
    }
}

/**
 * 2.14: money that left an account with no message for it. Bank SMS above ₹500 still say the balance left; when the
 * balance falls by more than the payments seen in between, the rest went in payments the bank didn't text about.
 */
object BalanceGap {
    /** A payment from an account's SMS: [balance] what it said was left, if it said. */
    data class Seen(val account: String, val at: Long, val paise: Long, val direction: Direction, val balance: Long?)

    data class Gap(val account: String, val paise: Long)

    /** One step bigger than this is something else (a cheque, a big transfer), not small payments. */
    const val MAX_STEP = 10_000_00L

    /**
     * For each account with two or more balances in [seen]: between each two, how much more the balance fell than the
     * payments seen on it. Steps where it fell less (money in without a message, interest) count as nothing.
     */
    fun perAccount(seen: List<Seen>): List<Gap> = seen.groupBy { it.account }.mapNotNull { (account, list) ->
        val sorted = list.sortedBy { it.at }
        val withBal = sorted.withIndex().filter { it.value.balance != null }
        if (withBal.size < 2) return@mapNotNull null
        var gap = 0L
        for (k in 1 until withBal.size) {
            val (i, a) = withBal[k - 1]
            val (j, b) = withBal[k]
            val fell = a.balance!! - b.balance!!
            val explained = sorted.subList(i + 1, j + 1).sumOf { if (it.direction == Direction.DEBIT) it.paise else -it.paise }
            val step = fell - explained
            if (step in 1..MAX_STEP) gap += step
        }
        Gap(account, gap).takeIf { gap > 0 }
    }

    /** The total gap, less [otherwiseSeen] (payments picked up some other way, or added for the gap already). */
    fun total(seen: List<Seen>, otherwiseSeen: Long): Long = (perAccount(seen).sumOf { it.paise } - otherwiseSeen).coerceAtLeast(0)
}
