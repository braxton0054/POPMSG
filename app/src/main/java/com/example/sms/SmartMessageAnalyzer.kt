package com.example.sms

import com.example.data.SmsMessageItem
import com.example.data.SmsThread
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToLong

enum class InboxCategory {
    PERSONAL,
    TRANSACTIONS,
    OTPS,
    PROMOTIONS
}

data class ScamAssessment(
    val isSuspicious: Boolean,
    val isFakeMpesa: Boolean = false,
    val suspiciousUrls: List<String> = emptyList(),
    val reasons: List<String> = emptyList()
)

enum class MpesaTxType {
    RECEIVED,
    SENT,
    PAYBILL_TILL,
    AIRTIME,
    WITHDRAW,
    OTHER
}

data class MpesaTransaction(
    val id: String,
    val code: String,
    val type: MpesaTxType,
    val isMoneyIn: Boolean,
    val amountCents: Long,
    val counterparty: String,
    val balanceCents: Long?,
    val timestamp: Long,
    val monthKey: String,
    val monthLabel: String,
    val rawBody: String
)

data class MpesaMonthlySummary(
    val monthKey: String,
    val monthLabel: String,
    val totalInCents: Long,
    val totalOutCents: Long,
    val transactions: List<MpesaTransaction>
) {
    val netCents: Long get() = totalInCents - totalOutCents
}

/**
 * Fully on-device smart SMS analyzer:
 * - Fake M-Pesa & suspicious link scam detection
 * - M-Pesa transaction parser & monthly summary builder
 * - Smart inbox category classifier (Personal, Transactions, OTPs, Promotions)
 * - OTP / verification code extractor
 */
object SmartMessageAnalyzer {

    private val OFFICIAL_MPESA_SENDERS = setOf("MPESA", "M-PESA", "SAFARICOM")

    private val URL_REGEX = Regex(
        """(https?://[^\s<>"]+|www\.[^\s<>"]+|[a-zA-Z0-9-]+\.(?:xyz|top|click|ru|tk|gq|ml|cf|buzz|loan|win|vip|icu|shop)(?:/[^\s<>"]*)?)""",
        RegexOption.IGNORE_CASE
    )

    private val SHORTENER_HOSTS = setOf(
        "bit.ly", "tinyurl.com", "cutt.ly", "rb.gy", "is.gd", "t.co", "ow.ly", "shorturl.at", "goo.gl", "tiny.cc"
    )

    private val SUSPICIOUS_TLDS = listOf(
        ".xyz", ".top", ".click", ".ru", ".tk", ".gq", ".ml", ".cf", ".buzz", ".loan", ".win", ".vip", ".icu"
    )

    private val IP_URL_REGEX = Regex("""https?://\d{1,3}(?:\.\d{1,3}){3}(?::\d+)?(?:/|\b)""", RegexOption.IGNORE_CASE)

    private val PHISHING_KEYWORDS = listOf(
        "verify your account", "account suspended", "account locked", "reset your pin",
        "claim your prize", "won a prize", "urgent action", "reverse immediately",
        "wrong number please refund", "send back", "click here to claim", "update your kyc",
        "confirm your pin", "enter your pin", "fuliza limit", "free loan"
    )

    private val MPESA_CODE_REGEX = Regex("""\b([A-Z]{2}[A-Z0-9]{8})\b""")
    private val MPESA_AMOUNT_REGEX = Regex("""(?:Ksh|KES)\.?\s*([0-9][0-9,]*(?:\.[0-9]{1,2})?)""", RegexOption.IGNORE_CASE)
    private val MPESA_BALANCE_REGEX = Regex("""(?:balance is|new M-PESA balance is)\s*(?:Ksh|KES)\.?\s*([0-9][0-9,]*(?:\.[0-9]{1,2})?)""", RegexOption.IGNORE_CASE)

    private val MPESA_CONTENT_INDICATORS = listOf(
        "confirmed.", "new m-pesa balance", "m-pesa balance is", "sent to",
        "you have received", "paid to", "bought airtime", "withdrawn from", "transaction cost"
    )

    private val OTP_CONTEXT_REGEX = Regex(
        """\b(otp|one[- ]time|verification|verify|code|passcode|pin|2fa|auth(?:entication)?|security code|login code|m-pesa start key)\b""",
        RegexOption.IGNORE_CASE
    )
    private val OTP_DIGIT_REGEX = Regex("""(?<![\d.,:/+])(\d{4,8})(?![\d.,:/])""")
    private val OTP_IGNORE_WORDS = listOf("ksh", "kes", "usd", "eur", "gbp", "total", "balance", "call", "dial")

