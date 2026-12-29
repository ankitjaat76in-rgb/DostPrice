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
import java.util.concurrent.Executors

/**
 * Direct-source web answerer — zero AI guessing, zero sentence mixing:
 * - Priority 1: Wikipedia direct REST summary JSON API (pure text, zero HTML/ads)
 * - Priority 2: DuckDuckGo Instant Answer JSON API (AbstractText / first RelatedTopics text)
 * - Priority 3: Hidden WebView fallback reading top .result__snippet from DuckDuckGo HTML or Bing mobile
 */
class MultiSourceWebAnswerer(
    context: Context,
    private val container: FrameLayout
) {

    enum class WebSource(val displayName: String) {
        WIKIPEDIA("Wikipedia"),
        DUCKDUCKGO("DuckDuckGo"),
        BING("Bing")
    }

    interface AnswerCallback {
        fun onSourceProgress(completedCount: Int, totalCount: Int, source: WebSource)
        fun onComplete(answer: SynthesizedAnswer?, failedSources: List<String>)
    }

    private val appContext = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())
    private val executor = Executors.newSingleThreadExecutor()
    private val fallbackWebViews = mutableListOf<WebView>()
    private val activeTimeouts = mutableListOf<Runnable>()
    @Volatile
    private var activeSessionId = 0

    companion object {
        private const val TOTAL_STAGES = 3
        private const val API_CONNECT_TIMEOUT_MS = 6_000
        private const val API_READ_TIMEOUT_MS = 6_000
        private const val WEBVIEW_TIMEOUT_MS = 10_000L
        private const val RETRY_DELAY_MS = 900L
        private const val MAX_ATTEMPTS = 3
        private const val API_USER_AGENT = "AskAnythingAndroid/1.0 (DirectLookup)"
        private const val MOBILE_CHROME_UA =
            "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Chrome/128.0.0.0 Mobile Safari/537.36"
    }

    fun cancelAll() {
        activeSessionId++
        activeTimeouts.forEach { mainHandler.removeCallbacks(it) }
        activeTimeouts.clear()
        fallbackWebViews.forEach { wv ->
            try {
                wv.stopLoading()
                wv.loadUrl("about:blank")
            } catch (_: Exception) {
            }
        }
    }

    fun destroy() {
        cancelAll()
        executor.shutdownNow()
        fallbackWebViews.forEach { wv ->
            try {
                container.removeView(wv)
                wv.destroy()
            } catch (_: Exception) {
            }
        }
        fallbackWebViews.clear()
    }

    fun fetchAnswer(query: String, callback: AnswerCallback) {
        cancelAll()
        val sessionId = activeSessionId
        val cleanQuery = query.trim().trimEnd('?', '.', '!').trim()
        if (cleanQuery.isEmpty()) {
            callback.onComplete(null, emptyList())
            return
        }

        executor.execute {
            val failed = mutableListOf<String>()

            // Priority 1: Wikipedia direct REST summary API
            val wikiAnswer = tryFetchWikipediaSummary(cleanQuery)
            if (sessionId != activeSessionId) return@execute
            mainHandler.post {
                if (sessionId != activeSessionId) return@post
                callback.onSourceProgress(1, TOTAL_STAGES, WebSource.WIKIPEDIA)
            }
            if (wikiAnswer != null) {
                mainHandler.post {
                    if (sessionId == activeSessionId) {
                        callback.onComplete(wikiAnswer, emptyList())
                    }
                }
                return@execute
            } else {
                failed.add(WebSource.WIKIPEDIA.displayName)
            }

            // Priority 2: DuckDuckGo Instant Answer JSON API
            val ddgAnswer = tryFetchDuckDuckGoApi(cleanQuery)
            if (sessionId != activeSessionId) return@execute
            mainHandler.post {
                if (sessionId != activeSessionId) return@post
                callback.onSourceProgress(2, TOTAL_STAGES, WebSource.DUCKDUCKGO)
            }
            if (ddgAnswer != null) {
                mainHandler.post {
                    if (sessionId == activeSessionId) {
                        callback.onComplete(ddgAnswer, emptyList())
                    }
                }
                return@execute
            } else {
                failed.add(WebSource.DUCKDUCKGO.displayName)
            }

            // Priority 3: Hidden WebView fallback (DuckDuckGo HTML, then Bing mobile)
            mainHandler.post {
                if (sessionId != activeSessionId) return@post
                fetchViaFallbackWebViews(cleanQuery, sessionId, failed, callback)
            }
        }
    }

    private fun tryFetchWikipediaSummary(query: String): SynthesizedAnswer? {
        val directSlug = URLEncoder.encode(query.replace(" ", "_"), StandardCharsets.UTF_8.name())
            .replace("+", "%20")
        parseWikipediaSummaryUrl("https://en.wikipedia.org/api/rest_v1/page/summary/$directSlug")
            ?.let { return it }

        // If direct page slug 404s or is ambiguous, resolve exact article title via Wikipedia OpenSearch
        val encodedSearch = URLEncoder.encode(query, StandardCharsets.UTF_8.name())
        val opensearchJson = httpGet(
            "https://en.wikipedia.org/w/api.php?action=opensearch&search=$encodedSearch&limit=1&namespace=0&format=json"
        ) ?: return null

        return try {
            val arr = JSONArray(opensearchJson)
            val titles = arr.optJSONArray(1) ?: return null
            val firstTitle = titles.optString(0).trim()
            if (firstTitle.isEmpty()) return null
            val resolvedSlug = URLEncoder.encode(firstTitle.replace(" ", "_"), StandardCharsets.UTF_8.name())
                .replace("+", "%20")
            parseWikipediaSummaryUrl("https://en.wikipedia.org/api/rest_v1/page/summary/$resolvedSlug")
        } catch (_: Exception) {
            null
        }
    }

    private fun parseWikipediaSummaryUrl(url: String): SynthesizedAnswer? {
        val body = httpGet(url) ?: return null
        return try {
            val json = JSONObject(body)
            val type = json.optString("type")
            if (type == "disambiguation") return null
            val extract = json.optString("extract").trim()
            if (extract.length < 20) return null
            AnswerSynthesizer.formatDirectAnswer(WebSource.WIKIPEDIA.displayName, extract)
        } catch (_: Exception) {
            null
        }
    }

    private fun tryFetchDuckDuckGoApi(query: String): SynthesizedAnswer? {
        val encoded = URLEncoder.encode(query, StandardCharsets.UTF_8.name())
        val body = httpGet("https://api.duckduckgo.com/?q=$encoded&format=json&no_html=1&skip_disambig=1")
            ?: return null

        return try {
            val json = JSONObject(body)
            val abstractText = json.optString("AbstractText").trim()
            if (abstractText.length >= 20) {
                return AnswerSynthesizer.formatDirectAnswer(WebSource.DUCKDUCKGO.displayName, abstractText)
            }

            val related = json.optJSONArray("RelatedTopics") ?: return null
            for (i in 0 until related.length()) {
                val item = related.optJSONObject(i) ?: continue
                val directText = item.optString("Text").trim()
                if (directText.length >= 20) {
                    return AnswerSynthesizer.formatDirectAnswer(WebSource.DUCKDUCKGO.displayName, directText)
                }
                val nested = item.optJSONArray("Topics") ?: continue
                for (j in 0 until nested.length()) {
                    val subText = nested.optJSONObject(j)?.optString("Text").orEmpty().trim()
                    if (subText.length >= 20) {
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
    private fun ensureFallbackWebViews(count: Int) {
        while (fallbackWebViews.size < count) {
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
            fallbackWebViews.add(wv)
        }
    }

    private fun fetchViaFallbackWebViews(
        query: String,
        sessionId: Int,
        priorFailed: List<String>,
        callback: AnswerCallback
    ) {
        val encoded = URLEncoder.encode(query, StandardCharsets.UTF_8.name())
        val fallbackTargets = listOf(
            WebSource.DUCKDUCKGO to "https://html.duckduckgo.com/html/?q=$encoded",
            WebSource.BING to "https://www.bing.com/search?q=$encoded"
        )

        ensureFallbackWebViews(fallbackTargets.size)

        var resolved = false
        var finishedCount = 0
        val failedSources = priorFailed.toMutableList()

        fun completeFallback(answer: SynthesizedAnswer?) {
            if (resolved || sessionId != activeSessionId) return
            resolved = true
            activeTimeouts.forEach { mainHandler.removeCallbacks(it) }
            activeTimeouts.clear()
            fallbackWebViews.forEach { wv ->
                try {
                    wv.stopLoading()
                    wv.loadUrl("about:blank")
                } catch (_: Exception) {
                }
            }
            callback.onSourceProgress(TOTAL_STAGES, TOTAL_STAGES, WebSource.BING)
            callback.onComplete(answer, if (answer != null) emptyList() else failedSources.distinct())
        }

        fallbackTargets.forEachIndexed { idx, (source, url) ->
            val wv = fallbackWebViews[idx]
            var attempts = 0
            var sourceDone = false

            fun finishSource(snippet: String?) {
                mainHandler.post {
                    if (sourceDone || resolved || sessionId != activeSessionId) return@post
                    sourceDone = true
                    finishedCount++

                    val direct = snippet?.let { AnswerSynthesizer.formatDirectAnswer(source.displayName, it) }
                    if (direct != null) {
                        completeFallback(direct)
                        return@post
                    }

                    if (!failedSources.contains(source.displayName)) {
                        failedSources.add(source.displayName)
                    }
                    if (finishedCount >= fallbackTargets.size) {
                        completeFallback(null)
                    }
                }
            }

            val timeoutRunnable = Runnable { finishSource(null) }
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
                    if (sourceDone || resolved || sessionId != activeSessionId) return
                    if (finishedUrl == null || finishedUrl == "about:blank") return
                    scheduleExtract(view)
                }

                private fun scheduleExtract(view: WebView?) {
                    if (sourceDone || resolved || sessionId != activeSessionId || view == null) return
                    attempts++
                    val delay = if (attempts == 1) 700L else RETRY_DELAY_MS
                    val task = Runnable {
                        if (sourceDone || resolved || sessionId != activeSessionId) return@Runnable
                        view.evaluateJavascript(buildFallbackSnippetJs(source)) { raw ->
                            if (sourceDone || resolved || sessionId != activeSessionId) return@evaluateJavascript
                            val extracted = unquoteJsString(raw)
                            if (extracted.length >= 25) {
                                finishSource(extracted)
                            } else if (attempts < MAX_ATTEMPTS) {
                                scheduleExtract(view)
                            } else {
                                finishSource(null)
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
                        finishSource(null)
                    }
                }
            }

            wv.loadUrl(url)
        }
    }

    private fun unquoteJsString(raw: String?): String {
        if (raw.isNullOrBlank() || raw == "null") return ""
        return try {
            JSONArray("[$raw]").optString(0).trim()
        } catch (_: Exception) {
            ""
        }
    }

    private fun buildFallbackSnippetJs(source: WebSource): String {
        val hint = source.name
        return """
            (function() {
              try {
                function clean(el) {
                  if (!el) return '';
                  var clone = el.cloneNode(true);
                  clone.querySelectorAll('sup, script, style, .reference, nav, header, footer').forEach(function(n) { n.remove(); });
                  return (clone.innerText || clone.textContent || '').replace(/\[[^\]]{1,18}\]/g, '').replace(/\s+/g, ' ').trim();
                }
                if ('$hint' === 'DUCKDUCKGO') {
                  var ddg = document.querySelector('.result__snippet, .zci__result');
                  return clean(ddg).slice(0, 450);
                } else {
                  var bing = document.querySelector('.b_focusTextLarge, .b_focusTextMedium, .rwrl, .b_caption p, .b_algo .b_lineclamp2, .b_algo .b_lineclamp3');
                  return clean(bing).slice(0, 450);
                }
              } catch (e) {
                return '';
              }
            })();
        """.trimIndent()
    }
}
