package com.owl.tracker.core

/** One message as read from the SMS inbox. Only id, sender, text and time are ever read. */
data class SmsMessage(val id: Long, val address: String, val body: String, val timestamp: Long)

enum class Direction { DEBIT, CREDIT }

/** Hints the parser picks up from the text; the categorizer uses them. */
enum class TxKind { NORMAL, CASH_WITHDRAWAL, CARD_BILL_PAYMENT, SALARY, REFUND, INVESTMENT }

enum class RejectReason {
    PERSONAL_SENDER, PROMOTIONAL, GOVERNMENT, OTP, FUTURE_OR_REMINDER, REQUEST, FAILED, NO_AMOUNT, NOT_A_TRANSACTION
}

data class ParsedTransaction(
    val smsId: Long,
    val sender: String,
    val senderGroup: String,          // institution id, or Institutions.UNRECOGNISED
    val institutionName: String?,
    val timestamp: Long,
    val amountPaise: Long,
    val direction: Direction,
    val accountLast4: String?,
    val isCard: Boolean,
    val merchantRaw: String?,
    val vpa: String?,
    val reference: String?,
    val balancePaise: Long?,
    val kind: TxKind,
    val confidence: Double,
    val body: String,
    /** The [SmsParser.VERSION] that first understood this wording: an update can look back for messages older versions skipped. */
    val format: Int = 1,
    /**
     * 2.10: a toll paid out of the FASTag balance ("Rs.65 deducted from your FASTag … at Attibele Toll Plaza"). The
     * money already counted when the FASTag was recharged from the bank, so this one is kept as a toll trip, not spending.
     */
    val fromFastagBalance: Boolean = false,
    /** 2.18: paid in another currency; [amountPaise] is then its ₹ amount at the rate in use, unless the SMS gave one. */
    val foreign: Foreign? = null,
) {
    /** Low-confidence parses wait in Needs review, and so does a foreign amount whose ₹ amount is only an estimate. */
    val needsReview: Boolean get() = confidence < 0.75 || (foreign != null && !foreign.confirmed)
}

sealed class ParseResult {
    data class Accepted(val tx: ParsedTransaction) : ParseResult()
    data class Rejected(val reason: RejectReason) : ParseResult()
}

/**
 * Turns a raw SMS into a transaction, or explains why it was skipped.
 * Pure Kotlin with no Android imports, so every format is pinned down by fast JVM unit tests.
 */
object SmsParser {

    /**
     * Goes up whenever the parser learns a kind of message it used to skip. After such an update the app looks back
     * over the import period once, for messages of the new kinds only ([ParsedTransaction.format]).
     * 2: card and UPI-on-card alerts with no verb ("Txn Rs.841.00 On HDFC Bank Card 9110 At …").
     * 3: payment reminders whose only verb is in "Ignore if paid" ("Rs.12923 EMI … is due on 07-Nov-26 … Ignore if
     *    paid.") are skipped; ones stored by older versions are removed once (ImportEngine.dropReminders).
     * 4 (2.18): payments in another currency ("USD 20.00 spent on card XX1234 at ANTHROPIC"), which had no ₹ amount.
     */
    const val VERSION = 4
    /** Card-use alerts may name any currency the app knows. */
    private const val CUR = """(?:rs[.:]?|inr:?|₹|usd|eur|gbp|aed|sar|qar|sgd|aud|cad|jpy|us\$|\$|€|£)"""

    private const val NUM = """([0-9][0-9,]*(?:\.[0-9]{1,2})?)"""
    private val CURRENCY_AMOUNT = Regex("""(?i)(?:rs[.:]?|inr:?|₹)\s*$NUM""")
    private val BARE_AMOUNT = Regex("""(?i)\b(?:debited|credited|deducted)\s+(?:by|for|with)?\s*(?:rs\.?|inr|₹)?\s*$NUM""")
    private val BALANCE_LEAD = Regex("""(?i)(?:avl\.?\s*bal(?:ance)?|available\s+bal(?:ance)?|bal(?:ance)?\s*[:\-]|avl\.?\s*l(?:i)?m(?:i)?t|available\s+limit|avbl\s*bal)\W{0,6}$""")
    private val BALANCE = Regex("""(?i)(?:avl\.?\s*bal(?:ance)?|available\s+bal(?:ance)?|avl\.?\s*l(?:i)?m(?:i)?t|available\s+limit|avbl\s*bal|\bbal)\W{0,6}(?:is\s+)?(?:rs[.:]?|inr:?|₹)?\s*$NUM""")

