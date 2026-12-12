package com.owl.tracker.core

import kotlin.math.roundToLong

/**
 * 2.18: a payment made in another currency ("USD 20.00 spent on card XX1234 at ANTHROPIC"). [cents] is the amount in
 * that currency's hundredths (2000 for $20.00, also for yen, so every currency is kept the same way). Its ₹ amount is
 * an estimate at the user's rate until they [confirmed] it (typed the ₹ amount, typed a rate, or said it looks right).
 * [feePaise] is a bank's separate markup-fee SMS added to it, [feeSms] that message's id, so it is never added twice.
 */
data class Foreign(
    val code: String,
    val cents: Long,
    val confirmed: Boolean = false,
    val feePaise: Long = 0,
    val feeSms: Long? = null,
) {
    /** "$20.00", "€9.99", "AED 150.00". */
    val label: String get() = Fx.label(code, cents)

    /** Kept in one column: "USD 2000 0", then the fee and its SMS when there is one ("USD 2000 1 6250 4417"). */
    fun encode(): String = buildString {
        append(code).append(' ').append(cents).append(' ').append(if (confirmed) 1 else 0)
        if (feePaise > 0 || feeSms != null) append(' ').append(feePaise).append(' ').append(feeSms ?: 0)
    }

    companion object {
        fun decode(s: String?): Foreign? {
            val p = s?.trim()?.split(' ')?.takeIf { it.size >= 3 } ?: return null
            val code = p[0].takeIf { it.length == 3 } ?: return null
            val cents = p[1].toLongOrNull()?.takeIf { it > 0 } ?: return null
            return Foreign(
                code, cents, p[2] == "1",
                feePaise = p.getOrNull(3)?.toLongOrNull() ?: 0,
                feeSms = p.getOrNull(4)?.toLongOrNull()?.takeIf { it != 0L },
            )
        }
    }
}

object Fx {
    /**
     * Rupees per unit, in paise, built in so nothing goes online: approximate market rates of mid-December 2026,
     * refreshed with each release. The user's own rate (Settings → Currency rates) always wins over these.
     */
    val DEFAULT_RATES: Map<String, Long> = linkedMapOf(
        "USD" to 92_50, "EUR" to 101_00, "GBP" to 120_50, "AED" to 25_20, "SAR" to 24_65, "QAR" to 25_40,
        "SGD" to 71_00, "AUD" to 60_00, "CAD" to 66_50, "JPY" to 60,
    )

    val CODES: List<String> get() = DEFAULT_RATES.keys.toList()

    private val SYMBOL = mapOf("USD" to "$", "EUR" to "€", "GBP" to "£", "JPY" to "¥")

    /** The user's rates over the built-in ones. */
    fun rates(mine: Map<String, Long>): Map<String, Long> = DEFAULT_RATES + mine.filter { it.key in DEFAULT_RATES && it.value > 0 }

    /** [cents] of a currency at [ratePaise] rupees-in-paise per unit, to the nearest paisa. */
    fun toPaise(cents: Long, ratePaise: Long): Long = (cents.toDouble() * ratePaise / 100.0).roundToLong()

    /** The rate a ₹ amount works out to, in paise per unit. */
    fun rateOf(paise: Long, cents: Long): Long = if (cents <= 0) 0 else (paise.toDouble() * 100.0 / cents).roundToLong()

    fun label(code: String, cents: Long): String {
        val whole = "%,d.%02d".format(java.util.Locale.US, cents / 100, cents % 100)
        return SYMBOL[code]?.let { "$it$whole" } ?: "$code $whole"
    }

    /** "92.50", "0.60": a rate as the user types it. */
    fun rateText(ratePaise: Long): String = "%d.%02d".format(java.util.Locale.US, ratePaise / 100, ratePaise % 100)

    /** A typed rate ("89.1", "92.50") in paise per unit, or null. */
    fun parseRate(text: String): Long? {
        val t = text.trim().replace(",", "")
        if (!Regex("""\d{1,4}(\.\d{0,4})?""").matches(t)) return null
        return (t.toDouble() * 100).roundToLong().takeIf { it > 0 }
    }

    private const val NUM = """([0-9][0-9,]*(?:\.[0-9]{1,2})?)"""
    private const val CODE_ALT = "USD|EUR|GBP|AED|SAR|QAR|SGD|AUD|CAD|JPY"
    // "USD 20.00", "USD20", "US$ 20", "$20.00", "€9.99", "£4", "20.00 USD". S$, A$ and C$ are their own dollars.
    private val BEFORE = Regex("""(?i)(?<![A-Za-z])($CODE_ALT|US\$|S\$|A\$|C\$|\$|€|£|¥)\s*$NUM""")
    private val AFTER = Regex("""(?i)(?<![0-9.,])$NUM\s*($CODE_ALT)\b""")
    private val LEAD = Regex("""(?i)(?:avl\.?\s*bal(?:ance)?|available\s+bal(?:ance)?|bal(?:ance)?\s*[:\-]|avl\.?\s*l(?:i)?m(?:i)?t|available\s+limit|avbl\s*bal|limit\s*[:\-]?)\W{0,6}$""")

    private fun codeOf(s: String): String? = when (s.uppercase()) {
        "$", "US$" -> "USD"
        "S$" -> "SGD"
        "A$" -> "AUD"
        "C$" -> "CAD"
        "€" -> "EUR"
        "£" -> "GBP"
        "¥" -> "JPY"
        else -> s.uppercase().takeIf { it in DEFAULT_RATES }
    }

    private fun centsOf(n: String): Long? {
        val t = n.replace(",", "")
        val v = t.toDoubleOrNull() ?: return null
        return (v * 100).roundToLong().takeIf { it > 0 }
    }

    /** The first amount in another currency that is not a balance or limit: its code and hundredths, or null. */
    fun find(body: String): Pair<String, Long>? {
        val hits = BEFORE.findAll(body).map { Triple(it.range.first, it.groupValues[1], it.groupValues[2]) } +
            AFTER.findAll(body).map { Triple(it.range.first, it.groupValues[2], it.groupValues[1]) }
        for ((at, cur, num) in hits.sortedBy { it.first }) {
            val before = body.substring(maxOf(0, at - 24), at)
            if (LEAD.containsMatchIn(before)) continue
            val code = codeOf(cur) ?: continue
            val cents = centsOf(num) ?: continue
            return code to cents
        }
        return null
    }

    /**
     * A bank's separate SMS for the fee on a foreign payment: "Forex markup fee of Rs 62.50", "cross currency
     * charges", "foreign currency transaction fee". Added to that payment, not counted on its own.
     */
    private val FEE = Regex("""(?i)\b(?:forex|fx|cross[\s-]?currency|foreign\s+currency|currency\s+conversion|international\s+transaction|dcc)\b.{0,30}?\b(?:mark[\s-]?up|fee|fees|charges?)\b|\bmark[\s-]?up\s+(?:fee|charges?)\b""")

    fun isFee(body: String): Boolean = FEE.containsMatchIn(body)

    /** How many days after a foreign payment its fee SMS may come. */
    const val FEE_DAYS = 7L
}
