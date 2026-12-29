package com.dostprice.app

import java.text.NumberFormat
import java.util.Locale

/**
 * Warm, casual Hinglish (or Simple English) persona for Dost Price.
 * Handles welcome message, small talk detection, searching updates,
 * results summaries (savings, top bank offer, cheaper variant & sale hints),
 * failed-site notes, and formatted deal sharing.
 */
object DostResponder {

    private var searchTemplateIndex = 0
    private var resultTemplateIndex = 0
    private val inrFormatter: NumberFormat = NumberFormat.getIntegerInstance(Locale("en", "IN"))

    fun welcomeMessage(style: DostStyle = DostStyle.HINGLISH): String {
        return if (style == DostStyle.ENGLISH) {
            "Hey! Looking to buy something or check a price? Type the product name, paste a link, " +
                "or tap the mic — I'll check live prices and reviews across 5 official stores!"
        } else {
            "Oye! Kya haal hai? Koi product lena hai ya price check karna hai? " +
                "Bas naam likh de, link paste kar de, ya mic daba ke bol de — main abhi " +
                "5 sites pe live rate aur reviews dekh ke batata hoon!"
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
                if (en) "Doing great! What are you planning to buy today? Send a name or link."
                else "Arre bhai, badhiya! Bata aaj kya kharidne ka irada hai? Naam ya link bhej."
            cleaned in thanks || cleaned.contains("shukriya") || cleaned.contains("thank you") || cleaned == "thanks" ->
                if (en) "Anytime! Let me know whenever you want to compare another product."
                else "Arre koi baat nahi bhai! Apna hi kaam hai. Aur kuch dekhna ho to bol."
            cleaned in okCool ->
                if (en) "Sounds good! Send me a message anytime you want a live price check."
                else "Sahi hai! Jab bhi kuch check karna ho, message daal dena."
            cleaned in byes ->
                if (en) "See you later! Drop back anytime you're shopping."
                else "Chal bhai, milte hain! Jab bhi shopping ka mann bane, yaad kar lena."
            else -> null
        }
    }

    fun searchingReply(
        sites: List<StoreSite>,
        showGame: Boolean = false,
        style: DostStyle = DostStyle.HINGLISH
    ): String {
        val siteList = formatSiteList(sites)
        if (style == DostStyle.ENGLISH) {
            val suffix = if (showGame) " Play Deal Runner below while I check!" else ""
            return "Checking live prices, reviews & return policies across $siteList…$suffix"
        }
        val templates = if (showGame) {
            listOf(
                "Ruk bhai, $siteList pe live rate, reviews aur return policy check kar raha hoon… tab tak ye khel le! (Tap to Jump)",
                "Ek second de yaar, 5 sites khol ke asli rate nikal raha hoon… tab tak Deal Runner me high score bana!"
            )
        } else {
            listOf(
                "Ruk bhai, $siteList pe live rate, reviews aur return policy check kar raha hoon…",
                "Ek second de yaar, saari sites khol ke asli rate aur reviews nikal raha hoon…"
            )
        }
        val reply = templates[searchTemplateIndex % templates.size]
        searchTemplateIndex++
        return reply
    }

    fun linkIntroReply(
        sourceSite: StoreSite?,
        productTitle: String,
        sites: List<StoreSite>,
        style: DostStyle = DostStyle.HINGLISH
    ): String {
        val cleanTitle = productTitle.take(56)
        return if (style == DostStyle.ENGLISH) {
            val from = sourceSite?.displayName?.let { "from $it" } ?: ""
            "Got your link $from! Checking live prices and reviews for **$cleanTitle** across ${sites.size} stores…"
        } else {
            val fromText = sourceSite?.displayName?.let { "$it se" } ?: "ek"
            "Oye, $fromText link bheja tune! Is **$cleanTitle** ka live price aur reviews baaki ${sites.size} sites pe bhi check kar raha hoon…"
        }
    }

