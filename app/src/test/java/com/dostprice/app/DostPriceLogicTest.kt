package com.dostprice.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

class DostPriceLogicTest {

    @Test
    fun queryParser_dualModeRouterClassifiesCorrectly() {
        assertEquals(QueryMode.SMALL_TALK, QueryParser.parse("Oye bhai, kya haal chal?").mode)
        assertEquals(QueryMode.SMALL_TALK, QueryParser.parse("shukriya bhai!").mode)
        assertEquals(QueryMode.SHOPPING, QueryParser.parse("iPhone 18 Pro ka rate").mode)
        assertEquals(QueryMode.SHOPPING, QueryParser.parse("Puma shoes under 3000").mode)
        assertEquals(QueryMode.SHOPPING, QueryParser.parse("https://www.amazon.in/dp/B0CHX1W1S3").mode)
        assertEquals(QueryMode.WEB_QUESTION, QueryParser.parse("India ka PM kaun hai?").mode)
        assertEquals(QueryMode.WEB_QUESTION, QueryParser.parse("What is the capital of Japan?").mode)
        assertEquals(QueryMode.WEB_QUESTION, QueryParser.parse("ISRO founder history").mode)
    }

    @Test
    fun answerSynthesizer_prefersMultiSourceConsensusAndStripsCitations() {
        val snippets = listOf(
            WebSourceSnippet(
                "Wikipedia",
                "Narendra Modi[1] is an Indian politician serving as the Prime Minister of India since 26 May 2014.[2] He is a member of Parliament."
            ),
            WebSourceSnippet(
                "DuckDuckGo",
                "Narendra Modi is the current Prime Minister of India, in office since May 2014."
            ),
            WebSourceSnippet(
                "Bing",
                "Random unrelated banner text about cookies and login here."
            )
        )
        val synthesized = AnswerSynthesizer.synthesize("India ka PM kaun hai?", snippets)
        assertNotNull(synthesized)
        assertTrue(synthesized!!.answerText.contains("Narendra Modi"))
        assertTrue(synthesized.answerText.contains("Prime Minister"))
        assertFalse(synthesized.answerText.contains("[1]"))
        assertTrue(synthesized.consensusCount >= 2)
        assertTrue(synthesized.matchedSources.contains("Wikipedia"))
        assertTrue(synthesized.matchedSources.contains("DuckDuckGo"))
    }

    @Test
    fun queryParser_stripsHinglishFillersAndDetectsCategory() {
        val elec = QueryParser.parse("Bhai iPhone 18 Pro kitne ka chal raha hai?")
        assertEquals(ProductCategory.ELECTRONICS, elec.category)
        assertTrue(elec.cleanedQuery.contains("iPhone 18 Pro"))
        assertEquals(5, elec.targetSites.size)

        val fashion = QueryParser.parse("Puma white sneakers under 3000 me kuch h kya")
        assertEquals(ProductCategory.FASHION, fashion.category)
        assertEquals(3000, fashion.maxBudgetInr)
        assertTrue(fashion.targetSites.contains(StoreSite.MYNTRA))
        assertTrue(fashion.targetSites.contains(StoreSite.AJIO))
        assertTrue(fashion.targetSites.contains(StoreSite.MEESHO))
    }

    @Test
    fun queryParser_relevanceFilterSkipsAccessoriesUnlessRequested() {
        assertFalse(QueryParser.isRelevantProduct("Silicone Back Cover for iPhone 15", "iPhone 15"))
        assertFalse(QueryParser.isRelevantProduct("Tempered Glass Screen Protector iPhone 15", "iPhone 15"))
        assertTrue(QueryParser.isRelevantProduct("Apple iPhone 15 (128 GB) - Black", "iPhone 15"))
        assertTrue(QueryParser.isRelevantProduct("Silicone Back Cover for iPhone 15", "iPhone 15 back cover"))
    }

