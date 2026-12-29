package com.dostprice.app

import java.util.Calendar
import java.util.Locale

enum class DostStyle(val key: String) {
    HINGLISH("hinglish"),
    ENGLISH("english");

    companion object {
        fun fromKey(key: String?): DostStyle {
            return if (key == ENGLISH.key) ENGLISH else HINGLISH
        }
    }
}

/**
 * Smart on-device shopping advisor extracted from live WebView DOM text:
 * - Live review ratings, count & sentiment verdict
 * - Fake review / paid rating alert (rating >= 4.5 && reviewCount < 25)
 * - Seller trust & return policy alerts (Non-returnable, 7 Days Replacement, Assured, Prime)
 * - Bank offer / instant discount / coupon hints
 * - Cheaper variant / color detection across same search results
 * - On-device Indian sale season calendar hint
 */
object ProductAdvisor {

    private val BANK_OFFER_REGEX = Regex(
        "((?:HDFC|SBI|ICICI|Axis|Kotak|BOB|OneCard|HSBC|IDFC|IndusInd|Yes\\s+Bank|Amazon\\s+Pay|Flipkart\\s+Axis)[^\\n|•]{0,45}(?:₹\\s*[0-9,]+|\\d+\\s*%\\s*(?:off|instant|cashback|discount)))" +
            "|(₹\\s*[0-9,]{2,6}\\s*(?:off|instant\\s+discount|coupon|cashback)(?:\\s+(?:on|with)\\s+[A-Za-z ]{2,22})?)" +
            "|(\\b(?:apply|save)\\s+₹\\s*[0-9,]{2,6}\\s*(?:coupon|with\\s+coupon)?\\b)",
        RegexOption.IGNORE_CASE
    )

    private val TRUST_PATTERNS = listOf(
        "non-returnable" to "Non-returnable",
        "non returnable" to "Non-returnable",
        "not returnable" to "Non-returnable",
        "no return" to "Non-returnable",
        "7 days replacement" to "7 Days Replacement",
        "7 day replacement" to "7 Days Replacement",
        "7 days service center" to "7 Days Service Center Replacement",
        "10 days replacement" to "10 Days Replacement",
        "10 days return" to "10 Days Return",
        "14 days return" to "14 Days Return",
        "30 days return" to "30 Days Return",
        "easy return" to "Easy Return"
    )

    private val REVIEW_COUNT_NUMBER_REGEX = Regex("([0-9][0-9,]*(?:\\.[0-9]+)?)\\s*([kKmM])?")