    private val OTP = Regex("""(?i)\b(otp|one[\s-]time\s+password|verification\s+code|security\s+code)\b""")
    private val FUTURE = Regex("""(?i)\bwill\s+be\s+(debited|deducted|charged|credited|auto[\s-]?debited|reversed|refunded)\b|\bscheduled\s+(?:to\s+be\s+)?debit""")
    // Reminders: "Rs.12923 EMI for HDFC Bank Personal Loan 7142 is due on 07-Nov-26. Avoid interest on unpaid EMI.
    // Ignore if paid.", "Your card bill of Rs 4,210 is due by 15-Nov. If already paid, please ignore."
    // Words like "paid" in "Ignore if paid" are not money that moved, so verbs are looked for with these blanked out.
    private val NOT_MOVED = Regex("""(?i)\b(?:ignore|disregard)\s+(?:this\s+(?:message|msg|sms|reminder)\s+)?if\s+(?:already\s+)?(?:paid|done|made)\b|\bif\s+(?:already\s+|not\s+(?:yet\s+)?)?paid\b|\bnot\s+(?:yet\s+)?(?:been\s+)?paid\b|\b(?:yet\s+|remaining\s+)?to\s+be\s+(?:paid|debited|deducted|charged|auto[\s-]?debited)\b""")
    private val DUE = Regex("""(?i)\b(?:is|are|was|falls?|becomes?)\s+(?:now\s+)?due\b|\bdue\s+(?:on|by|date|today|tomorrow|in|for)\b|\b(?:total|min(?:imum)?|amt|amount)\.?\s+due\b|\boverdue\b|\bavoid\s+(?:late\s+(?:fee|payment|charges?)|interest|penalt|bounce|charges)|\bpayable\s+(?:by|on|before)\b|\bpay\s+(?:now|before|by|immediately|today)\b""")
    private val REQUEST = Regex("""(?i)\b(requested\s+money|has\s+requested|collect\s+request|is\s+requesting|payment\s+request|request\s+of\s+(?:rs|inr|₹))""")
    private val FAILED = Regex("""(?i)\b(failed|declined|unsuccessful|could\s+not\s+be\s+processed|was\s+not\s+successful)\b""")
    private val REFUND_WORDS = Regex("""(?i)\b(refund(?:ed)?|reversed|reversal|credited\s+back)\b""")
    private val PROMO = Regex("""(?i)\b(pre[\s-]?approved|apply\s+now|offer|eligible\s+for|get\s+up\s*to|limited\s+period|click\s+here\s+to\s+avail)\b""")

    // Past-tense verbs only: a message has to describe money that already moved.
    // "sent to your A/c", "transferred to your account", "paid to you": money that came in, not money out.
    // Up to three words may name the bank ("your Kotak Bank a/c"), but "your friend Ramesh from A/c" is money out.
    // Cards and wallets are left out: "paid to your credit card" is a card bill, money you moved yourself.
    private const val YOU = """(?:you\s+(?:by|from)\b|(?:your|ur)\s+(?:(?!from\b|by\b|to\b|via\b|using\b)[a-z]+\s+){0,3}?(?:a/c|acct|account|ac\b))"""
    private const val TO_YOU = """\s+(?:to|into|in)\s+$YOU"""
    private val DEBIT_VERB = Regex("""(?i)\b(debited|spent|(?:paid|sent|transferred\s+to|trf\s+to)(?!$TO_YOU|\s+$YOU)|withdrawn|deducted|purchase\s+of|charged)\b""")
    private val CREDIT_VERB = Regex("""(?i)\b(?:(credited|received|deposited|refund(?:ed)?|reversed|cashback\s+of)\b|(?:paid|sent|transferred|trf)$TO_YOU)""")

