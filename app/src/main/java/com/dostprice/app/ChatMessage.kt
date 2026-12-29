package com.dostprice.app

import java.net.URLEncoder
import java.nio.charset.StandardCharsets

/**
 * Supported official Indian shopping domains.
 * All outbound links are validated strictly against these hosts.
 */
enum class StoreSite(
    val displayName: String,
    val badgeText: String,
    val badgeBgColorHex: String,
    val badgeTextColorHex: String,
    val officialDomain: String,
    private val searchUrlTemplate: String
) {
    AMAZON(
        displayName = "Amazon",
        badgeText = "a",
        badgeBgColorHex = "#FFFFFF",
        badgeTextColorHex = "#111111",
        officialDomain = "amazon.in",
        searchUrlTemplate = "https://www.amazon.in/s?k=%s"
    ),
    FLIPKART(
        displayName = "Flipkart",
        badgeText = "f",
        badgeBgColorHex = "#FFE500",
        badgeTextColorHex = "#1D4ED8",
        officialDomain = "flipkart.com",
        searchUrlTemplate = "https://www.flipkart.com/search?q=%s"
    ),
    CROMA(
        displayName = "Croma",
        badgeText = "C",
        badgeBgColorHex = "#00A89E",
        badgeTextColorHex = "#FFFFFF",
        officialDomain = "croma.com",
        searchUrlTemplate = "https://www.croma.com/searchB?q=%s"
    ),
    RELIANCE_DIGITAL(
        displayName = "Reliance Digital",
        badgeText = "RD",
        badgeBgColorHex = "#E42529",
        badgeTextColorHex = "#FFFFFF",
        officialDomain = "reliancedigital.in",
        searchUrlTemplate = "https://www.reliancedigital.in/search?q=%s"
    ),
    VIJAY_SALES(
        displayName = "Vijay Sales",
        badgeText = "VS",
        badgeBgColorHex = "#14181F",
        badgeTextColorHex = "#FFFFFF",
        officialDomain = "vijaysales.com",
        searchUrlTemplate = "https://www.vijaysales.com/search/%s"
    ),
    MYNTRA(
        displayName = "Myntra",
        badgeText = "M",
        badgeBgColorHex = "#FF3F6C",
        badgeTextColorHex = "#FFFFFF",
        officialDomain = "myntra.com",
        searchUrlTemplate = "https://www.myntra.com/%s"
    ),
    AJIO(
        displayName = "Ajio",
        badgeText = "A",
        badgeBgColorHex = "#2C4152",
        badgeTextColorHex = "#FFFFFF",
        officialDomain = "ajio.com",
        searchUrlTemplate = "https://www.ajio.com/search/?text=%s"
    ),
    MEESHO(
        displayName = "Meesho",
        badgeText = "Me",
        badgeBgColorHex = "#9F2089",
        badgeTextColorHex = "#FFFFFF",
        officialDomain = "meesho.com",
        searchUrlTemplate = "https://www.meesho.com/search?q=%s"
    );

    fun buildSearchUrl(query: String): String {
        val clean = query.trim()
        return if (this == MYNTRA) {
            val slug = clean.lowercase()
                .replace(Regex("[^a-z0-9\\s-]"), " ")
                .trim()
                .replace(Regex("\\s+"), "-")
            searchUrlTemplate.format(slug.ifEmpty { "shoes" })
        } else {
            val encoded = URLEncoder.encode(clean, StandardCharsets.UTF_8.name())
            searchUrlTemplate.format(encoded)
        }
    }

    companion object {
        fun fromHost(host: String): StoreSite? {
            val normalized = host.lowercase().removePrefix("www.").removePrefix("m.")
            return entries.firstOrNull { site ->
                normalized == site.officialDomain || normalized.endsWith(".${site.officialDomain}")
            }
        }
    }
}

enum class ProductCategory {
    FASHION,
    ELECTRONICS
}

enum class ReviewVerdict(val badgeLabel: String, val englishLabel: String) {
    MUST_BUY("Le Le Bhai! (Must Buy)", "Must Buy \uD83D\uDD25"),
    DECENT("Theek-Thaak Hai", "Decent Option \u26A0\uFE0F"),
    AVOID("Mat Le Bhai! (Avoid)", "Avoid \u274C"),
    UNKNOWN("", "")
}

/**
 * The 12 clickable Hashtag feature chips displayed in the AskAnything Welcome Card.
 */
