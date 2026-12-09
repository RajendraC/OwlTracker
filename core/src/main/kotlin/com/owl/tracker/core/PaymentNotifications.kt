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

    private val OUT = listOf(
        Regex("""(?i)\b(?:you\s+)?(?:paid|sent)\s+$AMT\s+to\s+$WHO$END"""),
        Regex("""(?i)$AMT\s+(?:paid|sent)\s+(?:successfully\s+)?to\s+$WHO$END"""),
        Regex("""(?i)\bpayment\s+of\s+$AMT\s+to\s+$WHO$END"""),
        Regex("""(?i)\bpaid\s+to\s+$WHO\s*[:\-–]\s*$AMT"""),
    )
    private val IN = listOf(
        Regex("""(?i)\b(?:you\s+)?(?:received|got)\s+$AMT\s+from\s+$WHO$END"""),
        Regex("""(?i)$AMT\s+received\s+(?:successfully\s+)?from\s+$WHO$END"""),
        Regex("""(?i)\b$WHO\s+(?:sent|paid)\s+you\s+$AMT"""),
    )

    /** Not a payment that happened: asks, offers, rewards, failures, reminders. */
    private val NOT_PAID = Regex(
        """(?i)\b(request(?:ed|s)?|requesting|collect|cashback|reward|scratch\s*card|offer|coupon|failed|failure|declined|pending|processing|""" +
            """reminder|due\s+(?:on|today|tomorrow)|will\s+be|scheduled|expir|refund|reversed|otp|win\b|won\b|bill\s+(?:is\s+)?generated)"""
    )

    /**
     * A payment in a notification from [pkg] ([title] and [text] as shown), or null. Bank apps are read like their SMS;
     * UPI apps by their own wording ("Paid ₹120 to Ramesh", "₹500 received from Priya").
     */
    fun parse(pkg: String, title: String?, text: String?, postedAt: Long, id: Long = 0): ParsedTransaction? {
        val app = app(pkg) ?: return null
        val body = listOfNotNull(title?.trim()?.takeIf { it.isNotEmpty() }, text?.trim()?.takeIf { it.isNotEmpty() }).joinToString("\n")
        if (body.isEmpty() || NOT_PAID.containsMatchIn(body)) return null
        app.bankSender?.let { sender ->
            (SmsParser.parse(SmsMessage(id, sender, body.replace('\n', ' '), postedAt)) as? ParseResult.Accepted)?.let { return it.tx.copy(body = body) }
        }
        fun take(rx: List<Regex>, dir: Direction): ParsedTransaction? {
            for (r in rx) {
                val m = r.find(body) ?: continue
                val (a, b) = m.groupValues[1] to m.groupValues[2]
                // "X sent you ₹" has the payee first
                val amountText = if (a.firstOrNull()?.isDigit() == true) a else b
                val who = if (a.firstOrNull()?.isDigit() == true) b else a
                val paise = Money.parseRupeesToPaise(amountText) ?: continue
                if (paise <= 0) continue
                val vpa = Regex("""[a-zA-Z0-9.\-_]{2,}@[a-zA-Z]{2,}""").find(who)?.value
                val name = SmsParser.cleanMerchant(who.takeUnless { vpa != null && it.trim() == vpa })
                return ParsedTransaction(
                    smsId = id, sender = app.name, senderGroup = Institutions.UNRECOGNISED, institutionName = null,
                    timestamp = postedAt, amountPaise = paise, direction = dir, accountLast4 = null, isCard = false,
                    merchantRaw = name, vpa = vpa, reference = null, balancePaise = null, kind = TxKind.NORMAL,
                    confidence = 0.8, body = body,
                )
            }
            return null
        }
        return take(OUT, Direction.DEBIT) ?: take(IN, Direction.CREDIT)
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
