package com.dostprice.app

import android.annotation.SuppressLint
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.view.ViewGroup
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.Locale
import java.util.concurrent.Executors

/**
 * Single-purpose direct internet lookup engine (zero smart routing, zero guessing, zero rewriting):
 *   Step 1: Wikipedia REST API (/api/rest_v1/page/summary/<encoded_query>) -> exact extract
 *   Step 2: DuckDuckGo Instant Answer JSON API -> exact AbstractText or first RelatedTopics text
 *   Step 3: Single hidden WebView fallback loading https://html.duckduckgo.com/html/?q=<encoded_query>
 *           and returning the exact top .result__snippet text.
 */
class MultiSourceWebAnswerer(
    context: Context,
    private val container: FrameLayout
) {

    enum class WebSource(val displayName: String) {
        WIKIPEDIA("Wikipedia"),
        DUCKDUCKGO("DuckDuckGo")
    }

    interface AnswerCallback {
        fun onComplete(answer: SynthesizedAnswer?)
    }

    private val appContext = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())
    private val executor = Executors.newSingleThreadExecutor()
    private var fallbackWebView: WebView? = null
    private val activeTimeouts = mutableListOf<Runnable>()

    @Volatile
    private var activeSessionId = 0

    companion object {
        private const val API_CONNECT_TIMEOUT_MS = 6_000
        private const val API_READ_TIMEOUT_MS = 6_000
        private const val WEBVIEW_TIMEOUT_MS = 10_000L
        private const val RETRY_DELAY_MS = 900L
        private const val MAX_ATTEMPTS = 3
        private const val API_USER_AGENT = "AskAnythingAndroid/1.0 (DirectLookup)"
        private const val MOBILE_CHROME_UA =
            "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Chrome/128.0.0.0 Mobile Safari/537.36"

        private val HINGLISH_FILLERS = setOf(
            "bhai", "yaar", "bro", "kha", "kaha", "kahan", "h", "hai", "hain",
            "kis", "me", "mein", "padta", "padti", "padte", "bata", "batao"
        )

        /**
         * Strips Hinglish filler words before querying so:
         * - "Jhunjhunu kha h bhai" -> "Jhunjhunu"
         * - "Jaipur kis state me padta h" -> "Jaipur state"
         */
        fun cleanHinglishForLookup(rawQuery: String): String {
            val trimmed = rawQuery.trim()
                .replace(Regex("[?!.,;:]+"), " ")
                .replace(Regex("\\s+"), " ")
                .trim()
            if (trimmed.isEmpty()) return ""

            val kept = trimmed.split(" ").filter { token ->
                val lower = token.lowercase(Locale.ROOT)
                lower.isNotEmpty() && lower !in HINGLISH_FILLERS
            }
            return kept.joinToString(" ").trim().ifEmpty { trimmed }
        }
    }

    fun cancelAll() {
        activeSessionId++
        activeTimeouts.forEach { mainHandler.removeCallbacks(it) }
        activeTimeouts.clear()
        try {
            fallbackWebView?.stopLoading()
            fallbackWebView?.loadUrl("about:blank")
        } catch (_: Exception) {
        }
    }

    fun destroy() {
        cancelAll()
        executor.shutdownNow()
        try {
            fallbackWebView?.let { wv ->
                container.removeView(wv)
                wv.destroy()
            }
        } catch (_: Exception) {
        }
        fallbackWebView = null
    }

    fun fetchAnswer(query: String, callback: AnswerCallback) {
        cancelAll()
        val sessionId = activeSessionId
        val cleanQuery = cleanHinglishForLookup(query)
        if (cleanQuery.isEmpty()) {
            callback.onComplete(null)
            return
        }

        executor.execute {
            // Step 1: Wikipedia REST Summary API (exact extract text)
            val wikiAnswer = tryFetchWikipediaSummary(cleanQuery)
            if (sessionId != activeSessionId) return@execute
            if (wikiAnswer != null) {
                mainHandler.post {
                    if (sessionId == activeSessionId) callback.onComplete(wikiAnswer)
                }
                return@execute
            }

            // Step 2: DuckDuckGo Instant Answer JSON API (exact AbstractText or first RelatedTopics text)
            val ddgAnswer = tryFetchDuckDuckGoApi(cleanQuery)
            if (sessionId != activeSessionId) return@execute
            if (ddgAnswer != null) {
                mainHandler.post {
                    if (sessionId == activeSessionId) callback.onComplete(ddgAnswer)
                }
                return@execute
            }

            // Step 3: Single hidden WebView fallback on DuckDuckGo HTML (.result__snippet)
            mainHandler.post {
                if (sessionId != activeSessionId) return@post
                fetchViaSingleDuckDuckGoWebView(cleanQuery, sessionId, callback)
            }
        }
    }

    private fun tryFetchWikipediaSummary(query: String): SynthesizedAnswer? {
        val directSlug = URLEncoder.encode(query.replace(" ", "_"), StandardCharsets.UTF_8.name())
            .replace("+", "%20")
        parseWikipediaSummaryUrl("https://en.wikipedia.org/api/rest_v1/page/summary/$directSlug")
            ?.let { return it }

        val encodedSearch = URLEncoder.encode(query, StandardCharsets.UTF_8.name())
        val opensearchJson = httpGet(
            "https://en.wikipedia.org/w/api.php?action=opensearch&search=$encodedSearch&limit=1&namespace=0&format=json"
        ) ?: return null

        val openTitle = try {
            val arr = JSONArray(opensearchJson)
            arr.optJSONArray(1)?.optString(0)?.trim().orEmpty()
        } catch (_: Exception) {
            ""
        }

        if (openTitle.isNotEmpty()) {
            val resolvedSlug = URLEncoder.encode(openTitle.replace(" ", "_"), StandardCharsets.UTF_8.name())
                .replace("+", "%20")
            parseWikipediaSummaryUrl("https://en.wikipedia.org/api/rest_v1/page/summary/$resolvedSlug")
                ?.let { return it }
        }

        val firstWord = query.substringBefore(" ").trim()
        if (firstWord.length >= 3 && firstWord != query) {
            val entitySlug = URLEncoder.encode(firstWord, StandardCharsets.UTF_8.name()).replace("+", "%20")
            return parseWikipediaSummaryUrl("https://en.wikipedia.org/api/rest_v1/page/summary/$entitySlug")
        }
        return null
    }

    private fun parseWikipediaSummaryUrl(url: String): SynthesizedAnswer? {
        val body = httpGet(url) ?: return null
        return try {
            val json = JSONObject(body)
            if (json.optString("type") == "disambiguation") return null
            val extract = json.optString("extract").trim()
            if (extract.length < 15) return null
            AnswerSynthesizer.formatDirectAnswer(WebSource.WIKIPEDIA.displayName, extract)
        } catch (_: Exception) {
            null
        }
    }

    private fun tryFetchDuckDuckGoApi(query: String): SynthesizedAnswer? {
        val encoded = URLEncoder.encode(query, StandardCharsets.UTF_8.name())
        val body = httpGet("https://api.duckduckgo.com/?q=$encoded&format=json&no_html=1")
            ?: return null

        return try {
            val json = JSONObject(body)
            val abstractText = json.optString("AbstractText").trim()
            if (abstractText.length >= 15) {
                return AnswerSynthesizer.formatDirectAnswer(WebSource.DUCKDUCKGO.displayName, abstractText)
            }

            val related = json.optJSONArray("RelatedTopics") ?: return null
            for (i in 0 until related.length()) {
                val item = related.optJSONObject(i) ?: continue
                val directText = item.optString("Text").trim()
                if (directText.length >= 15) {
                    return AnswerSynthesizer.formatDirectAnswer(WebSource.DUCKDUCKGO.displayName, directText)
                }
                val nested = item.optJSONArray("Topics") ?: continue
                for (j in 0 until nested.length()) {
                    val subText = nested.optJSONObject(j)?.optString("Text").orEmpty().trim()
                    if (subText.length >= 15) {
                        return AnswerSynthesizer.formatDirectAnswer(WebSource.DUCKDUCKGO.displayName, subText)
                    }
                }
            }
            null
        } catch (_: Exception) {
            null
        }
    }

    private fun httpGet(urlString: String): String? {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(urlString).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = API_CONNECT_TIMEOUT_MS
                readTimeout = API_READ_TIMEOUT_MS
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", API_USER_AGENT)
                setRequestProperty("Accept", "application/json")
            }
            if (conn.responseCode !in 200..299) return null
            BufferedReader(InputStreamReader(conn.inputStream, StandardCharsets.UTF_8)).use { it.readText() }
        } catch (_: Exception) {
            null
        } finally {
            conn?.disconnect()
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun ensureFallbackWebView(): WebView {
        val existing = fallbackWebView
        if (existing != null) return existing
        val wv = WebView(appContext).apply {
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = true
                blockNetworkImage = true
                loadsImagesAutomatically = false
                cacheMode = WebSettings.LOAD_DEFAULT
                userAgentString = MOBILE_CHROME_UA
                mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                allowFileAccess = false
                allowContentAccess = false
                setSupportMultipleWindows(false)
                mediaPlaybackRequiresUserGesture = true
            }
        }
        container.addView(wv)
        fallbackWebView = wv
        return wv
    }

    private fun fetchViaSingleDuckDuckGoWebView(
        query: String,
        sessionId: Int,
        callback: AnswerCallback
    ) {
        val encoded = URLEncoder.encode(query, StandardCharsets.UTF_8.name())
        val url = "https://html.duckduckgo.com/html/?q=$encoded"
        val wv = try {
            ensureFallbackWebView()
        } catch (_: Exception) {
            callback.onComplete(null)
            return
        }

        var settled = false
        var attempts = 0

        fun finish(snippet: String?) {
            mainHandler.post {
                if (settled || sessionId != activeSessionId) return@post
                settled = true
                activeTimeouts.forEach { mainHandler.removeCallbacks(it) }
                activeTimeouts.clear()
                try {
                    wv.stopLoading()
                    wv.loadUrl("about:blank")
                } catch (_: Exception) {
                }
                val answer = snippet?.let {
                    AnswerSynthesizer.formatDirectAnswer(WebSource.DUCKDUCKGO.displayName, it)
                }
                callback.onComplete(answer)
            }
        }

        val timeoutRunnable = Runnable { finish(null) }
        activeTimeouts.add(timeoutRunnable)
        mainHandler.postDelayed(timeoutRunnable, WEBVIEW_TIMEOUT_MS)

        wv.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(
                view: WebView?,
                request: WebResourceRequest?
            ): Boolean {
                val scheme = request?.url?.scheme?.lowercase() ?: return true
                return scheme != "https" && scheme != "http"
            }

            override fun onPageFinished(view: WebView?, finishedUrl: String?) {
                if (settled || sessionId != activeSessionId) return
                if (finishedUrl == null || finishedUrl == "about:blank") return
                scheduleExtract(view)
            }

            private fun scheduleExtract(view: WebView?) {
                if (settled || sessionId != activeSessionId || view == null) return
                attempts++
                val delay = if (attempts == 1) 700L else RETRY_DELAY_MS
                val task = Runnable {
                    if (settled || sessionId != activeSessionId) return@Runnable
                    view.evaluateJavascript(buildDuckDuckGoSnippetJs()) { raw ->
                        if (settled || sessionId != activeSessionId) return@evaluateJavascript
                        val extracted = unquoteJsString(raw)
                        if (extracted.length >= 20) {
                            finish(extracted)
                        } else if (attempts < MAX_ATTEMPTS) {
                            scheduleExtract(view)
                        } else {
                            finish(null)
                        }
                    }
                }
                activeTimeouts.add(task)
                mainHandler.postDelayed(task, delay)
            }

            override fun onReceivedError(
                view: WebView?,
                request: WebResourceRequest?,
                error: WebResourceError?
            ) {
                if (request?.isForMainFrame == true) {
                    finish(null)
                }
            }
        }

        wv.loadUrl(url)
    }

    private fun unquoteJsString(raw: String?): String {
        if (raw.isNullOrBlank() || raw == "null") return ""
        return try {
            JSONArray("[$raw]").optString(0).trim()
        } catch (_: Exception) {
            ""
        }
    }

    private fun buildDuckDuckGoSnippetJs(): String {
        return """
            (function() {
              try {
                var el = document.querySelector('.result__snippet');
                if (!el) return '';
                var clone = el.cloneNode(true);
                clone.querySelectorAll('sup, script, style').forEach(function(n) { n.remove(); });
                return (clone.innerText || clone.textContent || '').replace(/\s+/g, ' ').trim().slice(0, 500);
              } catch (e) {
                return '';
              }
            })();
        """.trimIndent()
    }
}