    // Card and UPI-on-card alerts that name no verb at all (format 2):
    // "Txn Rs.841.00 On HDFC Bank Card 9110 At *payu@i by UPI 473638160589 On 11-11 Not You?…",
    // "Thank you for using your HDFC Bank Credit Card ending 1234 for Rs 500.00 at AMAZON on…",
    // "Your IndusInd Bank Credit Card ending 4321 has been used for INR 2,000.00 at…",
    // "Transaction of Rs.500 done on your card…". Read as money out, and only when no other verb is there.
    private val CARD_USE = listOf(
        Regex("""(?i)^\s*(?:txn|transaction)\s*(?:of|amt|amount)?\s*[:\-]?\s*$CUR\s*[0-9]"""),
        Regex("""(?is)\bthank\s+you\s+for\s+using\b.{0,60}?\bcard\b.{0,40}?\bfor\s+$CUR\s*[0-9]"""),
        Regex("""(?is)\bcard\b.{0,40}?\b(?:has\s+been|was|is)\s+used\s+for\b"""),
        Regex("""(?i)\b(?:txn|transaction)\s+of\s+$CUR\s*$NUM\s+(?:has\s+been\s+|was\s+|is\s+)?(?:done|made|successful|completed)\b"""),
    )
    private val CARD_OR_UPI = Regex("""(?i)\b(card|upi)\b""")
    private val NOT_YET = Regex("""(?i)\b(pending|on\s+hold|initiated|awaiting|approve|authori[sz]ation\s+(?:request|required)|to\s+authori[sz]e)\b""")

    private val ACCOUNT = Regex("""(?i)\b(?:a/c|acct|account|ac)\b\.?\s*(?:no\.?|number)?\s*[:\-]?\s*(?:ending\s+(?:with\s+|in\s+)?)?[x*#]*\s*([0-9]{3,6})""")
    private val ACCOUNT_TIGHT = Regex("""(?i)\b(?:a/c|acct|account|ac)([x*]+[0-9]{3,6})""")
    private val CARD = Regex("""(?i)\bcard\b\s*(?:no\.?|number)?\s*(?:ending\s+(?:with\s+|in\s+)?)?[x*#]*\s*([0-9]{4})\b""")
    private val VPA = Regex("""\b([A-Za-z0-9][A-Za-z0-9._\-]{1,}@[A-Za-z]{2,})\b""")
    private val REFERENCE = Regex("""(?i)(?:upi\s*ref(?:erence)?(?:\s*no)?|ref(?:erence)?\s*(?:no|number|id)?|refno|rrn|utr|txn\s*id|upi)\s*[:.#\-]?\s*([0-9]{6,})""")
    private val UPI_PATH = Regex("""(?i)\bupi/p2[am]/([0-9]{6,})/([^/\n]+)""")

    private val ATM = Regex("""(?i)\b(atm|cash\s+withdrawal|withdrawn\s+at|cash\s+wdl)\b""")
    private val CARD_BILL = Regex("""(?i)(credit\s*card\s*(?:bill|payment|dues)|card\s*bill|cc\s*(?:bill|payment)|received\s+towards\s+your\s+.{0,30}card|payment\s+.{0,40}received\s+(?:on|towards|for)\s+.{0,30}card|cardbill)""")
    private val SALARY = Regex("""(?i)\b(salary|sal\s+cr|payroll)\b""")
    private val INVEST = Regex("""(?i)\b(sip|mutual\s+fund|nach|ach\s+dr|systematic\s+investment)\b|(?:\b|info)n?ach\*""")

    // 2.10: a toll paid from the FASTag balance, not a recharge or top-up from the bank (that's the real spend)
    private val FASTAG = Regex("""(?i)fastag""")
    private val TOLL_PLACE = Regex("""(?i)\btoll\b|\bplaza\b""")
    private val TOPUP = Regex("""(?i)\b(?:recharge[ds]?|top[\s-]?up|added|load(?:ed)?)\b""")
    // HDFC's own wording (user, 7 Dec): "Toll Paid! Rs.83 for KA01XX0000 At Clever Leaf (P4) Plaza On … Wallet Bal: Rs.701.00"
    private val TOLL_PAID = Regex("""(?i)\btoll\s+paid\b""")
    private val WALLET_BAL = Regex("""(?i)\bwallet\s+bal""")
    fun isFastagToll(body: String): Boolean {
        if (TOPUP.containsMatchIn(body.replace(Regex("(?i)auto[\\s-]?recharge"), ""))) return false
        return TOLL_PAID.containsMatchIn(body) ||
            (TOLL_PLACE.containsMatchIn(body) && (FASTAG.containsMatchIn(body) || WALLET_BAL.containsMatchIn(body)))
    }

    /** The plaza's name in a toll message, "(P4)" and the like dropped: "At Clever Leaf (P4) Plaza On …" → "Clever Leaf Plaza". */
    private val TOLL_AT = Regex("""(?i)\bat\s+(.{2,60}?)\s+on\s+\d""")
    fun tollPlaza(body: String): String? = TOLL_AT.find(body)?.groupValues?.get(1)
        ?.replace(Regex("""\s*\([^)]*\)"""), "")?.trim()?.takeIf { it.length >= 2 }

