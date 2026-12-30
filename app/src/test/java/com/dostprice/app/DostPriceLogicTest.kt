package com.dostprice.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DostPriceLogicTest {

    @Test
    fun multiSourceWebAnswerer_stripsHinglishFillersProperly() {
        assertEquals("Jhunjhunu", MultiSourceWebAnswerer.cleanHinglishForLookup("Jhunjhunu kha h bhai"))
        assertEquals("Jaipur state", MultiSourceWebAnswerer.cleanHinglishForLookup("Jaipur kis state me padta h"))
        assertEquals("Taj Mahal", MultiSourceWebAnswerer.cleanHinglishForLookup("Taj Mahal kahan hai batao?"))
    }

    @Test
    fun answerSynthesizer_returnsDirectExactSnippetWithoutMixing() {
        val raw = "Narendra Modi[1] is an Indian politician serving as the prime minister of India since 26 May 2014.[2] He is a member of Parliament."
        val direct = AnswerSynthesizer.formatDirectAnswer("Wikipedia", raw)
        assertNotNull(direct)
        assertEquals(
            "Narendra Modi is an Indian politician serving as the prime minister of India since 26 May 2014. He is a member of Parliament.",
            direct!!.answerText
        )
        assertFalse(direct.answerText.contains("[1]"))
        assertEquals(listOf("Wikipedia"), direct.matchedSources)
    }

    @Test
    fun dostResponder_singlePurposeStatusAndDisclaimer() {
        assertEquals("Checking...", DostResponder.webSearchingReply())
        assertEquals("", DostResponder.webAnswerHeader())
        assertEquals(
            "Seedhi internet se aayi jankari — ek baar khud bhi check zaroor kar lein.",
            DostResponder.aiDisclaimer()
        )
        assertEquals(
            "Koi result nahi mila. Thoda alag naam try karein.",
            DostResponder.noResultsReply()
        )
        val answer = SynthesizedAnswer("Jaipur is the capital of Rajasthan.", listOf("Wikipedia"))
        val shared = DostResponder.formatShareAnswerText("Jaipur", answer)
        assertTrue(shared.contains("Source: Wikipedia"))
        assertTrue(shared.contains("Checked via AskAnything"))
    }

    @Test
    fun hashtagFeatureChips_allTwelvePresent() {
        assertEquals(12, HashtagFeature.entries.size)
        assertTrue(HashtagFeature.ASK_ANYTHING.focusInputOnly)
        assertEquals("today top news India", HashtagFeature.TODAY_NEWS.promptQuery)
        assertEquals("live cricket score today", HashtagFeature.LIVE_CRICKET.promptQuery)
    }

    @Test
    fun queryParser_enforcesOfficialDomainsOnlyForSavedLinks() {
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
}