    fun resultsSummary(
        results: List<ProductResult>,
        style: DostStyle = DostStyle.HINGLISH
    ): String {
        if (results.isEmpty()) return noResultsReply(style)

        val sorted = results.sortedBy { it.priceInr }
        val lowest = sorted.first()
        val highest = sorted.last()
        val savings = highest.priceInr - lowest.priceInr
        val topBankOffer = results.firstOrNull { it.bankOfferHint.isNotBlank() }?.bankOfferHint.orEmpty()
        val bankNote = if (topBankOffer.isNotBlank()) {
            if (style == DostStyle.ENGLISH) " Top offer: **$topBankOffer**."
            else " Offer alert: **$topBankOffer**!"
        } else {
            ""
        }

        return if (style == DostStyle.ENGLISH) {
            when {
                sorted.size == 1 ->
                    "Found a live listing on **${lowest.site.displayName}** at ${lowest.priceFormatted}.$bankNote Tap below to open the official store:"
                savings < 100 ->
                    "Prices are nearly identical everywhere — **${lowest.site.displayName}** is slightly cheaper at ${lowest.priceFormatted}.$bankNote"
                else ->
                    "Best live price is on **${lowest.site.displayName}** at ${lowest.priceFormatted} — saving **${formatInr(savings)}** vs ${highest.site.displayName}!$bankNote"
            }
        } else {
            when {
                sorted.size == 1 ->
                    "Le bhai, abhi sirf **${lowest.site.displayName}** pe live price mila hai (${lowest.priceFormatted}).$bankNote Niche tap karke seedha official link khol le:"
                savings < 100 ->
                    "Sab jagah lagbhag same hi rate chal raha hai bhai, bas **${lowest.site.displayName}** thoda sasta hai (${lowest.priceFormatted}).$bankNote"
                else -> {
                    val savingsStr = formatInr(savings)
                    val templates = listOf(
                        "Le bhai, dekh liya! Abhi sabse sasta **${lowest.site.displayName}** pe mil raha hai (sirf ${lowest.priceFormatted}). ${highest.site.displayName} se seedha **$savingsStr** bach rahe hain!$bankNote",
                        "Ye raha live hisaab-kitaab yaar. Sabse sahi deal **${lowest.site.displayName}** pe chal rahi hai ${lowest.priceFormatted} ki.$bankNote Niche tap karke seedha khol le:"
                    )
                    val reply = templates[resultTemplateIndex % templates.size]
                    resultTemplateIndex++
                    reply
                }
            }
        }
    }

    /**
     * Builds optional extra advisor note combining cheaper variant hint and sale season hint.
     */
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
        val names = formatSiteList(failedSites)
        return if (style == DostStyle.ENGLISH) {
            "$names didn't load right now — network looks slow or the store is busy."
        } else {
            "$names abhi load nahi hua yaar, network slow lag raha hai."
        }
    }

    fun noResultsReply(style: DostStyle = DostStyle.HINGLISH): String {
        return if (style == DostStyle.ENGLISH) {
            "Couldn't find an exact match. Try typing a clearer product name or full model number."
        } else {
            "Arre yaar, is naam se kuch sahi sa mila nahi. Thoda clear naam ya poora model likh ke bhej na."
        }
    }

    fun linkExtractionFailedReply(style: DostStyle = DostStyle.HINGLISH): String {
        return if (style == DostStyle.ENGLISH) {
            "Couldn't read the product name from that link. Try sending the link along with the product name!"
        } else {
            "Arre bhai, is link se product ka naam nikal nahi paaya. Link ke saath product ka naam bhi likh ke bhej de na!"
        }
    }

    fun unsupportedLinkReply(style: DostStyle = DostStyle.HINGLISH): String {
        return if (style == DostStyle.ENGLISH) {
            "For safety, only official store links are supported (Amazon, Flipkart, Myntra, Ajio, Meesho, Croma, Reliance Digital, Vijay Sales)."
        } else {
            "Ye link official Indian shopping site ka nahi laga yaar (Amazon, Flipkart, Myntra, Ajio, Meesho, Croma, Reliance Digital, Vijay Sales). Direct product naam ya genuine link bhej!"
        }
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