    /** [rates]: rupees per unit (in paise) for an amount in another currency: the user's, over the built-in ones. */
    fun parse(sms: SmsMessage, rates: Map<String, Long> = Fx.DEFAULT_RATES): ParseResult {
        val header = SenderParser.parse(sms.address) ?: return reject(RejectReason.PERSONAL_SENDER)
        when (header.type) {
            HeaderType.PROMOTIONAL -> return reject(RejectReason.PROMOTIONAL)
            HeaderType.GOVERNMENT -> return reject(RejectReason.GOVERNMENT)
            else -> Unit
        }
        val body = sms.body.trim()
        val institution = Institutions.forEntity(header.entity)

        if (FUTURE.containsMatchIn(body)) return reject(RejectReason.FUTURE_OR_REMINDER)
        if (REQUEST.containsMatchIn(body)) return reject(RejectReason.REQUEST)

        // Same length as body, so positions still line up
        val verbBody = NOT_MOVED.replace(body) { " ".repeat(it.value.length) }
        val debitAt = DEBIT_VERB.find(verbBody)?.range?.first
        val creditAt = CREDIT_VERB.find(verbBody)?.range?.first
        val hasVerb = debitAt != null || creditAt != null
        // A reminder that money is due, with no word saying any has moved. A real debit can still mention the next
        // due date ("EMI of Rs 12,923 debited… Next EMI due on 07-Dec") because its verb is still there.
        val reminder = !hasVerb && (verbBody != body || DUE.containsMatchIn(body))
        // A card alert with no verb counts only when nothing else says which way the money went
        val cardUse = !hasVerb && CARD_OR_UPI.containsMatchIn(body) && CARD_USE.any { it.containsMatchIn(body) }

        // An OTP is an OTP even when it quotes the payment it is for ("Txn of Rs 500 at AMAZON… OTP is …")
        if (OTP.containsMatchIn(body) && !hasVerb) return reject(RejectReason.OTP)
        if (FAILED.containsMatchIn(body) && !REFUND_WORDS.containsMatchIn(body)) return reject(RejectReason.FAILED)
        if (reminder) return reject(RejectReason.FUTURE_OR_REMINDER)

        // 2.18: in another currency, the ₹ amount is the bank's when the SMS gives one, else an estimate at the rate in use
        val inr = findAmount(body)
        val fx = Fx.find(body)?.let { (code, cents) -> rates[code]?.let { r -> Triple(code, cents, r) } }
        val foreign = when {
            fx == null -> null
            inr == null -> Foreign(fx.first, fx.second)
            // Both named: only when the ₹ amount is plausibly that foreign amount (a third to three times the rate)
            inr * 3 >= Fx.toPaise(fx.second, fx.third) && inr <= Fx.toPaise(fx.second, fx.third) * 3 -> Foreign(fx.first, fx.second, confirmed = true)
            else -> null
        }
        val amount = inr ?: fx?.let { Fx.toPaise(it.second, it.third) }?.takeIf { it > 0 } ?: return reject(RejectReason.NO_AMOUNT)
        if (!hasVerb && !cardUse) {
            return reject(if (PROMO.containsMatchIn(body)) RejectReason.PROMOTIONAL else RejectReason.NOT_A_TRANSACTION)
        }
        if (cardUse && PROMO.containsMatchIn(body)) return reject(RejectReason.PROMOTIONAL)
        if (cardUse && NOT_YET.containsMatchIn(body)) return reject(RejectReason.NOT_A_TRANSACTION)

        // The earliest verb decides: "Acct XX710 debited for Rs 1,240; ZEPTO credited." is a debit.
        val direction = when {
            cardUse -> Direction.DEBIT
            debitAt == null -> Direction.CREDIT
            creditAt == null -> Direction.DEBIT
            else -> if (debitAt <= creditAt) Direction.DEBIT else Direction.CREDIT
        }

        val cardMatch = CARD.find(body)
        val accountMatch = ACCOUNT_TIGHT.find(body)?.let { m -> m.groupValues[1].filter { it.isDigit() } }
            ?: ACCOUNT.find(body)?.groupValues?.get(1)
        val isCard = cardMatch != null && (accountMatch == null || cardMatch.range.first < (ACCOUNT.find(body)?.range?.first ?: Int.MAX_VALUE))
        val last4 = (if (isCard) cardMatch?.groupValues?.get(1) else accountMatch ?: cardMatch?.groupValues?.get(1))?.takeLast(4)

        val upiPath = UPI_PATH.find(body)
        val vpa = VPA.findAll(body).map { it.groupValues[1] }.firstOrNull { !it.contains("..") }
        val reference = upiPath?.groupValues?.get(1) ?: REFERENCE.find(body)?.groupValues?.get(1)
        val merchant = (if (direction == Direction.DEBIT && isFastagToll(body)) cleanMerchant(tollPlaza(body)) else null)
            ?: cleanMerchant(upiPath?.groupValues?.get(2) ?: extractMerchant(body, direction))
            ?: vpa?.substringBefore('@')?.let { cleanMerchant(it) }

        val kind = when {
            ATM.containsMatchIn(body) && direction == Direction.DEBIT -> TxKind.CASH_WITHDRAWAL
            CARD_BILL.containsMatchIn(body) -> TxKind.CARD_BILL_PAYMENT
            direction == Direction.CREDIT && REFUND_WORDS.containsMatchIn(body) -> TxKind.REFUND
            direction == Direction.CREDIT && SALARY.containsMatchIn(body) -> TxKind.SALARY
            direction == Direction.DEBIT && INVEST.containsMatchIn(body) -> TxKind.INVESTMENT
            else -> TxKind.NORMAL
        }

        var confidence = 0.45
        if (last4 != null) confidence += 0.2
        if (merchant != null || kind == TxKind.CASH_WITHDRAWAL || kind == TxKind.CARD_BILL_PAYMENT) confidence += 0.2
        if (reference != null || isCard) confidence += 0.1
        if (institution != null) confidence += 0.1
        if (header.type == HeaderType.UNMARKED && institution == null) confidence -= 0.2

        return ParseResult.Accepted(
            ParsedTransaction(
                smsId = sms.id,
                sender = sms.address,
                senderGroup = institution?.id ?: Institutions.UNRECOGNISED,
                institutionName = institution?.name,
                timestamp = sms.timestamp,
                amountPaise = amount,
                direction = direction,
                accountLast4 = last4,
                isCard = isCard,
                merchantRaw = merchant,
                vpa = vpa,
                reference = reference,
                balancePaise = BALANCE.find(body)?.groupValues?.get(1)?.let { Money.parseRupeesToPaise(it) },
                kind = kind,
                confidence = confidence.coerceIn(0.0, 1.0),
                body = body,
                format = if (inr == null && foreign != null) 4 else if (cardUse) 2 else 1,
                fromFastagBalance = direction == Direction.DEBIT && isFastagToll(body),
                foreign = foreign,
            )
        )
    }