    private val PROMO_REGEX = Regex(
        """\b(unsubscribe|opt[- ]?out|reply stop|promo|discount|% off|sale|offer expires|bonus|limited time|win big|jackpot|free data|bundle offer|special offer|dear customer|loan offer|get ksh|t&c apply)\b""",
        RegexOption.IGNORE_CASE
    )

    private val TRANSACTION_REGEX = Regex(
        """\b(confirmed\.|debited|credited|withdrawn|deposited|payment received|paid to|sent to|transaction cost|receipt|invoice|m-pesa|bank alert|account ending|card ending|balance is|ksh\s*\d|kes\s*\d|usd\s*\d|\$\d+\.\d{2})\b""",
        RegexOption.IGNORE_CASE
    )

    private val MONTH_KEY_FMT = SimpleDateFormat("yyyy-MM", Locale.US)
    private val MONTH_LABEL_FMT = SimpleDateFormat("MMMM yyyy", Locale.getDefault())

    fun isOfficialMpesaSender(rawAddress: String): Boolean {
        val cleaned = rawAddress.trim().uppercase(Locale.US)
        if (cleaned in OFFICIAL_MPESA_SENDERS) return true
        // Allow alphanumeric official variants like "M-PESA" without digits
        return cleaned.none { it.isDigit() } && cleaned.replace("-", "") == "MPESA"
    }

    fun isOrdinaryPhoneNumber(rawAddress: String): Boolean {
        val trimmed = rawAddress.trim()
        val digits = trimmed.count { it.isDigit() }
        return digits >= 7 && trimmed.none { it.isLetter() }
    }

    fun analyzeScam(rawAddress: String, body: String): ScamAssessment {
        if (body.isBlank()) return ScamAssessment(isSuspicious = false)
        val lower = body.lowercase(Locale.US)
        val reasons = mutableListOf<String>()

        // 1. Fake M-Pesa check: M-Pesa confirmation style sent from an ordinary phone number
        val looksLikeMpesaMsg = (lower.contains("m-pesa") || lower.contains("mpesa") ||
            (lower.contains("confirmed.") && lower.contains("ksh")) ||
            (lower.contains("you have received") && lower.contains("ksh"))) &&
            MPESA_CONTENT_INDICATORS.count { lower.contains(it) } >= 2
        val isFakeMpesa = looksLikeMpesaMsg && isOrdinaryPhoneNumber(rawAddress) && !isOfficialMpesaSender(rawAddress)
        if (isFakeMpesa) {
            reasons.add("Looks like an M-Pesa message sent from a phone number, not MPESA.")
        }

        // 2. Suspicious links check
        val suspiciousUrls = mutableListOf<String>()
        URL_REGEX.findAll(body).forEach { match ->
            val rawUrl = match.value.trimEnd('.', ',', ')', ';')
            val lowerUrl = rawUrl.lowercase(Locale.US)
            val host = lowerUrl
                .removePrefix("https://")
                .removePrefix("http://")
                .substringBefore('/')
                .substringBefore('?')
                .substringBefore(':')
            val isShortener = SHORTENER_HOSTS.any { host == it || host.endsWith(".$it") }
            val isSuspiciousTld = SUSPICIOUS_TLDS.any { host.endsWith(it) }
            val isIpHost = IP_URL_REGEX.containsMatchIn(lowerUrl)
            val hasLookalike = (host.contains("mpesa") || host.contains("m-pesa") || host.contains("safaricom") || host.contains("bank")) &&
                !host.endsWith("safaricom.co.ke") && !host.endsWith("safaricom.com")
            if (isShortener || isSuspiciousTld || isIpHost || hasLookalike) {
                suspiciousUrls.add(rawUrl)
            }
        }
        if (suspiciousUrls.isNotEmpty()) {
            reasons.add("Contains a suspicious or shortened link.")
        }

        // 3. Phishing wording check (when combined with ordinary sender, link, or M-Pesa mention)
        val hasPhishingPhrase = PHISHING_KEYWORDS.any { lower.contains(it) }
        val hasAnyUrl = URL_REGEX.containsMatchIn(body)
        if (hasPhishingPhrase && (hasAnyUrl || isOrdinaryPhoneNumber(rawAddress) || suspiciousUrls.isNotEmpty())) {
            reasons.add("Contains urgent request or scam phrasing.")
        }

        return ScamAssessment(
            isSuspicious = isFakeMpesa || suspiciousUrls.isNotEmpty() || (hasPhishingPhrase && hasAnyUrl),
            isFakeMpesa = isFakeMpesa,
            suspiciousUrls = suspiciousUrls.distinct(),
            reasons = reasons.distinct()
        )
    }

