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

/**
 * 5-parallel hidden WebViews live price, review, bank offer & return-policy fetcher.
 * - Attaches up to 5 reusable invisible WebViews inside an off-screen container so JS executes.
 * - blockNetworkImage = true for fast loading and low mobile data use.
 * - Enforces a strict 12-second timeout per site so the UI never hangs.
 * - Runs on-device ProductAdvisor checks (fake review warning, non-returnable policy,
 *   Assured/Prime badges, bank offer hints, and cheaper variant/color detection).
 */
class LivePriceFetcher(
    context: Context,
    private val container: FrameLayout
) {

    interface FetchCallback {
        fun onSiteProgress(completedCount: Int, totalCount: Int, lastSite: StoreSite)
        fun onComplete(results: List<ProductResult>, failedSites: List<StoreSite>)
    }

    interface LinkTitleCallback {
        fun onTitleExtracted(
            cleanTitle: String?,
            sourceSite: StoreSite?,
            pageResult: ProductResult?
        )
    }

    private val appContext = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())
    private val webViews = mutableListOf<WebView>()
    private val activeTimeouts = mutableListOf<Runnable>()
    private var activeSessionId = 0

    companion object {
        private const val MAX_WEBVIEWS = 5
        private const val SITE_TIMEOUT_MS = 12_000L
        private const val EXTRACTION_RETRY_DELAY_MS = 1_100L
        private const val MAX_EXTRACTION_ATTEMPTS = 4
        private const val MOBILE_CHROME_UA =
            "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Chrome/128.0.0.0 Mobile Safari/537.36"
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun ensurePoolSize(needed: Int) {
        val target = needed.coerceAtMost(MAX_WEBVIEWS)
        while (webViews.size < target) {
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

    fun extractTitleFromProductUrl(
        officialUrl: String,
        style: DostStyle = DostStyle.HINGLISH,
        callback: LinkTitleCallback
    ) {
        cancelAll()
        val sessionId = activeSessionId
        val safeUrl = QueryParser.sanitizeOfficialUrl(officialUrl)
        val sourceSite = safeUrl?.let { QueryParser.getOfficialSite(it) }

        if (safeUrl == null || sourceSite == null) {
            callback.onTitleExtracted(null, null, null)
            return
        }

        ensurePoolSize(1)
        val wv = webViews[0]
        var settled = false

        fun finish(title: String?, pageResult: ProductResult?) {
            if (settled || sessionId != activeSessionId) return
            settled = true
            try {
                wv.stopLoading()
            } catch (_: Exception) {
            }
            mainHandler.post { callback.onTitleExtracted(title, sourceSite, pageResult) }
        }

        val timeoutRunnable = Runnable { finish(null, null) }
        activeTimeouts.add(timeoutRunnable)
        mainHandler.postDelayed(timeoutRunnable, SITE_TIMEOUT_MS)

        wv.webViewClient = object : WebViewClient() {
            private var attempts = 0

            override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                val url = request?.url?.toString() ?: return true
                return !QueryParser.isOfficialProductUrl(url)
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                if (settled || sessionId != activeSessionId || url == null || url == "about:blank") return
                scheduleTitleExtract(view)
            }

            private fun scheduleTitleExtract(view: WebView?) {
                if (settled || sessionId != activeSessionId || view == null) return
                attempts++
                val delay = if (attempts == 1) 700L else EXTRACTION_RETRY_DELAY_MS
                val r = Runnable {
                    if (settled || sessionId != activeSessionId) return@Runnable
                    view.evaluateJavascript(buildProductPageJs()) { raw ->
                        if (settled || sessionId != activeSessionId) return@evaluateJavascript
                        val parsed = parseJsonResult(raw)
                        val title = parsed?.optString("title").orEmpty().trim()
                        val cleanedTitle = sanitizePageTitle(title, sourceSite)
                        if (cleanedTitle.length >= 4) {
                            val pageText = parsed?.optString("sentiment").orEmpty()
                            val price = QueryParser.parsePriceInr(parsed?.optString("price").orEmpty())
                            val policy = ProductAdvisor.extractReturnPolicyInfo(pageText)
                            val bankOffer = ProductAdvisor.extractBankOfferHint(
                                parsed?.optString("offers").orEmpty().ifBlank { pageText }
                            )
                            val review = ReviewExtractor.buildReview(
                                rawRating = parsed?.optString("rating").orEmpty(),
                                rawReviewCount = parsed?.optString("reviewCount").orEmpty(),
                                rawSentimentSnippet = pageText,
                                style = style
                            )
                            val pageResult = price?.let {
                                ProductResult(
                                    site = sourceSite,
                                    title = cleanedTitle,
                                    priceInr = it,
                                    priceFormatted = DostResponder.formatInr(it),
                                    productUrl = safeUrl,
                                    deliveryHint = parsed?.optString("delivery").orEmpty().trim(),
                                    review = review,
                                    bankOfferHint = bankOffer,
                                    returnPolicyLabel = policy.policyLabel,
                                    isNonReturnable = policy.isNonReturnable,
                                    trustBadges = policy.trustBadges
                                )
                            }
                            finish(cleanedTitle, pageResult)
                        } else if (attempts < MAX_EXTRACTION_ATTEMPTS) {
                            scheduleTitleExtract(view)
                        } else {
                            finish(null, null)
                        }
                    }
                }
                activeTimeouts.add(r)
                mainHandler.postDelayed(r, delay)
            }

            override fun onReceivedError(
                view: WebView?,
                request: WebResourceRequest?,
                error: WebResourceError?
            ) {
                if (request?.isForMainFrame == true) {
                    finish(null, null)
                }
            }
        }

        wv.loadUrl(safeUrl)
    }

    fun fetchPrices(
        query: String,
        sites: List<StoreSite>,
        style: DostStyle = DostStyle.HINGLISH,
        seedResult: ProductResult? = null,
        callback: FetchCallback
    ) {
        cancelAll()
        val sessionId = activeSessionId
        val targetSites = sites.take(MAX_WEBVIEWS)
        if (targetSites.isEmpty()) {
            callback.onComplete(emptyList(), emptyList())
            return
        }

        ensurePoolSize(targetSites.size)

        val foundResults = linkedMapOf<StoreSite, ProductResult>()
        val failedSites = mutableListOf<StoreSite>()
        val settledSites = mutableSetOf<StoreSite>()

        if (seedResult != null) {
            foundResults[seedResult.site] = seedResult
        }

        fun markSiteDone(site: StoreSite, result: ProductResult?) {
            mainHandler.post {
                if (sessionId != activeSessionId || site in settledSites) return@post
                settledSites.add(site)

                if (result != null) {
                    foundResults[site] = result
                } else if (!foundResults.containsKey(site)) {
                    failedSites.add(site)
                }

                callback.onSiteProgress(settledSites.size, targetSites.size, site)

                if (settledSites.size >= targetSites.size) {
                    activeTimeouts.forEach { mainHandler.removeCallbacks(it) }
                    activeTimeouts.clear()

                    val sorted = foundResults.values.sortedBy { it.priceInr }
                    val minPrice = sorted.firstOrNull()?.priceInr
                    val annotated = sorted.map { item ->
                        item.copy(isLowest = (minPrice != null && item.priceInr == minPrice))
                    }
                    callback.onComplete(annotated, failedSites.toList())
                }
            }
        }

        targetSites.forEachIndexed { index, site ->
            val wv = webViews[index]
            val searchUrl = site.buildSearchUrl(query)
            var attempts = 0

            val timeoutRunnable = Runnable { markSiteDone(site, null) }
            activeTimeouts.add(timeoutRunnable)
            mainHandler.postDelayed(timeoutRunnable, SITE_TIMEOUT_MS)

            wv.webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(
                    view: WebView?,
                    request: WebResourceRequest?
                ): Boolean {
                    val uri = request?.url ?: return true
                    val scheme = uri.scheme?.lowercase() ?: return true
                    if (scheme != "https" && scheme != "http") return true
                    return !QueryParser.isOfficialProductUrl(uri.toString())
                }

                override fun onPageFinished(view: WebView?, url: String?) {
                    if (sessionId != activeSessionId || site in settledSites) return
                    if (url == null || url == "about:blank") return
                    scheduleExtraction(view)
                }

                private fun scheduleExtraction(view: WebView?) {
                    if (sessionId != activeSessionId || site in settledSites || view == null) return
                    attempts++
                    val delay = if (attempts == 1) 900L else EXTRACTION_RETRY_DELAY_MS
                    val extractTask = Runnable {
                        if (sessionId != activeSessionId || site in settledSites) return@Runnable
                        view.evaluateJavascript(buildSearchExtractionJs(site)) { raw ->
                            if (sessionId != activeSessionId || site in settledSites) return@evaluateJavascript
                            val best = parseBestCandidate(raw, site, query, searchUrl, style)
                            if (best != null) {
                                markSiteDone(site, best)
                            } else if (attempts < MAX_EXTRACTION_ATTEMPTS) {
                                scheduleExtraction(view)
                            } else {
                                markSiteDone(site, null)
                            }
                        }
                    }
                    activeTimeouts.add(extractTask)
                    mainHandler.postDelayed(extractTask, delay)
                }

                override fun onReceivedError(
                    view: WebView?,
                    request: WebResourceRequest?,
                    error: WebResourceError?
                ) {
                    if (request?.isForMainFrame == true) {
                        markSiteDone(site, null)
                    }
                }
            }

            wv.loadUrl(searchUrl)
        }
    }

    private fun parseBestCandidate(
        rawEvalResult: String?,
        site: StoreSite,
        userQuery: String,
        fallbackSearchUrl: String,
        style: DostStyle
    ): ProductResult? {
        val json = parseJsonResult(rawEvalResult) ?: return null
        val candidates = json.optJSONArray("items") ?: return null
        val pageSentiment = json.optString("pageSentiment").orEmpty()

        val allRelevant = mutableListOf<Triple<JSONObject, String, Int>>()
        for (i in 0 until candidates.length()) {
            val obj = candidates.optJSONObject(i) ?: continue
            val title = obj.optString("title").trim()
            val priceInr = QueryParser.parsePriceInr(obj.optString("price")) ?: continue
            if (!QueryParser.isRelevantProduct(title, userQuery)) continue
            allRelevant.add(Triple(obj, title, priceInr))
        }

        val (obj, title, priceInr) = allRelevant.firstOrNull() ?: return null
        val rawHref = obj.optString("url").trim()
        val resolvedUrl = resolveOfficialUrl(rawHref, site)
            ?: QueryParser.sanitizeOfficialUrl(fallbackSearchUrl)
            ?: return null

        val snippet = obj.optString("snippet")
        val combinedText = "$snippet $pageSentiment"
        val delivery = obj.optString("delivery").trim().take(48)
        val policy = ProductAdvisor.extractReturnPolicyInfo(snippet.ifBlank { pageSentiment })
        val bankOffer = ProductAdvisor.extractBankOfferHint(snippet.ifBlank { pageSentiment })
        val review = ReviewExtractor.buildReview(
            rawRating = obj.optString("rating"),
            rawReviewCount = obj.optString("reviewCount"),
            rawSentimentSnippet = combinedText,
            style = style
        )

        val otherPairs = allRelevant.drop(1).map { it.second to it.third }
        val variantHint = ProductAdvisor.detectCheaperVariantHint(title, priceInr, otherPairs, style)

        return ProductResult(
            site = site,
            title = title.take(96),
            priceInr = priceInr,
            priceFormatted = DostResponder.formatInr(priceInr),
            productUrl = resolvedUrl,
            deliveryHint = delivery,
            review = review,
            bankOfferHint = bankOffer,
            returnPolicyLabel = policy.policyLabel,
            isNonReturnable = policy.isNonReturnable,
            trustBadges = policy.trustBadges,
            cheaperVariantHint = variantHint
        )
    }

    private fun resolveOfficialUrl(rawHref: String, site: StoreSite): String? {
        if (rawHref.isBlank()) return null
        val absolute = when {
            rawHref.startsWith("https://") || rawHref.startsWith("http://") -> rawHref
            rawHref.startsWith("//") -> "https:$rawHref"
            rawHref.startsWith("/") -> "https://www.${site.officialDomain}$rawHref"
            else -> return null
        }
        return QueryParser.sanitizeOfficialUrl(absolute)
    }

    private fun sanitizePageTitle(rawTitle: String, site: StoreSite): String {
        val t = rawTitle
            .replace(Regex("\\s*\\|\\s*.*$"), "")
            .replace(Regex("\\s*-\\s*Buy.*$", RegexOption.IGNORE_CASE), "")
            .replace(Regex("\\s*:\\s*Amazon\\.in.*$", RegexOption.IGNORE_CASE), "")
            .replace(Regex("\\s*Online at Best Price.*$", RegexOption.IGNORE_CASE), "")
            .replace(Regex("\\s*at\\s+${Regex.escape(site.displayName)}.*$", RegexOption.IGNORE_CASE), "")
            .replace(Regex("\\s+"), " ")
            .trim()
        val lower = t.lowercase()
        if (lower == site.displayName.lowercase() || lower.startsWith("online shopping")) {
            return ""
        }
        return t.take(90)
    }

    private fun parseJsonResult(rawEvalResult: String?): JSONObject? {
        if (rawEvalResult.isNullOrBlank() || rawEvalResult == "null") return null
        return try {
            val unquoted = JSONArray("[$rawEvalResult]").optString(0)
            if (unquoted.isBlank()) null else JSONObject(unquoted)
        } catch (_: Exception) {
            null
        }
    }

    private fun buildProductPageJs(): String {
        return """
            (function() {
              try {
                var og = document.querySelector('meta[property="og:title"]');
                var h1 = document.querySelector('h1, #productTitle, .B_NuCI, .VU-ZEz, .pdp-name, .prod-name');
                var title = (h1 && h1.innerText ? h1.innerText : (og && og.content ? og.content : document.title || '')).trim();
                var priceEl = document.querySelector('.a-price .a-offscreen, .Nx9bqj, ._30jeq3, .pdp-price, .prod-sp, .new-price, [data-testid*="price"], [class*="price"]');
                var price = priceEl ? (priceEl.innerText || priceEl.textContent || '') : '';
                if (!/₹|\d{3,}/.test(price)) {
                  var m = (document.body.innerText || '').match(/₹\s*[\d,]{2,8}/);
                  price = m ? m[0] : '';
                }
                var ratingEl = document.querySelector('.a-icon-alt, .XQDdHH, ._3LWZlK, .index-overallRating, [class*="rating"]');
                var rating = ratingEl ? (ratingEl.innerText || ratingEl.textContent || '') : '';
                var revEl = document.querySelector('#acrCustomerReviewText, .Wphh3N, ._2_R_DZ, .index-ratingsCount, [class*="review"]');
                var reviewCount = revEl ? (revEl.innerText || revEl.textContent || '') : '';
                var delivEl = document.querySelector('#mir-layout-DELIVERY_BLOCK, .delivery-info, [class*="delivery"]');
                var delivery = delivEl ? (delivEl.innerText || '').split('\n')[0].trim().slice(0, 48) : '';
                var offerEl = document.querySelector('#sopp_feature_div, .vsx-offers-desktop-lv__item, .XUp0Db, [class*="offer"], [class*="coupon"]');
                var offers = offerEl ? (offerEl.innerText || '').replace(/\s+/g, ' ').trim().slice(0, 300) : '';
                var sentiment = (document.body.innerText || '').slice(0, 14000);
                return JSON.stringify({ title: title, price: price, rating: rating, reviewCount: reviewCount, delivery: delivery, offers: offers, sentiment: sentiment });
              } catch (e) {
                return JSON.stringify({});
              }
            })();
        """.trimIndent()
    }

    private fun buildSearchExtractionJs(site: StoreSite): String {
        val siteHint = site.name
        return """
            (function() {
              try {
                var items = [];
                function push(title, price, url, rating, reviewCount, delivery, snippet) {
                  title = (title || '').replace(/\s+/g, ' ').trim();
                  price = (price || '').replace(/\s+/g, ' ').trim();
                  if (!title || !price || title.length < 3) return;
                  if (!/\d{2,}/.test(price)) return;
                  items.push({
                    title: title.slice(0, 120),
                    price: price.slice(0, 32),
                    url: url || '',
                    rating: (rating || '').slice(0, 24),
                    reviewCount: (reviewCount || '').slice(0, 32),
                    delivery: (delivery || '').replace(/\s+/g, ' ').trim().slice(0, 48),
                    snippet: (snippet || '').replace(/\s+/g, ' ').trim().slice(0, 420)
                  });
                }

                var cards = [];
                if ('$siteHint' === 'AMAZON') {
                  cards = document.querySelectorAll('[data-component-type="s-search-result"], .s-result-item[data-asin]');
                  cards.forEach(function(c) {
                    if (items.length >= 12) return;
                    var asin = c.getAttribute('data-asin');
                    if (!asin) return;
                    var t = c.querySelector('h2, .a-text-normal');
                    var p = c.querySelector('.a-price .a-offscreen, .a-price-whole');
                    var a = c.querySelector('h2 a, a.a-link-normal[href*="/dp/"]');
                    var r = c.querySelector('.a-icon-alt');
                    var rc = c.querySelector('[aria-label*="ratings"], .s-underline-text, .a-size-base.s-underline-text');
                    var d = c.querySelector('[aria-label*="delivery"], [aria-label*="FREE"], .a-row.a-size-base.a-color-secondary');
                    if (t && p) push(t.innerText, p.innerText, a ? a.href : ('https://www.amazon.in/dp/' + asin), r ? r.innerText : '', rc ? rc.innerText : '', d ? d.innerText : '', c.innerText);
                  });
                } else if ('$siteHint' === 'FLIPKART') {
                  cards = document.querySelectorAll('div[data-id], ._1AtVbE, .tUxRFH, .slAVV4, ._2kHMtA');
                  cards.forEach(function(c) {
                    if (items.length >= 12) return;
                    var t = c.querySelector('.KzDlHZ, .wjcEIp, ._4rR01T, .s1Q9rs, .WKTcLC, a[title]');
                    var p = c.querySelector('.Nx9bqj, ._30jeq3');
                    var a = c.querySelector('a[href*="/p/"], a[href]');
                    var r = c.querySelector('.XQDdHH, ._3LWZlK');
                    var rc = c.querySelector('.Wphh3N, ._2_R_DZ');
                    var d = c.querySelector('.yiggsN, ._2Tpdn3');
                    if (t && p) push(t.getAttribute('title') || t.innerText, p.innerText, a ? a.href : '', r ? r.innerText : '', rc ? rc.innerText : '', d ? d.innerText : '', c.innerText);
                  });
                } else if ('$siteHint' === 'MYNTRA') {
                  cards = document.querySelectorAll('.product-base, li[class*="product"], a[href*="/buy"]');
                  cards.forEach(function(c) {
                    if (items.length >= 12) return;
                    var brand = c.querySelector('.product-brand');
                    var name = c.querySelector('.product-product');
                    var title = ((brand ? brand.innerText + ' ' : '') + (name ? name.innerText : '')).trim();
                    var p = c.querySelector('.product-discountedPrice, .product-price');
                    var a = c.tagName === 'A' ? c : c.querySelector('a[href]');
                    var r = c.querySelector('.product-ratingsContainer span');
                    var rc = c.querySelector('.product-ratingsCount');
                    if (title && p) push(title, p.innerText, a ? a.href : '', r ? r.innerText : '', rc ? rc.innerText : '', '', c.innerText);
                  });
                } else if ('$siteHint' === 'AJIO') {
                  cards = document.querySelectorAll('.item, .rilrtl-products-list__item, [class*="productCard"]');
                  cards.forEach(function(c) {
                    if (items.length >= 12) return;
                    var brand = c.querySelector('.brand');
                    var name = c.querySelector('.nameCls, .name');
                    var title = ((brand ? brand.innerText + ' ' : '') + (name ? name.innerText : '')).trim();
                    var p = c.querySelector('.price, .orginal-price');
                    var a = c.querySelector('a[href]');
                    var r = c.querySelector('._3I65V, [class*="rating"]');
                    if (title && p) push(title, p.innerText, a ? a.href : '', r ? r.innerText : '', '', '', c.innerText);
                  });
                } else if ('$siteHint' === 'MEESHO') {
                  cards = document.querySelectorAll('[class*="ProductCard"], a[href*="/p/"]');
                  cards.forEach(function(c) {
                    if (items.length >= 12) return;
                    var t = c.querySelector('p, [class*="Title"], [class*="Name"]');
                    var p = c.querySelector('h5, [class*="Price"]');
                    var a = c.tagName === 'A' ? c : c.querySelector('a[href]');
                    var r = c.querySelector('[class*="Rating"], span');
                    if (t && p) push(t.innerText, p.innerText, a ? a.href : '', r ? r.innerText : '', '', 'Free delivery', c.innerText);
                  });
                } else {
                  cards = document.querySelectorAll('.product-item, .cp-product, .sp__product, li.grid, .plp-card-container, .product-card, [class*="product-card"], [class*="productTile"]');
                  cards.forEach(function(c) {
                    if (items.length >= 12) return;
                    var t = c.querySelector('h3, h2, .product-title, .sp__name, .card-title, a[title]');
                    var p = c.querySelector('.amount, .new-price, .price, [class*="price"], [data-testid*="price"]');
                    var a = c.querySelector('a[href]');
                    var r = c.querySelector('[class*="rating"], .rating-text');
                    var rc = c.querySelector('[class*="review"], [class*="count"]');
                    var d = c.querySelector('[class*="delivery"], [class*="dispatch"]');
                    if (t && p) push(t.getAttribute('title') || t.innerText, p.innerText, a ? a.href : '', r ? r.innerText : '', rc ? rc.innerText : '', d ? d.innerText : '', c.innerText);
                  });
                }

                if (items.length === 0) {
                  var links = document.querySelectorAll('a[href]');
                  links.forEach(function(a) {
                    if (items.length >= 12) return;
                    var txt = (a.innerText || '').trim();
                    var m = txt.match(/₹\s*[\d,]{2,8}/);
                    if (m && txt.length >= 12 && txt.length <= 260) {
                      var lines = txt.split('\n').map(function(s) { return s.trim(); }).filter(Boolean);
                      var titleLine = lines.find(function(l) { return l.length > 8 && !/^₹/.test(l); }) || '';
                      var rm = txt.match(/\b([1-5]\.\d)\s*[★⭐]/);
                      if (titleLine) push(titleLine, m[0], a.href, rm ? rm[1] : '', '', '', txt);
                    }
                  });
                }

                var pageSentiment = (document.body ? document.body.innerText : '').slice(0, 10000);
                return JSON.stringify({ items: items, pageSentiment: pageSentiment });
              } catch (e) {
                return JSON.stringify({ items: [], pageSentiment: '' });
              }
            })();
        """.trimIndent()
    }
}
