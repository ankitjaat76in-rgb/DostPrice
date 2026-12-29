package com.dostprice.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DostPriceLogicTest {

    @Test
    fun queryParser_stripsHinglishFillersAndDetectsCategory() {
        val elec = QueryParser.parse("Bhai iPhone 18 Pro kitne ka chal raha hai?")
        assertEquals(ProductCategory.ELECTRONICS, elec.category)
        assertTrue(elec.cleanedQuery.contains("iPhone 18 Pro"))
        assertEquals(5, elec.targetSites.size)
        assertTrue(elec.targetSites.contains(StoreSite.CROMA))
        assertTrue(elec.targetSites.contains(StoreSite.VIJAY_SALES))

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
        assertEquals(21899, QueryParser.parsePriceInr("21,899"))
        assertNull(QueryParser.parsePriceInr("Out of stock"))
    }

    @Test
    fun reviewExtractor_computesAccurateVerdicts() {
        val mustBuy = ReviewExtractor.buildReview("4.4 out of 5 stars", "12,500+ reviews", "Great value for money and solid battery backup")
        assertNotNull(mustBuy)
        assertEquals(ReviewVerdict.MUST_BUY, mustBuy!!.verdict)
        assertEquals("4.4★", mustBuy.ratingText)
        assertTrue(mustBuy.pros.contains("Value for money"))

        val decent = ReviewExtractor.buildReview("4.0", "850 ratings", "Good build")
        assertNotNull(decent)
        assertEquals(ReviewVerdict.DECENT, decent!!.verdict)

        val avoid = ReviewExtractor.buildReview("3.2", "420 reviews", "Phone heats up badly and poor build")
        assertNotNull(avoid)
        assertEquals(ReviewVerdict.AVOID, avoid!!.verdict)
        assertTrue(avoid.cons.contains("Heats up"))
    }

    @Test
    fun dostResponder_handlesSmallTalkWithoutSearch() {
        assertNotNull(DostResponder.detectSmallTalkReply("Oye bhai, kya haal chal?"))
        assertNotNull(DostResponder.detectSmallTalkReply("shukriya bhai!"))
        assertNotNull(DostResponder.detectSmallTalkReply("ok"))
        assertNull(DostResponder.detectSmallTalkReply("Nike Air Force 1 check kr"))
        assertNull(DostResponder.detectSmallTalkReply("https://www.amazon.in/dp/B0CHX1W1S3"))
    }

    @Test
    fun dostResponder_formatsSmallPriceDiffAndSavings() {
        val p1 = ProductResult(StoreSite.FLIPKART, "Mi TV", 21899, "₹21,899", "https://www.flipkart.com/p/1", isLowest = true)
        val p2 = ProductResult(StoreSite.AMAZON, "Mi TV", 21950, "₹21,950", "https://www.amazon.in/dp/1")
        val smallDiff = DostResponder.resultsSummary(listOf(p1, p2), "Mi TV")
        assertTrue(smallDiff.contains("lagbhag same hi rate"))

        val p3 = ProductResult(StoreSite.CROMA, "Mi TV", 23499, "₹23,499", "https://www.croma.com/p/1")
        val bigDiff = DostResponder.resultsSummary(listOf(p1, p3), "Mi TV")
        assertTrue(bigDiff.contains("Flipkart"))
    }
}
