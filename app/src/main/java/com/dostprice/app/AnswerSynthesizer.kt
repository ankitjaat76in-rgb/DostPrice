package com.dostprice.app

data class WebSourceSnippet(
    val sourceName: String,
    val snippet: String,
    val sourceUrl: String = ""
)

data class SynthesizedAnswer(
    val answerText: String,
    val matchedSources: List<String>,
    val consensusCount: Int = 1
)

/**
 * Direct pass-through formatter — NO AI guessing, NO rewriting, and NO sentence mixing.
 * Strips HTML tags/citations and returns the first 2–3 clean lines exactly as fetched.
 */
object AnswerSynthesizer {

    private val CITATION_REGEX = Regex("\\[[0-9a-zA-Z\\s,.-]{1,18}]")
    private val HTML_TAG_REGEX = Regex("<[^>]+>")

    fun formatDirectAnswer(
        sourceName: String,
        rawText: String
    ): SynthesizedAnswer? {
        val cleaned = cleanText(rawText)
        if (cleaned.length < 15) return null

        val concise = takeFirstLinesOrSentences(cleaned, maxSentences = 3, maxChars = 420)
        if (concise.isBlank()) return null

        return SynthesizedAnswer(
            answerText = concise,
            matchedSources = listOf(sourceName),
            consensusCount = 1
        )
    }

    /**
     * Kept for callers passing a list of snippets: returns the first valid direct snippet
     * without blending or rephrasing text across sources.
     */
    fun synthesize(query: String, snippets: List<WebSourceSnippet>): SynthesizedAnswer? {
        for (src in snippets) {
            val formatted = formatDirectAnswer(src.sourceName, src.snippet)
            if (formatted != null) return formatted
        }
        return null
    }

    fun cleanText(raw: String): String {
        return raw
            .replace(HTML_TAG_REGEX, " ")
            .replace(CITATION_REGEX, "")
            .replace("&nbsp;", " ")
            .replace("&amp;", "&")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace(Regex("https?://\\S+"), "")
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    private fun takeFirstLinesOrSentences(
        text: String,
        maxSentences: Int,
        maxChars: Int
    ): String {
        val sentences = text
            .split(Regex("(?<=[.!?।])\\s+"))
            .map { it.trim() }
            .filter { it.isNotEmpty() }

        if (sentences.isEmpty()) return text.take(maxChars).trim()

        val sb = StringBuilder()
        var count = 0
        for (s in sentences) {
            if (count >= maxSentences) break
            if (sb.isNotEmpty() && sb.length + s.length + 1 > maxChars) break
            if (sb.isNotEmpty()) sb.append(' ')
            sb.append(s)
            count++
        }
        return sb.toString().ifBlank { sentences.first().take(maxChars) }.trim()
    }
}