    @Test
    fun queryParser_enforcesOfficialDomainsOnly() {
        val validAmazon = QueryParser.sanitizeOfficialUrl("https://www.amazon.in/dp/B0CHX1W1S3?tag=spam-21&ref=xyz")
        assertEquals("https://www.amazon.in/dp/B0CHX1W1S3", validAmazon)

        val validFlipkart = QueryParser.sanitizeOfficialUrl("http://www.flipkart.com/samsung-s24/p/itm123?pid=MOB123&affid=evil")
        assertEquals("https://www.flipkart.com/samsung-s24/p/itm123?pid=MOB123", validFlipkart)

        assertNull(QueryParser.sanitizeOfficialUrl("https://evil-cloaker.com/redirect?url=https://amazon.in"))
        assertNull(QueryParser.sanitizeOfficialUrl("https://www.amazon.in/s?redirect=https://phishing.site"))
        assertNull(QueryParser.sanitizeOfficialUrl("javascript:alert(1)"))
    }

    @Test
    fun queryParser_parsesIndianCurrencyPrices() {
        assertEquals(114999, QueryParser.parsePriceInr("₹1,14,999"))
        assertEquals(2399, QueryParser.parsePriceInr("Rs. 2,399.00"))
        assertNull(QueryParser.parsePriceInr("Out of stock"))
    }

    @Test
    fun reviewExtractor_computesVerdictsAndFakeReviewAlert() {
        val mustBuy = ReviewExtractor.buildReview("4.4 out of 5 stars", "12,400 reviews", "Great value for money and solid battery backup")
        assertEquals(ReviewVerdict.MUST_BUY, mustBuy!!.verdict)
        assertTrue(mustBuy.fakeReviewWarning.isEmpty())

        val suspicious = ReviewExtractor.buildReview("4.8", "12 reviews", "Good quality")
        assertTrue(suspicious!!.fakeReviewWarning.contains("12 logo"))

        val avoid = ReviewExtractor.buildReview("3.2", "420 reviews", "Phone heats up badly and poor build")
        assertEquals(ReviewVerdict.AVOID, avoid!!.verdict)
    }

    @Test
    fun productAdvisor_extractsReturnPolicyBankOffersAndSaleSeason() {
        val nonReturn = ProductAdvisor.extractReturnPolicyInfo("Item is Non-returnable | Flipkart Assured")
        assertTrue(nonReturn.isNonReturnable)
        assertTrue(nonReturn.trustBadges.contains("Assured"))

        val offer = ProductAdvisor.extractBankOfferHint("Special Deal: HDFC Bank ₹1,500 off on Credit Cards")
        assertTrue(offer.contains("HDFC"))

        val diwali = Calendar.getInstance().apply { set(2026, Calendar.OCTOBER, 20) }
        assertTrue(ProductAdvisor.getSaleSeasonHint(diwali).contains("Diwali"))
    }

    @Test
    fun dostResponder_askAnythingBrandingAndDisclaimer() {
        assertTrue(DostResponder.welcomeMessage().contains("Kuch bhi puch le"))
        assertTrue(DostResponder.aiDisclaimer().contains("AI se galti ho sakti hai"))
        val p1 = ProductResult(StoreSite.FLIPKART, "Mi TV", 21899, "₹21,899", "https://www.flipkart.com/p/1", isLowest = true)
        val share = DostResponder.formatShareDealText("Mi TV", listOf(p1))
        assertTrue(share.contains("Checked via AskAnything"))
    }

    @Test
    fun hashtagFeatureChips_allTwelveConfiguredWithExpectedModes() {
        assertEquals(12, HashtagFeature.entries.size)
        assertEquals(QueryMode.SHOPPING, HashtagFeature.PRICE_TRACKER.forcedMode)
        assertEquals(QueryMode.SHOPPING, HashtagFeature.SASTA_OFFER.forcedMode)
        assertEquals(QueryMode.WEB_QUESTION, HashtagFeature.TODAY_NEWS.forcedMode)
        assertEquals(QueryMode.WEB_QUESTION, HashtagFeature.LIVE_CRICKET.forcedMode)
        assertEquals(QueryMode.WEB_QUESTION, HashtagFeature.TECH_UPDATES.forcedMode)
        assertTrue(HashtagFeature.ASK_ANYTHING.focusInputOnly)
    }
}
