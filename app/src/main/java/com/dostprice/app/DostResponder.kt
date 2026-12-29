package com.dostprice.app

import java.text.NumberFormat
import java.util.Locale

/**
 * Warm, casual Hinglish Indian best-friend persona for Dost Price.
 * Handles welcome message, small talk detection, searching updates,
 * results summaries, failed-site notes, and formatted deal sharing.
 */
object DostResponder {

    private var searchTemplateIndex = 0
    private var resultTemplateIndex = 0
    private val inrFormatter: NumberFormat = NumberFormat.getIntegerInstance(Locale("en", "IN"))

    fun welcomeMessage(): String {
        return "Oye! Kya haal hai? Koi product lena hai ya price check karna hai? " +
            "Bas naam likh de, link paste kar de, ya mic daba ke bol de — main abhi " +
            "5 sites pe live rate dekh ke batata hoon!"
    }

    /**
     * Detects casual greetings, thanks, acknowledgements, and goodbyes
     * so small talk never triggers unnecessary WebView scrapes.
     */
    fun detectSmallTalkReply(input: String): String? {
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

        return when {
            cleaned in greetings || cleaned.startsWith("kaise ho") || cleaned.startsWith("kya haal") ->
                "Arre bhai, badhiya! Bata aaj kya kharidne ka irada hai? Naam ya link bhej."
            cleaned in thanks || cleaned.contains("shukriya") || cleaned.contains("thank you") || cleaned == "thanks" ->
                "Arre koi baat nahi bhai! Apna hi kaam hai. Aur kuch dekhna ho to bol."
            cleaned in okCool ->
                "Sahi hai! Jab bhi kuch check karna ho, message daal dena."
            cleaned in byes ->
                "Chal bhai, milte hain! Jab bhi shopping ka mann bane, yaad kar lena."
            else -> null
        }
    }

    fun searchingReply(sites: List<StoreSite>): String {
        val siteList = formatSiteList(sites)
        val templates = listOf(
            "Ruk bhai, $siteList pe abhi live check kar raha hoon…",
            "Ek second de yaar, saari sites khol ke asli rate aur reviews nikal raha hoon…"
        )
        val reply = templates[searchTemplateIndex % templates.size]
        searchTemplateIndex++
        return reply
    }

    fun linkIntroReply(sourceSite: StoreSite?, productTitle: String, sites: List<StoreSite>): String {
        val fromText = sourceSite?.displayName?.let { "$it se" } ?: "ek"
        val cleanTitle = productTitle.take(60)
        return "Oye, $fromText link bheja tune! Is **$cleanTitle** ka live price " +
            "aur log kya bol rahe hain, baaki ${sites.size} sites pe bhi check kar raha hoon…"
    }

    fun resultsSummary(results: List<ProductResult>, query: String): String {
        if (results.isEmpty()) return noResultsReply()

        val sorted = results.sortedBy { it.priceInr }
        val lowest = sorted.first()
        val highest = sorted.last()
        val savings = highest.priceInr - lowest.priceInr

        return when {
            sorted.size == 1 -> {
                "Le bhai, abhi sirf **${lowest.site.displayName}** pe live price mila hai " +
                    "(${lowest.priceFormatted}). Niche tap karke seedha official link khol le:"
            }
            savings < 100 -> {
                "Sab jagah lagbhag same hi rate chal raha hai bhai, bas " +
                    "**${lowest.site.displayName}** thoda sasta hai (${lowest.priceFormatted})."
            }
            else -> {
                val savingsStr = formatInr(savings)
                val templates = listOf(
                    "Le bhai, dekh liya! Abhi sabse sasta **${lowest.site.displayName}** pe mil raha hai " +
                        "(sirf ${lowest.priceFormatted}). ${highest.site.displayName} se seedha " +
                        "$savingsStr bach rahe hain!",
                    "Ye raha live hisaab-kitaab yaar. Sabse sahi deal **${lowest.site.displayName}** " +
                        "pe chal rahi hai ${lowest.priceFormatted} ki. Niche tap karke seedha khol le:"
                )
                val reply = templates[resultTemplateIndex % templates.size]
                resultTemplateIndex++
                reply
            }
        }
    }

    fun failedSitesNote(failedSites: List<StoreSite>): String {
        if (failedSites.isEmpty()) return ""
        val names = formatSiteList(failedSites)
        return "$names abhi load nahi hua yaar, shayad network slow hai ya unki site busy hai."
    }

    fun noResultsReply(): String {
        return "Arre yaar, is naam se kuch sahi sa mila nahi. Thoda clear naam ya poora model likh ke bhej na."
    }

    fun linkExtractionFailedReply(): String {
        return "Arre bhai, is link se product ka naam nikal nahi paaya. Link ke saath product ka naam bhi likh ke bhej de na!"
    }

    fun unsupportedLinkReply(): String {
        return "Ye link official Indian shopping site ka nahi laga yaar (Amazon, Flipkart, Myntra, Ajio, Croma, Reliance Digital, Vijay Sales, Meesho). Direct product naam ya genuine link bhej!"
    }

    fun formatInr(amount: Int): String {
        return "\u20B9${inrFormatter.format(amount)}"
    }

    fun formatShareDealText(queryTitle: String, results: List<ProductResult>): String {
        if (results.isEmpty()) return "Dost Price: $queryTitle"
        val sorted = results.sortedBy { it.priceInr }
        val best = sorted.first()
        val sb = StringBuilder()
        sb.appendLine("Dost Price Live Deal \uD83D\uDD25")
        sb.appendLine("Product: ${best.title}")
        sb.appendLine("Best Price: ${best.priceFormatted} on ${best.site.displayName}")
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
        sb.append("Checked live via Dost Price")
        return sb.toString().trim()
    }

    private fun formatSiteList(sites: List<StoreSite>): String {
        val names = sites.map { it.displayName }
        return when (names.size) {
            0 -> ""
            1 -> names[0]
            2 -> "${names[0]} aur ${names[1]}"
            else -> "${names.dropLast(1).joinToString(", ")} aur ${names.last()}"
        }
    }
}