    fun parseNumericReviewCount(raw: String): Int? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null
        val match = REVIEW_COUNT_NUMBER_REGEX.find(trimmed) ?: return null
        val base = match.groupValues[1].replace(",", "").toDoubleOrNull() ?: return null
        val suffix = match.groupValues[2].lowercase(Locale.ROOT)
        val total = when (suffix) {
            "k" -> base * 1_000
            "m" -> base * 1_000_000
            else -> base
        }.toInt()
        return if (total > 0) total else null
    }

    /**
     * Triggers an Amber Fake Review / Paid Rating warning when rating >= 4.5 and reviewCount < 25.
     */
    fun buildFakeReviewWarning(
        rating: Double?,
        reviewCountNumeric: Int?,
        style: DostStyle = DostStyle.HINGLISH
    ): String {
        if (rating == null || reviewCountNumeric == null) return ""
        if (rating >= 4.5 && reviewCountNumeric < 25) {
            return if (style == DostStyle.ENGLISH) {
                "High rating (${String.format(Locale.US, "%.1f", rating)}\u2605) but only $reviewCountNumeric reviews — check carefully before buying!"
            } else {
                "Rating to high hai par sirf $reviewCountNumeric logo ne review diya hai, thoda soch ke lena!"
            }
        }
        return ""
    }

    /**
     * Detects return policy & seller trust badges (Non-returnable, Replacement, Assured, Prime).
     */
    fun extractReturnPolicyInfo(rawText: String): ReturnPolicyInfo {
        val lower = rawText.lowercase(Locale.ROOT)
        var policyLabel = ""
        var isNonReturnable = false

        for ((needle, label) in TRUST_PATTERNS) {
            if (lower.contains(needle)) {
                policyLabel = label
                isNonReturnable = (label == "Non-returnable")
                break
            }
        }

        val badges = mutableListOf<String>()
        if (lower.contains("f-assured") || lower.contains("flipkart assured") || Regex("\\bassured\\b").containsMatchIn(lower)) {
            badges.add("Assured")
        }
        if (Regex("\\bprime\\b").containsMatchIn(lower)) {
            badges.add("Prime")
        }

        return ReturnPolicyInfo(
            policyLabel = policyLabel,
            isNonReturnable = isNonReturnable,
            trustBadges = badges
        )
    }

    /**
     * Extracts visible bank offer / instant discount / coupon text from a listing or page.
     */
    fun extractBankOfferHint(rawText: String): String {
        if (rawText.isBlank()) return ""
        val sanitized = rawText.replace(Regex("\\s+"), " ").trim()
        val match = BANK_OFFER_REGEX.find(sanitized) ?: return ""
        return match.value.trim().trimEnd('.', ',', ';').take(64)
    }

    /**
     * Checks if another listing on the same search page matches the same base model at a lower price.
     */
    fun detectCheaperVariantHint(
        chosenTitle: String,
        chosenPrice: Int,
        otherCandidates: List<Pair<String, Int>>,
        style: DostStyle = DostStyle.HINGLISH
    ): String {
        if (otherCandidates.isEmpty()) return ""
        val baseTokens = extractModelTokens(chosenTitle)
        if (baseTokens.size < 2) return ""

        val cheaper = otherCandidates
            .filter { (title, price) ->
                price in (chosenPrice / 2) until chosenPrice &&
                    title.lowercase(Locale.ROOT) != chosenTitle.lowercase(Locale.ROOT) &&
                    extractModelTokens(title).intersect(baseTokens).size >= 2
            }
            .minByOrNull { it.second } ?: return ""

        val diff = chosenPrice - cheaper.second
        if (diff < 100) return ""
        val diffFormatted = DostResponder.formatInr(diff)
        val priceFormatted = DostResponder.formatInr(cheaper.second)
        return if (style == DostStyle.ENGLISH) {
            "Tip: Another color/variant (${cheaper.first.take(38)}) is listed for $priceFormatted ($diffFormatted cheaper)!"
        } else {
            "Tip: Same model ka doosra color/variant (${cheaper.first.take(38)}) sirf $priceFormatted me mila ($diffFormatted sasta)!"
        }
    }

    private fun extractModelTokens(title: String): Set<String> {
        val ignored = setOf(
            "black", "white", "blue", "green", "red", "yellow", "silver", "gold",
            "grey", "gray", "titanium", "natural", "midnight", "pink", "purple",
            "with", "for", "and", "the", "new", "edition", "series", "gb", "ram"
        )
        return title.lowercase(Locale.ROOT)
            .split(Regex("[^a-z0-9]+"))
            .filter { it.length >= 2 && it !in ignored }
            .toSet()
    }

    /**
     * On-device calendar check for common Indian sale windows:
     * - Oct 1 – Nov 15 (Diwali / Big Billion Days / Great Indian Festival)
     * - Jan 13 – Jan 26 (Republic Day sale week)
     * - Aug 1 – Aug 15 (Independence Day sale week)
     * - Late month (25th – 31st)
     */
    fun getSaleSeasonHint(
        calendar: Calendar = Calendar.getInstance(),
        style: DostStyle = DostStyle.HINGLISH
    ): String {
        val month = calendar.get(Calendar.MONTH) + 1 // 1..12
        val day = calendar.get(Calendar.DAY_OF_MONTH)

        val saleName = when {
            (month == 10) || (month == 11 && day <= 15) -> "Festive / Diwali Sale"
            month == 1 && day in 13..26 -> "Republic Day Sale"
            month == 8 && day in 1..15 -> "Independence Day Sale"
            day >= 25 -> "Month-End Sale"
            else -> return ""
        }

        return if (style == DostStyle.ENGLISH) {
            "$saleName is around the corner — if it's not urgent, waiting a bit could save more!"
        } else {
            "Sale aas-paas hai ($saleName), zaroori na ho to thoda ruk sakta hai bhai!"
        }
    }
}

data class ReturnPolicyInfo(
    val policyLabel: String,
    val isNonReturnable: Boolean,
    val trustBadges: List<String>
)