    private fun reject(r: RejectReason) = ParseResult.Rejected(r)

    /** First currency amount that is not a balance or limit. */
    internal fun findAmount(body: String): Long? {
        for (m in CURRENCY_AMOUNT.findAll(body)) {
            val before = body.substring(maxOf(0, m.range.first - 24), m.range.first)
            if (BALANCE_LEAD.containsMatchIn(before)) continue
            val v = Money.parseRupeesToPaise(m.groupValues[1]) ?: continue
            if (v > 0) return v
        }
        BARE_AMOUNT.find(body)?.let { m -> Money.parseRupeesToPaise(m.groupValues[1])?.let { if (it > 0) return it } }
        return null
    }

    private val TERMINATORS = """(?=\s*(?:\n|$|\bon\b|\bref\b|\brefno\b|\bupi\b|\bvia\b|\bavl\b|\bavbl\b|\bbal\b|\bfrom\b|\bthru\b|\busing\b|\bcredited\b|\bdebited\b|\(|\.\s|\.$|;|,\s|\bif\b|\bnot\s+you\b|-\s))"""
    private val MERCHANT_PATTERNS_DEBIT = listOf(
        // 2.12, Axis: "Your A/c has been debited towards Icici Prudential Life Insurance Company Limited for INR 1489.00 …
        // a2f0…@okaxis": the payee's name is longer than most, and the UPI ID after it says nothing
        Regex("""(?i)\bdebited\s+towards\s+(.{2,64}?)\s+for\s+(?:inr|rs\.?|₹)"""),
        // ICICI: "debited Rs. 10,000.00 on 01-Dec-26 InfoACH*GROWW INV.Avl Bal…": the payee follows "Info"
        Regex("""(?i)\bon\s+\d{1,2}[-/][A-Za-z0-9]{2,3}[-/]\d{2,4}\s*info[:\s]*([A-Za-z0-9].{1,39}?)$TERMINATORS"""),
        Regex("""(?i)\btrf\s+to\s+(.{2,40}?)$TERMINATORS"""),
        Regex("""(?i);\s*(.{2,40}?)\s+credited\b"""),
        Regex("""(?i)\bat\s+(.{2,40}?)$TERMINATORS"""),
        Regex("""(?i)\bon\s+\d{1,2}[-/][A-Za-z0-9]{2,3}[-/]\d{2,4}\s+on\s+(.{2,40}?)$TERMINATORS"""),
        Regex("""(?i)\bto\s+(?:vpa\s+)?(.{2,40}?)$TERMINATORS"""),
        Regex("""(?i)\btowards\s+(.{2,40}?)$TERMINATORS"""),
    )
    private val MERCHANT_PATTERNS_CREDIT = listOf(
        Regex("""(?i)\brefund\s+of\s+(?:rs\.?|inr|₹)\s*[0-9,.]+\s+from\s+(.{2,40}?)$TERMINATORS"""),
        Regex("""(?i)\bfrom\s+(?:vpa\s+)?(.{2,40}?)$TERMINATORS"""),
        Regex("""(?i)\bby\s+(?:neft|imps|rtgs|upi)?\s*(?:from\s+)?(.{2,40}?)$TERMINATORS"""),
    )