    fun extractOtp(body: String): String? {
        if (body.isBlank()) return null
        if (!OTP_CONTEXT_REGEX.containsMatchIn(body)) return null
        val lower = body.lowercase(Locale.US)

        // Prefer a digit sequence immediately near OTP/code keywords
        val keywordMatches = OTP_CONTEXT_REGEX.findAll(body).toList()
        val candidates = OTP_DIGIT_REGEX.findAll(body).mapNotNull { match ->
            val code = match.groupValues[1]
            // Skip plain calendar years unless it's explicitly a 4-digit OTP near "code is"
            val beforeStart = (match.range.first - 14).coerceAtLeast(0)
            val beforeText = lower.substring(beforeStart, match.range.first)
            if (OTP_IGNORE_WORDS.any { beforeText.contains(it) }) return@mapNotNull null
            if (code.length == 4 && (code.startsWith("202") || code.startsWith("203")) && !beforeText.contains("code") && !beforeText.contains("otp")) {
                return@mapNotNull null
            }
            val minDist = keywordMatches.minOf { kw ->
                kotlin.math.min(
                    kotlin.math.abs(match.range.first - kw.range.last),
                    kotlin.math.abs(kw.range.first - match.range.last)
                )
            }
            code to minDist
        }.toList()

        return candidates.minByOrNull { it.second }?.first
    }

    fun classifyMessage(rawAddress: String, body: String): InboxCategory {
        if (body.isBlank()) return InboxCategory.PERSONAL
        if (extractOtp(body) != null) return InboxCategory.OTPS
        if (isOfficialMpesaSender(rawAddress) || parseMpesaTransaction(
                id = "cls",
                rawAddress = rawAddress,
                body = body,
                timestamp = 0L
            ) != null
        ) {
            return InboxCategory.TRANSACTIONS
        }
        val promoScore = if (PROMO_REGEX.containsMatchIn(body)) 1 else 0
        val txScore = if (TRANSACTION_REGEX.containsMatchIn(body)) 1 else 0
        val isAlphanumericSender = rawAddress.any { it.isLetter() }
        return when {
            promoScore > 0 && txScore == 0 -> InboxCategory.PROMOTIONS
            txScore > 0 -> InboxCategory.TRANSACTIONS
            promoScore > 0 && isAlphanumericSender -> InboxCategory.PROMOTIONS
            isAlphanumericSender && body.contains("STOP", ignoreCase = true) -> InboxCategory.PROMOTIONS
            else -> InboxCategory.PERSONAL
        }
    }

    fun classifyThread(thread: SmsThread): InboxCategory =
        classifyMessage(thread.rawAddress, thread.lastMessagePreview)

