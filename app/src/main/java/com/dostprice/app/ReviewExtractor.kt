package com.dostprice.app

import java.util.Locale

/**
 * Parses live customer rating, review count, and sentiment highlights
 * from WebView DOM extracts, computes Dost Verdict badge, and flags
 * suspicious high-rating / low-review-count listings.
 */
object ReviewExtractor {

    private val POSITIVE_PATTERNS = listOf(
        "value for money" to "Value for money",
        "worth the money" to "Worth the price",
        "worth every penny" to "Value for money",
        "good battery" to "Solid battery",
        "great battery" to "Solid battery",
        "battery backup" to "Solid battery",
        "battery life" to "Good battery",
        "great camera" to "Great camera",
        "good camera" to "Good camera",
        "awesome camera" to "Great camera",
        "comfortable" to "Comfortable fit",
        "good quality" to "Good quality",
        "great quality" to "Great quality",
        "awesome quality" to "Top quality",
        "good sound" to "Good sound",
        "great sound" to "Great sound",
        "bass" to "Punchy bass",
        "fast delivery" to "Fast delivery",
        "great display" to "Crisp display",
        "good display" to "Good display",
        "lightweight" to "Lightweight",
        "sturdy" to "Solid build",
        "build quality" to "Good build"
    )

    private val NEGATIVE_PATTERNS = listOf(
        "heats up" to "Heats up",
        "heating issue" to "Heats up",
        "overheat" to "Heats up",
        "poor build" to "Poor build",
        "cheap quality" to "Poor build",
        "bad quality" to "Bad quality",
        "battery drain" to "Battery drain",
        "slow charging" to "Slow charging",
        "average camera" to "Average camera",
        "bad sound" to "Weak sound",
        "size runs small" to "Runs small",
        "runs small" to "Runs small",
        "overpriced" to "Feels overpriced",
        "damaged" to "Delivery damage",
        "defective" to "Defect reports",
        "worst" to "Negative reviews",
        "not worth" to "Not worth it"
    )

    fun buildReview(
        rawRating: String,
        rawReviewCount: String,
        rawSentimentSnippet: String,
        style: DostStyle = DostStyle.HINGLISH
    ): ProductReview? {
        val rating = parseRating(rawRating)
        val numericCount = ProductAdvisor.parseNumericReviewCount(rawReviewCount)
        val reviewCount = normalizeReviewCount(rawReviewCount)
        val snippetLower = rawSentimentSnippet.lowercase(Locale.ROOT)

        val pros = extractHighlights(snippetLower, POSITIVE_PATTERNS)
        val cons = extractHighlights(snippetLower, NEGATIVE_PATTERNS)

        // Do not fabricate reviews when neither rating nor highlights are present
        if (rating == null && pros.isEmpty() && cons.isEmpty()) {
            return null
        }

        val verdict = computeVerdict(rating)
        val ratingText = rating?.let { String.format(Locale.US, "%.1f\u2605", it) }.orEmpty()
        val fakeWarning = ProductAdvisor.buildFakeReviewWarning(rating, numericCount, style)
        val summary = buildVerdictSummary(verdict, ratingText, pros, cons, style)

        return ProductReview(
            rating = rating,
            ratingText = ratingText,
            reviewCount = reviewCount,
            reviewCountNumeric = numericCount,
            pros = pros,
            cons = cons,
            verdict = verdict,
            verdictSummary = summary,
            fakeReviewWarning = fakeWarning
        )
    }

    fun computeVerdict(rating: Double?): ReviewVerdict {
        if (rating == null) return ReviewVerdict.UNKNOWN
        return when {
            rating >= 4.3 -> ReviewVerdict.MUST_BUY
            rating >= 3.8 -> ReviewVerdict.DECENT
            else -> ReviewVerdict.AVOID
        }
    }

    fun parseRating(raw: String): Double? {
        val match = Regex("([1-5](?:\\.[0-9]{1,2})?)").find(raw) ?: return null
        val value = match.groupValues[1].toDoubleOrNull() ?: return null
        return if (value in 1.0..5.0) value else null
    }

    fun normalizeReviewCount(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return ""
        val match = Regex("([0-9][0-9,.]*[kKmM]?)").find(trimmed) ?: return ""
        val num = match.groupValues[1]
        return when {
            trimmed.contains("review", ignoreCase = true) -> "$num reviews"
            trimmed.contains("rating", ignoreCase = true) -> "$num ratings"
            else -> "$num+ ratings"
        }
    }

    private fun extractHighlights(
        lowerText: String,
        patterns: List<Pair<String, String>>
    ): List<String> {
        if (lowerText.isBlank()) return emptyList()
        val found = linkedSetOf<String>()
        for ((needle, label) in patterns) {
            if (lowerText.contains(needle)) {
                found.add(label)
                if (found.size >= 3) break
            }
        }
        return found.toList()
    }

    private fun buildVerdictSummary(
        verdict: ReviewVerdict,
        ratingText: String,
        pros: List<String>,
        cons: List<String>,
        style: DostStyle
    ): String {
        val proPhrase = pros.firstOrNull()
        val conPhrase = cons.firstOrNull()
        return if (style == DostStyle.ENGLISH) {
            when (verdict) {
                ReviewVerdict.MUST_BUY -> if (proPhrase != null) {
                    "Rated $ratingText — buyers love it ($proPhrase)."
                } else {
                    "Rated $ratingText — strong customer feedback."
                }
                ReviewVerdict.DECENT -> if (conPhrase != null) {
                    "Decent $ratingText rating, though some mention: $conPhrase."
                } else {
                    "Mixed reviews at $ratingText. Check price before buying."
                }
                ReviewVerdict.AVOID -> {
                    val reason = conPhrase ?: "quality/heating complaints"
                    "Low rating ($ratingText) — reviewers flagged $reason."
                }
                ReviewVerdict.UNKNOWN -> when {
                    proPhrase != null -> "Buyers highlight: $proPhrase."
                    conPhrase != null -> "Watch out: $conPhrase mentioned."
                    else -> ""
                }
            }
        } else {
            when (verdict) {
                ReviewVerdict.MUST_BUY -> if (proPhrase != null) {
                    "Bhai log deewane hain iske, $ratingText rating hai! $proPhrase bol rahe hain sab."
                } else {
                    "Bhai log deewane hain iske, $ratingText rating hai! Solid deal lag rahi hai."
                }
                ReviewVerdict.DECENT -> if (conPhrase != null) {
                    "Rating okay hai ($ratingText), par kuch log bol rahe hain: $conPhrase."
                } else {
                    "Overpriced thoda lag sakta hai, par rating okay hai ($ratingText). Reviews mixed hain."
                }
                ReviewVerdict.AVOID -> {
                    val reason = conPhrase ?: "product kharab/heats up"
                    "Avoid kar yaar, log bol rahe hain $reason ho raha hai ($ratingText)."
                }
                ReviewVerdict.UNKNOWN -> when {
                    proPhrase != null -> "Log bol rahe hain: $proPhrase."
                    conPhrase != null -> "Dhyan dena bhai: $conPhrase mention hua hai."
                    else -> ""
                }
            }
        }
    }
}