    private fun extractMerchant(body: String, direction: Direction): String? {
        val patterns = if (direction == Direction.DEBIT) MERCHANT_PATTERNS_DEBIT else MERCHANT_PATTERNS_CREDIT
        for (p in patterns) {
            val m = p.find(body) ?: continue
            val candidate = m.groupValues[1].trim()
            if (looksLikeAccount(candidate) || AMOUNTISH.containsMatchIn(candidate)) continue
            return candidate
        }
        return null
    }

    /** "by Rs500 on…", "by Rs.75,000.00": an amount, not who paid. */
    private val AMOUNTISH = Regex("""(?i)^(?:rs[.:]?|inr:?|₹)\s*[0-9]""")

    private val ACCOUNTISH = Regex("""(?i)^(?:your\s+)?(?:hdfc|icici|sbi|axis|kotak)?\s*(?:bank\s+)?(?:a/c|acct|account|ac|card|credit\s+card|debit\s+card)\b""")
    private fun looksLikeAccount(s: String): Boolean =
        ACCOUNTISH.containsMatchIn(s) || s.all { it.isDigit() || it == 'X' || it == 'x' || it == '*' || it == ' ' } || s.lowercase().startsWith("your ")

    private val NOISE = Regex("""(?i)\b(pvt|private|ltd|limited|llp|india|technologies|tech|services|systems|solutions|enterprises?|corporation|corp|retail|payments?|online)\b\.?""")

    /** "SWIGGY*BLR", "VPA swiggy@icici", "UBER INDIA SYSTEMS PVT LTD" -> "Swiggy", "Uber". */
    /** 2.14: the balance a message says is left ("Avl Bal Rs 12,340.50"), for working out payments that came with no SMS. */
    fun balanceOf(body: String): Long? = BALANCE.find(body)?.groupValues?.get(1)?.let { Money.parseRupeesToPaise(it) }

    fun cleanMerchant(raw: String?): String? {
        if (raw == null) return null
        var s = raw.replace('\n', ' ').trim().trim('.', ',', ';', ':', '-', '*')
        s = s.replace(Regex("""(?i)^vpa\s+"""), "")
        if (s.contains('@')) s = s.substringBefore('@')
        s = s.replace(Regex("""[*_]+"""), " ").replace(Regex("""\s+"""), " ").trim()
        // "ACH GROWW INV", "NACH ICCL", "BIL ONL…": the way it was paid, not who was paid
        s = s.replace(Regex("""(?i)^(?:n?ach|ecs|bil|mmt|imps|neft|rtgs)(?:\s+(?:dr|d))?\s+(?=\S)"""), "").trim()
        val withoutNoise = s.replace(NOISE, "").replace(Regex("""\s+"""), " ").trim()
        if (withoutNoise.length >= 2) s = withoutNoise
        if (s.length < 2 || s.all { it.isDigit() }) return null
        return s.split(' ').filter { it.isNotBlank() }.joinToString(" ") { w ->
            if (w.length <= 3 && w.all { it.isUpperCase() || it.isDigit() } && w.any { it.isLetter() } && w.length > 1 && !w.contains('.')) w
            else w.lowercase().replaceFirstChar { it.uppercase() }
        }.take(40)
    }
}