    fun parseMpesaTransaction(
        id: String,
        rawAddress: String,
        body: String,
        timestamp: Long
    ): MpesaTransaction? {
        if (body.isBlank()) return null
        val official = isOfficialMpesaSender(rawAddress)
        val lower = body.lowercase(Locale.US)
        if (!official) {
            // Do not include spoofed/ordinary-number fake M-Pesa messages in the real ledger
            return null
        }

        val code = MPESA_CODE_REGEX.find(body)?.groupValues?.get(1) ?: return null
        val amountMatch = MPESA_AMOUNT_REGEX.find(body) ?: return null
        val amountCents = parseAmountToCents(amountMatch.groupValues[1]) ?: return null
        val balanceCents = MPESA_BALANCE_REGEX.find(body)?.groupValues?.get(1)?.let { parseAmountToCents(it) }

        val (txType, isIn, counterparty) = when {
            lower.contains("you have received") -> {
                val from = Regex("""from\s+(.+?)\s+on\s+""", RegexOption.IGNORE_CASE)
                    .find(body)?.groupValues?.get(1)?.trim().orEmpty()
                Triple(MpesaTxType.RECEIVED, true, from.ifBlank { "Incoming transfer" })
            }
            lower.contains("sent to") -> {
                val to = Regex("""sent to\s+(.+?)\s+on\s+""", RegexOption.IGNORE_CASE)
                    .find(body)?.groupValues?.get(1)?.trim().orEmpty()
                Triple(MpesaTxType.SENT, false, to.ifBlank { "Recipient" })
            }
            lower.contains("paid to") -> {
                val to = Regex("""paid to\s+(.+?)(?:\.\s*on\s+|\s+on\s+)""", RegexOption.IGNORE_CASE)
                    .find(body)?.groupValues?.get(1)?.trim().orEmpty()
                Triple(MpesaTxType.PAYBILL_TILL, false, to.ifBlank { "Merchant" })
            }
            lower.contains("bought") && lower.contains("airtime") -> {
                Triple(MpesaTxType.AIRTIME, false, "Airtime")
            }
            lower.contains("withdraw") -> {
                val agent = Regex("""from\s+(.+?)(?:\s+New\s+M-PESA|\.\s*New|$)""", RegexOption.IGNORE_CASE)
                    .find(body)?.groupValues?.get(1)?.trim().orEmpty()
                Triple(MpesaTxType.WITHDRAW, false, agent.ifBlank { "Agent withdrawal" })
            }
            lower.contains("credited") || lower.contains("received") -> {
                Triple(MpesaTxType.RECEIVED, true, "M-Pesa Credit")
            }
            else -> Triple(MpesaTxType.OTHER, false, "M-Pesa")
        }

        val date = Date(if (timestamp > 0L) timestamp else System.currentTimeMillis())
        val monthKey = synchronized(MONTH_KEY_FMT) { MONTH_KEY_FMT.format(date) }
        val monthLabel = synchronized(MONTH_LABEL_FMT) { MONTH_LABEL_FMT.format(date) }

        return MpesaTransaction(
            id = id,
            code = code,
            type = txType,
            isMoneyIn = isIn,
            amountCents = amountCents,
            counterparty = counterparty.take(64),
            balanceCents = balanceCents,
            timestamp = timestamp,
            monthKey = monthKey,
            monthLabel = monthLabel,
            rawBody = body
        )
    }

    fun summarizeMpesaByMonth(transactions: List<MpesaTransaction>): List<MpesaMonthlySummary> =
        transactions
            .sortedByDescending { it.timestamp }
            .groupBy { it.monthKey }
            .entries
            .sortedByDescending { it.key }
            .map { (monthKey, txs) ->
                MpesaMonthlySummary(
                    monthKey = monthKey,
                    monthLabel = txs.firstOrNull()?.monthLabel ?: monthKey,
                    totalInCents = txs.filter { it.isMoneyIn }.sumOf { it.amountCents },
                    totalOutCents = txs.filter { !it.isMoneyIn }.sumOf { it.amountCents },
                    transactions = txs
                )
            }

    fun formatKsh(cents: Long): String {
        val abs = kotlin.math.abs(cents)
        val whole = abs / 100L
        val frac = abs % 100L
        val sign = if (cents < 0L) "-" else ""
        val formattedWhole = String.format(Locale.US, "%,d", whole)
        return if (frac == 0L) {
            "${sign}Ksh $formattedWhole"
        } else {
            "${sign}Ksh $formattedWhole.${String.format(Locale.US, "%02d", frac)}"
        }
    }

    fun isThreadSuspicious(thread: SmsThread): ScamAssessment =
        analyzeScam(thread.rawAddress, thread.lastMessagePreview)

    fun isAnyMessageSuspicious(rawAddress: String, messages: List<SmsMessageItem>): ScamAssessment {
        val reasons = mutableListOf<String>()
        val urls = mutableListOf<String>()
        var fakeMpesa = false
        for (msg in messages) {
            if (msg.isOutgoing) continue
            val res = analyzeScam(rawAddress, msg.body)
            if (res.isSuspicious) {
                if (res.isFakeMpesa) fakeMpesa = true
                urls.addAll(res.suspiciousUrls)
                reasons.addAll(res.reasons)
            }
        }
        return ScamAssessment(
            isSuspicious = fakeMpesa || urls.isNotEmpty() || reasons.isNotEmpty(),
            isFakeMpesa = fakeMpesa,
            suspiciousUrls = urls.distinct(),
            reasons = reasons.distinct()
        )
    }

    private fun parseAmountToCents(raw: String): Long? {
        val normalized = raw.replace(",", "").trim()
        val value = normalized.toDoubleOrNull() ?: return null
        if (value <= 0.0 || value > 100_000_000.0) return null
        return (value * 100.0).roundToLong()
    }
}
