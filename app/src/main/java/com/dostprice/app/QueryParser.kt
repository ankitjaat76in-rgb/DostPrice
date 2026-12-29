package com.dostprice.app

import java.net.URI
import java.util.Locale

enum class QueryMode {
    SMALL_TALK,
    SHOPPING,
    WEB_QUESTION
}

data class ParsedQuery(
    val mode: QueryMode,
    val rawInput: String,
    val cleanedQuery: String,
    val extractedUrl: String?,
    val urlSourceSite: StoreSite?,
    val category: ProductCategory,
    val targetSites: List<StoreSite>,
    val maxBudgetInr: Int?
)

/**
 * Dual-mode query router & smart Hinglish parser:
 * - Mode A: SMALL_TALK (greetings, thanks, ok, bye)
 * - Mode B: SHOPPING (official store URLs or shopping/product keywords)
 * - Mode C: WEB_QUESTION (any GK, current affairs, factual, or '?' question without shopping intent)
 */
object QueryParser {

    private val FILLER_WORDS = setOf(
        "bhai", "yaar", "bro", "check", "kr", "kar", "karna", "rate", "rates",
        "price", "prices", "kitne", "kitna", "ka", "ki", "ke", "hai", "h",
        "bata", "batao", "dekh", "dikha", "under", "andar", "please", "plz",
        "zara", "ek", "kya", "chal", "raha", "rahi", "me", "mein", "kuch",
        "live", "de", "do", "na", "abhi", "ye", "oye", "iska", "iski", "pe",
        "par", "se", "wala", "wali", "bhej", "dikhana", "batana", "karo"
    )

    private val FASHION_KEYWORDS = setOf(
        "shoes", "shoe", "tshirt", "t-shirt", "tee", "shirt", "shirts", "jeans",
        "kurta", "kurti", "dress", "dresses", "sneaker", "sneakers", "nike",
        "puma", "adidas", "hoodie", "hoodies", "watch", "watches", "jacket",
        "sandal", "sandals", "slipper", "slippers", "saree", "trouser",
        "trousers", "chino", "chinos", "cap", "belt", "reebok", "skechers",
        "levis", "zara", "campus", "woodland", "crocs", "denim", "top",
        "tops", "heels", "loafers", "flats", "sweater", "sweatshirt", "shorts",
        "joggers", "trackpant", "suit", "blazer", "lehenga", "handbag", "wallet"
    )

    private val SHOPPING_KEYWORDS = setOf(
        "price", "prices", "rate", "rates", "buy", "cost", "deal", "deals",
        "offer", "offers", "discount", "sasta", "under", "budget", "order",
        "phone", "mobile", "smartphone", "iphone", "samsung", "oneplus", "xiaomi",
        "redmi", "realme", "vivo", "oppo", "pixel", "motorola", "laptop", "macbook",
        "tablet", "ipad", "tv", "earbuds", "headphones", "headset", "speaker",
        "boat", "jbl", "sony", "smartwatch", "camera", "fridge", "ac", "cooler",
        "mixer", "washing", "monitor", "keyboard", "mouse", "ssd", "router",
        "charger", "powerbank", "perfume", "bag", "backpack", "bottle"
    ) + FASHION_KEYWORDS

    private val QUESTION_KEYWORDS = setOf(
        "kaun", "kon", "kya", "kab", "kahan", "kaha", "kyu", "kyun", "kaise",
        "who", "what", "when", "where", "why", "how", "which", "whom",
        "pm", "cm", "president", "capital", "history", "meaning", "matlab",
        "define", "definition", "explain", "difference", "population", "ceo",
        "founder", "inventor", "weather", "score", "match", "news", "formula",
        "fullform", "full form", "tallest", "largest", "smallest", "fastest",
        "distance", "currency", "language", "gdp", "birthday", "age", "height"
    )

    private val ACCESSORY_KEYWORDS = setOf(
        "cover", "case", "tempered", "glass", "guard", "cable", "sticker",
        "pouch", "skin", "protector", "sleeve", "holder", "mount", "strap",
        "bumper", "folio", "film", "decal", "lanyard", "replacement", "back cover",
        "flip cover", "screen guard"
    )

    private val URL_REGEX = Regex("https?://[^\\s\"'<>]+", RegexOption.IGNORE_CASE)
    private val BUDGET_REGEX = Regex(
        "(?:under|below|ke\\s+andar|tak|less\\s+than)\\s*₹?\\s*([0-9][0-9,]{1,7})|₹?\\s*([0-9][0-9,]{1,7})\\s*(?:ke\\s+andar|tak|under)",
        RegexOption.IGNORE_CASE
    )

