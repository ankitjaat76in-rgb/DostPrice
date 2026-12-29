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
import java.net.URLEncoder
import java.nio.charset.StandardCharsets

/**
 * 4-parallel invisible WebViews engine for Mode C (General Web Questions).
 * Queries DuckDuckGo HTML, Wikipedia Mobile, Bing Mobile, and Brave Search simultaneously,
 * strips HTML/citations/ads via evaluateJavascript, and cross-checks via AnswerSynthesizer.
 */
class MultiSourceWebAnswerer(
    context: Context,
    private val container: FrameLayout
) {

    enum class WebSource(
        val displayName: String,
        private val urlTemplate: String
    ) {
        DUCKDUCKGO(
            displayName = "DuckDuckGo",
            urlTemplate = "https://html.duckduckgo.com/html/?q=%s"
        ),
        WIKIPEDIA(
            displayName = "Wikipedia",
            urlTemplate = "https://en.m.wikipedia.org/w/index.php?search=%s"
        ),
        BING(
            displayName = "Bing",
            urlTemplate = "https://www.bing.com/search?q=%s"
        ),
        BRAVE(
            displayName = "Brave",
            urlTemplate = "https://search.brave.com/search?q=%s"
        );

        fun buildUrl(query: String): String {
            val encoded = URLEncoder.encode(query.trim(), StandardCharsets.UTF_8.name())
            return urlTemplate.format(encoded)
        }
    }

    interface AnswerCallback {
        fun onSourceProgress(completedCount: Int, totalCount: Int, source: WebSource)
        fun onComplete(answer: SynthesizedAnswer?, failedSources: List<String>)
    }

    private val appContext = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())
    private val webViews = mutableListOf<WebView>()
    private val activeTimeouts = mutableListOf<Runnable>()
    private var activeSessionId = 0

    companion object {
        private const val SOURCE_TIMEOUT_MS = 10_000L
        private const val RETRY_DELAY_MS = 950L
        private const val MAX_ATTEMPTS = 3
        private const val MOBILE_CHROME_UA =
            "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Chrome/128.0.0.0 Mobile Safari/537.36"
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun ensurePoolSize(needed: Int) {
        while (webViews.size < needed) {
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
            webViews.add(wv)
        }
    }

    fun cancelAll() {
        activeSessionId++
        activeTimeouts.forEach { mainHandler.removeCallbacks(it) }
        activeTimeouts.clear()
        webViews.forEach { wv ->
            try {
                wv.stopLoading()
                wv.loadUrl("about:blank")
            } catch (_: Exception) {
            }
        }
    }

    fun destroy() {
        cancelAll()
        webViews.forEach { wv ->
            try {
                container.removeView(wv)
                wv.destroy()
            } catch (_: Exception) {
            }
        }
        webViews.clear()
    }

    fun fetchAnswer(query: String, callback: AnswerCallback) {
        cancelAll()
        val sessionId = activeSessionId
        val sources = WebSource.entries
        ensurePoolSize(sources.size)

        val collected = mutableListOf<WebSourceSnippet>()
        val failed = mutableListOf<String>()
        val settled = mutableSetOf<WebSource>()

        fun markDone(source: WebSource, snippet: String?, url: String) {
            mainHandler.post {
                if (sessionId != activeSessionId || source in settled) return@post
                settled.add(source)

                val cleaned = snippet?.let { AnswerSynthesizer.cleanText(it) }.orEmpty()
                if (cleaned.length >= 25) {
                    collected.add(WebSourceSnippet(source.displayName, cleaned, url))
                } else {
                    failed.add(source.displayName)
                }

                callback.onSourceProgress(settled.size, sources.size, source)

                if (settled.size >= sources.size) {
                    activeTimeouts.forEach { mainHandler.removeCallbacks(it) }
                    activeTimeouts.clear()
                    val synthesized = AnswerSynthesizer.synthesize(query, collected)
                    callback.onComplete(synthesized, failed.toList())
                }
            }
        }

        sources.forEachIndexed { idx, source ->
            val wv = webViews[idx]
            val targetUrl = source.buildUrl(query)
            var attempts = 0

            val timeoutRunnable = Runnable { markDone(source, null, targetUrl) }
            activeTimeouts.add(timeoutRunnable)
            mainHandler.postDelayed(timeoutRunnable, SOURCE_TIMEOUT_MS)

            wv.webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(
                    view: WebView?,
                    request: WebResourceRequest?
                ): Boolean {
                    val scheme = request?.url?.scheme?.lowercase() ?: return true
                    return scheme != "https" && scheme != "http"
                }

                override fun onPageFinished(view: WebView?, url: String?) {
                    if (sessionId != activeSessionId || source in settled) return
                    if (url == null || url == "about:blank") return
                    scheduleExtract(view, url)
                }

                private fun scheduleExtract(view: WebView?, pageUrl: String) {
                    if (sessionId != activeSessionId || source in settled || view == null) return
                    attempts++
                    val delay = if (attempts == 1) 700L else RETRY_DELAY_MS
                    val task = Runnable {
                        if (sessionId != activeSessionId || source in settled) return@Runnable
                        view.evaluateJavascript(buildExtractionJs(source)) { raw ->
                            if (sessionId != activeSessionId || source in settled) return@evaluateJavascript
                            val extracted = unquoteJsString(raw)
                            if (extracted.length >= 35) {
                                markDone(source, extracted, pageUrl)
                            } else if (attempts < MAX_ATTEMPTS) {
                                scheduleExtract(view, pageUrl)
                            } else {
                                markDone(source, null, pageUrl)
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
                        markDone(source, null, targetUrl)
                    }
                }
            }

            wv.loadUrl(targetUrl)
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

    private fun buildExtractionJs(source: WebSource): String {
        val hint = source.name
        return """
            (function() {
              try {
                function clean(el) {
                  if (!el) return '';
                  var clone = el.cloneNode(true);
                  var junk = clone.querySelectorAll('sup, script, style, .reference, .mw-editsection, nav, header, footer');
                  junk.forEach(function(n) { n.remove(); });
                  return (clone.innerText || clone.textContent || '').replace(/\[[^\]]{1,18}\]/g, '').replace(/\s+/g, ' ').trim();
                }

                var parts = [];
                if ('$hint' === 'WIKIPEDIA') {
                  var lead = document.querySelectorAll('#mw-content-text .mw-parser-output > p, section.mf-section-0 > p, .searchresult');
                  for (var i = 0; i < lead.length && parts.length < 3; i++) {
                    var t = clean(lead[i]);
                    if (t.length >= 40) parts.push(t);
                  }
                } else if ('$hint' === 'DUCKDUCKGO') {
                  var ddg = document.querySelectorAll('.result__snippet, .zci__result, .module__body');
                  for (var j = 0; j < ddg.length && parts.length < 3; j++) {
                    var dt = clean(ddg[j]);
                    if (dt.length >= 30) parts.push(dt);
                  }
                } else if ('$hint' === 'BING') {
                  var bing = document.querySelectorAll('.b_focusTextLarge, .b_focusTextMedium, .rwrl, .b_caption p, .b_algo .b_lineclamp2, .b_algo .b_lineclamp3');
                  for (var k = 0; k < bing.length && parts.length < 3; k++) {
                    var bt = clean(bing[k]);
                    if (bt.length >= 25) parts.push(bt);
                  }
                } else if ('$hint' === 'BRAVE') {
                  var brave = document.querySelectorAll('.snippet-description, .infobox-attr-value, #faq .snippet-description, .generic-snippet .content, .body');
                  for (var m = 0; m < brave.length && parts.length < 3; m++) {
                    var rt = clean(brave[m]);
                    if (rt.length >= 30) parts.push(rt);
                  }
                }

                if (parts.length === 0) {
                  var ps = document.querySelectorAll('p');
                  for (var z = 0; z < ps.length && parts.length < 2; z++) {
                    var pt = clean(ps[z]);
                    if (pt.length >= 50) parts.push(pt);
                  }
                }

                return parts.join(' ').slice(0, 900);
              } catch (e) {
                return '';
              }
            })();
        """.trimIndent()
    }
}
