package com.dostprice.app

import java.text.NumberFormat
import java.util.Locale

/**
 * Clean, concise Hinglish / English responder for AskAnything.
 * Zero chatty filler paragraphs — direct answers, compact price summaries, and clear source labels.
 */
object DostResponder {

    private val inrFormatter: NumberFormat = NumberFormat.getIntegerInstance(Locale("en", "IN"))

    fun welcomeMessage(style: DostStyle = DostStyle.HINGLISH): String {
        return if (style == DostStyle.ENGLISH) {
            "Hey! Ask me anything — any general question or a live product price check. " +
                "Just type, speak, or paste a link!"
        } else {
            "Oye! Kuch bhi puch le — koi bhi sawal ho ya kisi product ka live rate check karna ho. " +
                "Bas likh de, bol de, ya link paste kar!"
        }
    }

    fun detectSmallTalkReply(input: String, style: DostStyle = DostStyle.HINGLISH): String? {
        val cleaned = input.trim().lowercase(Locale.ROOT)
            .replace(Regex("[!?.,]+"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()

        if (cleaned.isEmpty()) return null
        if (cleaned.contains("http://") || cleaned.contains("https://")) return null

        val greetings = setOf(
            "hi", "hii", "hiii", "hello", "helo", "hey", "heyy", "oye", "yo",
            "namaste", "kaise ho", "kaisa hai", "kya haal hai", "kya haal chal",
            "oye bhai kya haal chal", "bhai kya haal hai", "good morning",
            "good evening", "good afternoon", "sup", "supp"
        )
        val thanks = setOf(
            "shukriya", "thanks", "thank you", "thx", "tnx", "dhanyawad",
            "thanks bhai", "thank you bhai", "thanks yaar", "shukriya bhai",
            "bahut shukriya", "thank u"
        )
        val okCool = setOf(
            "ok", "okay", "okk", "cool", "sahi hai", "theek hai", "thik hai",
            "nice", "great", "accha", "acha", "hmm", "done", "mast", "badhiya"
        )
        val byes = setOf(
            "bye", "byee", "goodbye", "tata", "alvida", "chalta hu",
            "good night", "gn", "see ya", "bye bhai"
        )

        val en = style == DostStyle.ENGLISH
        return when {
            cleaned in greetings || cleaned.startsWith("kaise ho") || cleaned.startsWith("kya haal") ->
                if (en) "Hey! What would you like to ask or check today?"
                else "Badhiya! Kya puchna hai ya kis cheez ka rate check karna hai?"
            cleaned in thanks || cleaned.contains("shukriya") || cleaned.contains("thank you") || cleaned == "thanks" ->
                if (en) "You're welcome!"
                else "Koi baat nahi!"
            cleaned in okCool ->
                if (en) "Got it."
                else "Theek hai!"
            cleaned in byes ->
                if (en) "See you later!"
                else "Bye!"
            else -> null
        }
    }

    fun searchingReply(
        sites: List<StoreSite> = emptyList(),
        showGame: Boolean = false,
        style: DostStyle = DostStyle.HINGLISH
    ): String {
        return "Checking live prices..."
    }

    fun webSearchingReply(
        showGame: Boolean = false,
        style: DostStyle = DostStyle.HINGLISH
    ): String {
        return "Checking..."
    }

    fun webAnswerHeader(style: DostStyle = DostStyle.HINGLISH): String {
        // No filler intro — direct factual answer renders immediately at the top.
        return ""
    }

    fun webNoAnswerReply(style: DostStyle = DostStyle.HINGLISH): String {
        return noResultsReply(style)
    }

    fun webFailedNote(failedSources: List<String>, style: DostStyle = DostStyle.HINGLISH): String {
        return ""
    }

    fun aiDisclaimer(style: DostStyle = DostStyle.HINGLISH): String {
        return if (style == DostStyle.ENGLISH) {
            "Direct information fetched from the internet — please double-check if needed."
        } else {
            "Ye seedhi internet se aayi jankari hai — zaroorat ho to ek baar khud bhi check kar lein."
        }
    }

    fun linkIntroReply(
        sourceSite: StoreSite?,
        productTitle: String,
        sites: List<StoreSite>,
        style: DostStyle = DostStyle.HINGLISH
    ): String {
        return "Checking live prices..."
    }

    fun resultsSummary(
        results: List<ProductResult>,
        style: DostStyle = DostStyle.HINGLISH
    ): String {
        if (results.isEmpty()) return noResultsReply(style)
        val lowest = results.minByOrNull { it.priceInr } ?: return noResultsReply(style)
        return "Lowest: **${lowest.site.displayName}** (${lowest.priceFormatted})"
    }

    fun buildAdvisorNote(
        results: List<ProductResult>,
        style: DostStyle = DostStyle.HINGLISH
    ): String {
        val tips = mutableListOf<String>()
        results.firstOrNull { it.cheaperVariantHint.isNotBlank() }?.let {
            tips.add(it.cheaperVariantHint)
        }
        val saleHint = ProductAdvisor.getSaleSeasonHint(style = style)
        if (saleHint.isNotBlank()) {
            tips.add(saleHint)
        }
        return tips.joinToString("\n")
    }

    fun failedSitesNote(
        failedSites: List<StoreSite>,
        style: DostStyle = DostStyle.HINGLISH
    ): String {
        if (failedSites.isEmpty()) return ""
        val names = formatNameList(failedSites.map { it.displayName })
        return "Unavailable: $names"
    }

    fun noResultsReply(style: DostStyle = DostStyle.HINGLISH): String {
        return if (style == DostStyle.ENGLISH) {
            "No results found. Try a different name."
        } else {
            "Koi result nahi mila. Thoda alag naam try karein."
        }
    }

    fun linkExtractionFailedReply(style: DostStyle = DostStyle.HINGLISH): String {
        return if (style == DostStyle.ENGLISH) {
            "Could not read product name from link. Please type the product name."
        } else {
            "Link se product ka naam nahi mila. Product ka naam likh kar try karein."
        }
    }

    fun unsupportedLinkReply(style: DostStyle = DostStyle.HINGLISH): String {
        return if (style == DostStyle.ENGLISH) {
            "Only official store links are supported (Amazon, Flipkart, Myntra, Ajio, Meesho, Croma, Reliance Digital, Vijay Sales)."
        } else {
            "Sirf official store links supported hain (Amazon, Flipkart, Myntra, Ajio, Meesho, Croma, Reliance Digital, Vijay Sales)."
        }
    }

    fun formatInr(amount: Int): String {
        return "\u20B9${inrFormatter.format(amount)}"
    }

    fun formatShareDealText(queryTitle: String, results: List<ProductResult>): String {
        if (results.isEmpty()) return "AskAnything: $queryTitle"
        val sorted = results.sortedBy { it.priceInr }
        val best = sorted.first()
        val sb = StringBuilder()
        sb.appendLine("AskAnything Live Deal")
        sb.appendLine("Product: ${best.title}")
        sb.appendLine("Lowest: ${best.site.displayName} (${best.priceFormatted})")
        if (best.bankOfferHint.isNotBlank()) {
            sb.appendLine("Bank Offer: ${best.bankOfferHint}")
        }
        best.review?.let { review ->
            if (review.ratingText.isNotEmpty()) {
                sb.appendLine("Rating: ${review.ratingText} — ${review.verdict.badgeLabel}")
            }
        }
        sb.appendLine("Official Link: ${best.productUrl}")
        if (sorted.size > 1) {
            sb.appendLine()
            sb.appendLine("Other live prices:")
            sorted.drop(1).forEach { item ->
                sb.appendLine("- ${item.site.displayName}: ${item.priceFormatted}")
            }
        }
        sb.appendLine()
        sb.append("Checked via AskAnything")
        return sb.toString().trim()
    }

    fun formatShareAnswerText(question: String, answer: SynthesizedAnswer): String {
        return buildString {
            appendLine("Q: $question")
            appendLine()
            appendLine(answer.answerText)
            appendLine()
            appendLine("Source: ${answer.matchedSources.joinToString(", ")}")
            appendLine()
            append("Checked via AskAnything")
        }.trim()
    }

    private fun formatNameList(names: List<String>): String {
        return names.joinToString(", ")
    }
}
