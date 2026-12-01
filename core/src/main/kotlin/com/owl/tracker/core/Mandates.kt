package com.owl.tracker.core

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeFormatterBuilder
import java.util.Locale

/** What a bank's AutoPay message says happened (1.9.42). */
enum class MandateEvent { SET_UP, UPCOMING, REVOKED }

/**
 * One AutoPay (UPI mandate, card standing instruction, e-mandate) message, read from the user's own bank SMS. Never
 * the mandate number, the card or the account number: only who is paid, how much, how often and when.
 * [paise] is the most it can take for [MandateEvent.SET_UP], the amount for [MandateEvent.UPCOMING] and [MandateEvent.REVOKED].
 */
data class MandateSeen(
    val event: MandateEvent,
    val payee: String,
    val paise: Long,
    val bank: String?,
    val onCard: Boolean,
    val every: String?,
    val start: LocalDate?,
    val end: LocalDate?,
    val debitOn: LocalDate?,
    val at: Long,
) {
    /** One key per payee, so the set-up, reminders and cancelling of one AutoPay come together. */
    val key: String get() = Mandates.keyOf(payee)
}

object Mandates {
    private const val MONEY = """(?:inr|rs\.?|₹)\s*([0-9][0-9,]*(?:\.[0-9]{1,2})?)"""
    private val REVOKED = Regex("""(?i)\b(?:mandate|autopay|auto\s*pay|standing\s+instruction|e-?mandate|\bsi\b)\b.{0,60}?\b(revoked|cancell?ed|deactivated|stopped|deleted)\b|\b(revoked|cancell?ed|deactivated)\b.{0,40}?\b(?:mandate|autopay|standing\s+instruction)""")
    private val SET_UP = Regex("""(?i)\bactivated\s+(?:the\s+)?(?:standing\s+instruction|autopay|auto\s*pay|e-?mandate|mandate)|\b(?:mandate|autopay|auto\s*pay|standing\s+instruction|e-?mandate)\b.{0,60}?\b(?:successfully\s+)?(created|registered|set\s*up|activated|approved)\b""")
    private val UPCOMING = Regex("""(?i)\bupcoming\s+(?:mandate|autopay|debit)|\b(?:mandate|autopay|auto[\s-]?debit|standing\s+instruction|e-?mandate)\b.{0,120}?\bwill\s+be\s+(?:debited|deducted|charged)|\bwill\s+be\s+(?:debited|deducted|charged)\b.{0,120}?\b(?:mandate|autopay|standing\s+instruction)\b|\bpre-?debit\s+notif""")

    private val MERCHANT_LABEL = Regex("""(?i)\bmerchant(?:\s+name)?\s*[:\-]\s*([^,\n;]{2,60})""")
    private val TOWARDS = Regex("""(?i)\btowards\s+(.{2,70}?)\s+(?:for\s+(?:inr|rs|₹|upi|the|your)|on\s+\d|of\s+(?:inr|rs|₹)|via\b|,|\.|-\s|$)""")
    private val FOR_PAYEE = Regex("""(?i)\b(?:to|for|in\s+favou?r\s+of)\s+([A-Z][A-Za-z0-9&.' ]{2,60}?)\s+(?:for|of|on|with|via)\s+(?:inr|rs|₹|upi|\d)""")
    private val MAX = Regex("""(?i)\bmax(?:imum)?\.?\s*(?:amount|amt|limit)?\s*(?:of)?\s*[:\-]?\s*$MONEY""")
    private val AMOUNT = Regex("""(?i)$MONEY""")
    private val FREQ_LABEL = Regex("""(?i)\bfrequency\s*[:\-]\s*([a-z_ ]{3,20})""")
    private val FREQ_WORD = Regex("""(?i)\b(daily|weekly|fortnightly|monthly|quarterly|half[\s-]?yearly|yearly|annually|as[\s_]presented|on\s+presentation)\b""")
    private val START = Regex("""(?i)\bstart(?:\s+date)?\s*[:\-]\s*([0-9]{1,2}[-/][0-9]{1,2}[-/][0-9]{2,4})""")
    private val END = Regex("""(?i)\b(?:end|expiry|valid\s+till|valid\s+upto)(?:\s+date)?\s*[:\-]\s*([0-9]{1,2}[-/][0-9]{1,2}[-/][0-9]{2,4})""")
    private val DEBIT_ON = Regex("""(?i)\b(?:set\s+for|on|dated?)\s+([0-9]{1,2}[-/ ](?:[0-9]{1,2}|[a-z]{3})[-/ ][0-9]{2,4})""")
    private val ON_CARD = Regex("""(?i)\bcredit\s+card|\bdebit\s+card|\bcard\s+(?:x+|ending|no)""")
    private val NOISE_TAIL = Regex("""(?i)\s+(?:for\s+)?(?:upi\s+mandate|autopay|mandate)\b.*$""")