    fun parse(rawInput: String): ParsedQuery {
        val trimmed = rawInput.trim()
        val urlMatch = URL_REGEX.find(trimmed)
        val rawUrl = urlMatch?.value?.trimEnd('.', ',', ';', ')', ']')
        val validUrl = rawUrl?.let { sanitizeOfficialUrl(it) }
        val urlSite = validUrl?.let { getOfficialSite(it) }

        val textWithoutUrl = if (urlMatch != null) {
            trimmed.replace(urlMatch.value, " ").trim()
        } else {
            trimmed
        }

        val maxBudget = extractBudget(textWithoutUrl)
        val cleaned = cleanProductQuery(textWithoutUrl)
        val category = detectCategory(cleaned.ifEmpty { trimmed })
        val sites = getTargetSites(category)
        val mode = classifyMode(trimmed, hasUrl = (urlMatch != null), maxBudget = maxBudget)

        return ParsedQuery(
            mode = mode,
            rawInput = trimmed,
            cleanedQuery = cleaned,
            extractedUrl = validUrl,
            urlSourceSite = urlSite,
            category = category,
            targetSites = sites,
            maxBudgetInr = maxBudget
        )
    }

    /**
     * Classifies user input into Mode A (SMALL_TALK), Mode B (SHOPPING), or Mode C (WEB_QUESTION).
     */
    fun classifyMode(rawInput: String, hasUrl: Boolean = false, maxBudget: Int? = null): QueryMode {
        val trimmed = rawInput.trim()
        if (hasUrl) return QueryMode.SHOPPING
        if (DostResponder.detectSmallTalkReply(trimmed) != null) return QueryMode.SMALL_TALK

        val lower = trimmed.lowercase(Locale.ROOT)
        val tokens = lower.split(Regex("[^a-z0-9-]+")).filter { it.isNotEmpty() }.toSet()

        val hasShoppingIntent = maxBudget != null ||
            tokens.any { it in SHOPPING_KEYWORDS } ||
            lower.contains("kitne ka") ||
            lower.contains("kitna ka") ||
            lower.contains("ke andar") ||
            lower.contains("ka rate") ||
            lower.contains("ka price") ||
            lower.contains("buy ")

        val hasQuestionIntent = trimmed.endsWith("?") ||
            tokens.any { it in QUESTION_KEYWORDS } ||
            lower.contains("full form") ||
            lower.contains("batao ") ||
            lower.contains("matlab kya")

        return when {
            hasShoppingIntent -> QueryMode.SHOPPING
            hasQuestionIntent -> QueryMode.WEB_QUESTION
            else -> QueryMode.SHOPPING
        }
    }