enum class HashtagFeature(
    val label: String,
    val promptQuery: String,
    val forcedMode: QueryMode?,
    val isGreenAccent: Boolean,
    val focusInputOnly: Boolean = false
) {
    PRICE_TRACKER("#PriceTracker", "Best smartphone deals price check", QueryMode.SHOPPING, isGreenAccent = true),
    TODAY_NEWS("#TodayNews", "today top news India", QueryMode.WEB_QUESTION, isGreenAccent = false),
    TRENDING_MOVIE("#TrendingMovie", "trending movies in India right now", QueryMode.WEB_QUESTION, isGreenAccent = false),
    LIVE_CRICKET("#LiveCricket", "live cricket score today", QueryMode.WEB_QUESTION, isGreenAccent = false),
    WEATHER_NOW("#WeatherNow", "weather today Jaipur India", QueryMode.WEB_QUESTION, isGreenAccent = false),
    GOLD_SILVER_RATE("#GoldSilverRate", "gold silver rate today India", QueryMode.WEB_QUESTION, isGreenAccent = false),
    PETROL_DIESEL("#PetrolDiesel", "petrol diesel price today India", QueryMode.WEB_QUESTION, isGreenAccent = false),
    SASTA_OFFER("#SastaOffer", "best discount electronics under 2000", QueryMode.SHOPPING, isGreenAccent = true),
    TECH_UPDATES("#TechUpdates", "latest smartphone launch India 2026", QueryMode.WEB_QUESTION, isGreenAccent = false),
    GOVT_JOBS("#GovtJobs", "latest government jobs vacancy India", QueryMode.WEB_QUESTION, isGreenAccent = false),
    STOCK_CRYPTO("#StockCrypto", "Nifty Sensex live today", QueryMode.WEB_QUESTION, isGreenAccent = false),
    ASK_ANYTHING("#AskAnything", "", null, isGreenAccent = true, focusInputOnly = true)
}

data class ProductReview(
    val rating: Double?,
    val ratingText: String,
    val reviewCount: String,
    val reviewCountNumeric: Int? = null,
    val pros: List<String>,
    val cons: List<String>,
    val verdict: ReviewVerdict,
    val verdictSummary: String,
    val fakeReviewWarning: String = ""
)

data class ProductResult(
    val site: StoreSite,
    val title: String,
    val priceInr: Int,
    val priceFormatted: String,
    val productUrl: String,
    val deliveryHint: String = "",
    val review: ProductReview? = null,
    val bankOfferHint: String = "",
    val returnPolicyLabel: String = "",
    val isNonReturnable: Boolean = false,
    val trustBadges: List<String> = emptyList(),
    val cheaperVariantHint: String = "",
    val isLowest: Boolean = false
)

sealed class ChatMessage {
    abstract val id: Long

    data class DateHeader(
        override val id: Long,
        val label: String
    ) : ChatMessage()

    data class WelcomeCard(
        override val id: Long,
        val text: String,
        val timestamp: String
    ) : ChatMessage()

    data class QuickChips(
        override val id: Long
    ) : ChatMessage()

    data class UserText(
        override val id: Long,
        val text: String,
        val timestamp: String,
        val isVoice: Boolean = false,
        val sharedTitle: String? = null,
        val sharedSiteName: String? = null,
        val sharedUrl: String? = null
    ) : ChatMessage()

    data class DostText(
        override val id: Long,
        val text: String,
        val timestamp: String
    ) : ChatMessage()

    data class DostSearching(
        override val id: Long,
        val text: String,
        val totalSites: Int,
        val completedSites: Int,
        val showMiniGame: Boolean,
        val progressUnit: String = "sites",
        val resultsReady: Boolean = false,
        val readyBannerText: String = "",
        val timestamp: String
    ) : ChatMessage()

    data class DostResults(
        override val id: Long,
        val summaryText: String,
        val advisorNote: String,
        val queryTitle: String,
        val results: List<ProductResult>,
        val failedSiteNote: String,
        val shareText: String,
        val timestamp: String
    ) : ChatMessage()

    data class DostWebAnswer(
        override val id: Long,
        val headerText: String,
        val answerText: String,
        val checkedSourcesText: String,
        val failedNote: String,
        val disclaimerText: String,
        val shareText: String,
        val timestamp: String
    ) : ChatMessage()
}