    fun keyOf(payee: String): String =
        payee.lowercase().replace(Regex("""\b(pvt|private|ltd|limited|llp|india|indi|company|co|the|inc)\b\.?"""), " ")
            .replace(Regex("""[^a-z0-9]+"""), "_").trim('_').take(40)

    /** The AutoPay news in [sms], or null when it's something else (or not from a bank). */
    fun parse(sms: SmsMessage, zone: ZoneId = ZoneId.of("Asia/Kolkata")): MandateSeen? {
        val header = SenderParser.parse(sms.address) ?: return null
        if (header.type == HeaderType.PROMOTIONAL || header.type == HeaderType.GOVERNMENT) return null
        val body = sms.body.replace('\n', ' ').trim()
        val event = when {
            REVOKED.containsMatchIn(body) -> MandateEvent.REVOKED
            UPCOMING.containsMatchIn(body) -> MandateEvent.UPCOMING
            SET_UP.containsMatchIn(body) -> MandateEvent.SET_UP
            else -> return null
        }
        val payee = payeeOf(body) ?: return null
        val paise = (MAX.find(body) ?: AMOUNT.find(body))?.groupValues?.get(1)?.let { Money.parseRupeesToPaise(it) } ?: 0L
        if (paise <= 0) return null
        val today = Instant.ofEpochMilli(sms.timestamp).atZone(zone).toLocalDate()
        return MandateSeen(
            event = event,
            payee = payee,
            paise = paise,
            bank = Institutions.forEntity(header.entity)?.name,
            onCard = ON_CARD.containsMatchIn(body),
            every = (FREQ_LABEL.find(body)?.groupValues?.get(1) ?: FREQ_WORD.find(body)?.groupValues?.get(1))?.let { frequency(it) },
            start = START.find(body)?.groupValues?.get(1)?.let { date(it, today) },
            end = END.find(body)?.groupValues?.get(1)?.let { date(it, today) },
            debitOn = if (event == MandateEvent.UPCOMING) DEBIT_ON.find(body)?.groupValues?.get(1)?.let { date(it, today) } else null,
            at = sms.timestamp,
        )
    }

    private fun payeeOf(body: String): String? {
        val raw = MERCHANT_LABEL.find(body)?.groupValues?.get(1)
            ?: TOWARDS.find(body)?.groupValues?.get(1)
            ?: FOR_PAYEE.find(body)?.groupValues?.get(1)
            ?: return null
        val cleaned = raw.replace(NOISE_TAIL, "").trim().trim('.', ',', '-', ':')
        if (cleaned.length < 2 || cleaned.all { it.isDigit() || it == ' ' }) return null
        // "Icici Prudential Life Insurance Company Limited" → title case, the legal tail dropped
        return cleaned.replace(Regex("""(?i)\s+(?:pte\.?|pvt\.?|private|ltd\.?|limited|llp|company)\b.*$"""), "").trim()
            .split(Regex("""\s+""")).joinToString(" ") { w ->
                if (w.length <= 4 && w.all { it.isUpperCase() || !it.isLetter() } && w.any { it.isLetter() }) w
                else w.lowercase().replaceFirstChar { it.uppercase() }
            }.take(40).ifBlank { null }
    }

