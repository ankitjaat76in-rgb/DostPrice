package com.dostprice.app

import java.util.Locale

data class WebSourceSnippet(
    val sourceName: String,
    val snippet: String,
    val sourceUrl: String = ""
)

data class SynthesizedAnswer(
    val answerText: String,
    val matchedSources: List<String>,
    val consensusCount: Int
)

/**
 * Cross-checks raw snippets from DuckDuckGo, Wikipedia, Bing, and Brave.
 * Scores sentences by cross-source word/number/proper-noun overlap so facts
 * confirmed by 2+ independent sources rank highest.
 */
object AnswerSynthesizer {

    private val STOP_WORDS = setOf(
        "the", "is", "are", "was", "were", "a", "an", "and", "or", "of", "in",
        "on", "to", "for", "with", "by", "at", "from", "as", "it", "this",
        "that", "be", "has", "have", "had", "not", "but", "which", "who", "what",
        "when", "where", "why", "how", "about", "into", "more", "than", "also",
        "been", "can", "will", "its", "their", "they", "he", "she", "his", "her",
        "ka", "ki", "ke", "hai", "hain", "ko", "se", "me", "mein", "kaun", "kya",
        "aur", "par", "bhi", "tha", "thi", "wikipedia", "search", "results",
        "cookies", "privacy", "sign", "login", "read", "click", "learn"
    )

    private val CITATION_REGEX = Regex("\\[[0-9a-zA-Z\\s,.-]{1,18}]")
    private val HTML_TAG_REGEX = Regex("<[^>]+>")

    fun synthesize(query: String, snippets: List<WebSourceSnippet>): SynthesizedAnswer? {
        val cleanedSources = snippets.mapNotNull { src ->
            val clean = cleanText(src.snippet)
            if (clean.length < 20) null else src.copy(snippet = clean)
        }
        if (cleanedSources.isEmpty()) return null

        val queryTokens = extractKeywords(query)

        data class ScoredSentence(
            val text: String,
            val sourceName: String,
            val keywords: Set<String>,
            val properAndNumbers: Set<String>,
            val sourceOverlapCount: Int,
            val score: Double
        )

        val candidates = mutableListOf<ScoredSentence>()
        val sourceKeywordsMap = cleanedSources.associate { src ->
            src.sourceName to extractKeywords(src.snippet)
        }

        cleanedSources.forEach { src ->
            val sentences = splitIntoSentences(src.snippet)
            sentences.forEach sentenceLoop@{ sentence ->
                if (sentence.length !in 25..280) return@sentenceLoop
                val kws = extractKeywords(sentence)
                if (kws.size < 2) return@sentenceLoop
                val properNums = extractProperNounsAndNumbers(sentence)

                // Count how many OTHER independent sources corroborate this sentence
                var overlapSources = 1
                var crossOverlapScore = 0.0
                sourceKeywordsMap.forEach otherLoop@{ (otherName, otherKws) ->
                    if (otherName == src.sourceName) return@otherLoop
                    val sharedKws = kws.intersect(otherKws).size
                    val sharedProper = properNums.intersect(otherKws).size
                    if (sharedKws >= 2 || sharedProper >= 1) {
                        overlapSources++
                        crossOverlapScore += (sharedKws * 1.5) + (sharedProper * 3.0)
                    }
                }

                val queryMatch = queryTokens.intersect(kws).size * 2.4
                val properBonus = properNums.size * 0.6
                val lengthScore = if (sentence.length in 55..190) 2.5 else 0.5
                val totalScore = crossOverlapScore + queryMatch + properBonus + lengthScore + (overlapSources * 2.0)

                candidates.add(
                    ScoredSentence(
                        text = sentence,
                        sourceName = src.sourceName,
                        keywords = kws,
                        properAndNumbers = properNums,
                        sourceOverlapCount = overlapSources,
                        score = totalScore
                    )
                )
            }
        }

        if (candidates.isEmpty()) {
            val fallback = cleanedSources.first()
            return SynthesizedAnswer(
                answerText = fallback.snippet.take(260),
                matchedSources = cleanedSources.map { it.sourceName }.distinct(),
                consensusCount = 1
            )
        }

        val sorted = candidates.sortedByDescending { it.score }
        val picked = mutableListOf<ScoredSentence>()

        for (cand in sorted) {
            if (picked.size >= 2) break
            val isDuplicate = picked.any { existing ->
                val intersection = existing.keywords.intersect(cand.keywords).size
                val union = existing.keywords.union(cand.keywords).size.coerceAtLeast(1)
                (intersection.toDouble() / union.toDouble()) > 0.55
            }
            if (!isDuplicate) {
                picked.add(cand)
            }
        }

        val answerText = picked.joinToString(" ") { it.text }.trim()
        val matchedSources = cleanedSources.map { it.sourceName }.distinct()
        val maxConsensus = picked.maxOfOrNull { it.sourceOverlapCount } ?: 1

        return SynthesizedAnswer(
            answerText = answerText,
            matchedSources = matchedSources,
            consensusCount = maxConsensus
        )
    }

    fun cleanText(raw: String): String {
        return raw
            .replace(HTML_TAG_REGEX, " ")
            .replace(CITATION_REGEX, "")
            .replace("&nbsp;", " ")
            .replace("&amp;", "&")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace(Regex("https?://\\S+"), "")
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    private fun splitIntoSentences(text: String): List<String> {
        return text
            .split(Regex("(?<=[.!?।])\\s+"))
            .map { it.trim().trimEnd('|', '-', '•') }
            .filter { sentence ->
                val lower = sentence.lowercase(Locale.ROOT)
                sentence.isNotBlank() &&
                    !lower.startsWith("jump to") &&
                    !lower.startsWith("see also") &&
                    !lower.contains("enable javascript") &&
                    !lower.contains("privacy policy")
            }
    }

    private fun extractKeywords(text: String): Set<String> {
        return text.lowercase(Locale.ROOT)
            .split(Regex("[^a-z0-9]+"))
            .filter { it.length >= 2 && it !in STOP_WORDS }
            .toSet()
    }

    private fun extractProperNounsAndNumbers(sentence: String): Set<String> {
        val result = mutableSetOf<String>()
        Regex("\\b[A-Z][a-zA-Z]{2,}\\b").findAll(sentence).forEach {
            val lower = it.value.lowercase(Locale.ROOT)
            if (lower !in STOP_WORDS) result.add(lower)
        }
        Regex("\\b\\d{2,}\\b").findAll(sentence).forEach {
            result.add(it.value)
        }
        return result
    }
}