    fun cleanProductQuery(input: String): String {
        val withoutBudget = input
            .replace(BUDGET_REGEX, " ")
            .replace(Regex("[^a-zA-Z0-9\\s+.\"'/-]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()

        val tokens = withoutBudget.split(" ").filter { token ->
            val lower = token.lowercase(Locale.ROOT).trim('.', ',', '?', '!', '"', '\'')
            lower.isNotEmpty() && lower !in FILLER_WORDS
        }
        return tokens.joinToString(" ").trim()
    }

    private fun extractBudget(input: String): Int? {
        val match = BUDGET_REGEX.find(input) ?: return null
        val numericStr = (match.groupValues[1].ifEmpty { match.groupValues[2] })
            .replace(",", "")
        val value = numericStr.toIntOrNull() ?: return null
        return if (value in 100..500000) value else null
    }

    fun detectCategory(query: String): ProductCategory {
        val lower = query.lowercase(Locale.ROOT)
        val tokens = lower.split(Regex("[^a-z0-9-]+")).filter { it.isNotEmpty() }
        val hasFashion = tokens.any { it in FASHION_KEYWORDS } ||
            lower.contains("t shirt") ||
            lower.contains("air force") ||
            lower.contains("running shoe")
        return if (hasFashion) ProductCategory.FASHION else ProductCategory.ELECTRONICS
    }

    fun getTargetSites(category: ProductCategory): List<StoreSite> {
        return when (category) {
            ProductCategory.FASHION -> listOf(
                StoreSite.AMAZON,
                StoreSite.FLIPKART,
                StoreSite.MYNTRA,
                StoreSite.AJIO,
                StoreSite.MEESHO
            )
            ProductCategory.ELECTRONICS -> listOf(
                StoreSite.AMAZON,
                StoreSite.FLIPKART,
                StoreSite.CROMA,
                StoreSite.RELIANCE_DIGITAL,
                StoreSite.VIJAY_SALES
            )
        }
    }

    fun isRelevantProduct(candidateTitle: String, userQuery: String): Boolean {
        val titleLower = candidateTitle.lowercase(Locale.ROOT)
        val queryLower = userQuery.lowercase(Locale.ROOT)
        if (titleLower.isBlank() || titleLower.length < 3) return false

        for (acc in ACCESSORY_KEYWORDS) {
            val regex = Regex("\\b${Regex.escape(acc)}\\b")
            if (regex.containsMatchIn(titleLower) && !regex.containsMatchIn(queryLower)) {
                return false
            }
        }

        val meaningfulTokens = queryLower
            .split(Regex("[^a-z0-9]+"))
            .filter { it.length >= 2 && it !in FILLER_WORDS }

        if (meaningfulTokens.isEmpty()) return true
        return meaningfulTokens.any { token -> titleLower.contains(token) }
    }

    fun extractFirstUrl(text: String): String? {
        return URL_REGEX.find(text)?.value?.trimEnd('.', ',', ';', ')', ']')
    }

    fun isOfficialProductUrl(url: String): Boolean = sanitizeOfficialUrl(url) != null

    fun getOfficialSite(url: String): StoreSite? {
        return try {
            val uri = URI(url.trim())
            val host = uri.host ?: return null
            StoreSite.fromHost(host)
        } catch (_: Exception) {
            null
        }
    }

    fun sanitizeOfficialUrl(rawUrl: String): String? {
        return try {
            val candidate = rawUrl.trim()
            if (candidate.isEmpty()) return null
            val uri = URI(candidate)
            val scheme = uri.scheme?.lowercase(Locale.ROOT) ?: return null
            if (scheme != "https" && scheme != "http") return null

            val host = uri.host?.lowercase(Locale.ROOT) ?: return null
            val site = StoreSite.fromHost(host) ?: return null

            val safeHost = if (host == site.officialDomain || host.endsWith(".${site.officialDomain}")) {
                host
            } else {
                return null
            }

            val query = uri.rawQuery
            val lowerQuery = query?.lowercase(Locale.ROOT).orEmpty()
            if (lowerQuery.contains("redirect=http") ||
                lowerQuery.contains("url=http") ||
                lowerQuery.contains("target=http")
            ) {
                return null
            }

            val safePath = uri.rawPath.orEmpty().ifEmpty { "/" }
            val safeQuery = filterSafeQueryParams(site, query)
            if (safeQuery.isNullOrEmpty()) {
                "https://$safeHost$safePath"
            } else {
                "https://$safeHost$safePath?$safeQuery"
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun filterSafeQueryParams(site: StoreSite, rawQuery: String?): String? {
        if (rawQuery.isNullOrBlank()) return null
        val allowedKeys = when (site) {
            StoreSite.FLIPKART -> setOf("pid", "lid", "marketplace", "q")
            StoreSite.AMAZON -> setOf("k", "th", "psc")
            StoreSite.RELIANCE_DIGITAL -> setOf("q")
            StoreSite.CROMA -> setOf("q")
            StoreSite.AJIO -> setOf("text")
            StoreSite.MEESHO -> setOf("q")
            else -> emptySet()
        }
        if (allowedKeys.isEmpty()) return null
        val kept = rawQuery.split("&").filter { pair ->
            val key = pair.substringBefore("=").lowercase(Locale.ROOT)
            key in allowedKeys
        }
        return kept.joinToString("&").ifEmpty { null }
    }

    fun parsePriceInr(rawPrice: String): Int? {
        val cleaned = rawPrice
            .replace("₹", "")
            .replace("Rs.", "", ignoreCase = true)
            .replace("Rs", "", ignoreCase = true)
            .replace("INR", "", ignoreCase = true)
            .replace(",", "")
            .trim()

        val match = Regex("([0-9]{2,7})(?:\\.[0-9]{1,2})?").find(cleaned) ?: return null
        val value = match.groupValues[1].toIntOrNull() ?: return null
        return if (value in 49..999999) value else null
    }
}