    /** "as_presented" → "when billed"; the rest as plain words. */
    fun frequency(raw: String): String = when (raw.lowercase().replace('_', ' ').trim()) {
        "as presented", "on presentation" -> "when billed"
        "annually", "yearly" -> "yearly"
        "half yearly", "half-yearly" -> "every 6 months"
        "quarterly" -> "every 3 months"
        "monthly" -> "monthly"
        "weekly" -> "weekly"
        "fortnightly" -> "every 2 weeks"
        "daily" -> "daily"
        else -> raw.lowercase().replace('_', ' ').trim()
    }

    private val SHORT = listOf("d/M/uuuu", "d-M-uuuu", "d/M/uu", "d-M-uu", "d-MMM-uu", "d-MMM-uuuu", "d MMM uuuu", "d MMM uu")
        .map { DateTimeFormatterBuilder().parseCaseInsensitive().appendPattern(it).toFormatter(Locale.ENGLISH) }

    /** Indian dates: day first. A two-digit year is this century. */
    fun date(s: String, near: LocalDate): LocalDate? = SHORT.firstNotNullOfOrNull { f -> runCatching { LocalDate.parse(s.trim(), f) }.getOrNull() }
        ?.takeIf { it.year in (near.year - 5)..(near.year + 10) }

    /** For tests and the Settings preview. */
    val dayFormat: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMM uuuu", Locale.ENGLISH)
}

/** Where an AutoPay stands after every message about it, newest last. */
data class MandateState(
    val key: String,
    val payee: String,
    val maxPaise: Long,
    val bank: String?,
    val onCard: Boolean,
    val every: String?,
    val start: LocalDate?,
    val end: LocalDate?,
    val active: Boolean,
    /** The next debit a bank announced ("will be debited on 5 Dec"), if still to come. */
    val nextOn: LocalDate?,
    val nextPaise: Long?,
    val cancelledAt: Long?,
    val setUpAt: Long?,
    val lastAt: Long,
    /** Goes to an investment (a SIP to ICCL, a mutual fund): shown as an investment, never a bill. */
    val investment: Boolean,
) {
    companion object {
        private val INVEST = Regex("""(?i)\b(?:iccl|indian\s+clearing|groww|zerodha|upstox|angel\s*one|mutual\s+fund|\bmf\b|\bsip\b|\bbse\b|nse\s+clearing|cams|kfin|kuvera|paytm\s+money|\bdhan\b|5\s*paisa|nps\s+trust|\bamc\b|smallcase|et\s*money|\bcoin\b)""")

        fun isInvestment(payee: String) = INVEST.containsMatchIn(payee)

        /** Folds every message about each AutoPay, oldest first, into where it stands on [today]. */
        fun fold(seen: List<MandateSeen>, today: LocalDate): List<MandateState> =
            seen.sortedBy { it.at }.groupBy { it.key }.map { (key, list) ->
                var s = MandateState(key, list.first().payee, 0, null, false, null, null, null, true, null, null, null, null, 0, isInvestment(list.first().payee))
                for (m in list) {
                    s = when (m.event) {
                        MandateEvent.SET_UP -> s.copy(
                            payee = m.payee, maxPaise = m.paise, bank = m.bank ?: s.bank, onCard = m.onCard, every = m.every ?: s.every,
                            start = m.start ?: s.start, end = m.end ?: s.end, active = true, cancelledAt = null, setUpAt = m.at, lastAt = m.at,
                        )
                        MandateEvent.UPCOMING -> s.copy(
                            maxPaise = maxOf(s.maxPaise, m.paise), bank = m.bank ?: s.bank, active = true, nextOn = m.debitOn,
                            nextPaise = m.paise, lastAt = m.at,
                        )
                        MandateEvent.REVOKED -> s.copy(maxPaise = maxOf(s.maxPaise, m.paise), bank = m.bank ?: s.bank, active = false, cancelledAt = m.at, nextOn = null, nextPaise = null, lastAt = m.at)
                    }
                }
                val ended = s.end != null && s.end.isBefore(today)
                s.copy(active = s.active && !ended, nextOn = s.nextOn?.takeIf { !it.isBefore(today) }, nextPaise = s.nextPaise.takeIf { s.nextOn?.let { !it.isBefore(today) } == true })
            }.sortedWith(compareBy({ !it.active }, { -it.lastAt }))
    }
}
