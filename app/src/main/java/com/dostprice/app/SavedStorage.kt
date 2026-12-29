package com.dostprice.app

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class SavedDeal(
    val title: String,
    val priceInr: Int,
    val priceFormatted: String,
    val siteName: String,
    val officialDomain: String,
    val productUrl: String,
    val dateSaved: String,
    val queryHint: String
)

/**
 * Strictly local-only SharedPreferences + org.json.JSONArray storage.
 * Zero server, zero Room, zero SQLite.
 * Chat messages are NEVER saved here — only user-bookmarked deals and lightweight preferences.
 */
class SavedStorage(context: Context) {

    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val dateFormat = SimpleDateFormat("dd MMM yyyy", Locale.US)

    companion object {
        private const val PREFS_NAME = "dost_price_local_prefs"
        private const val KEY_SAVED_DEALS = "saved_deals_json"
        private const val KEY_DOST_STYLE = "dost_style"
        private const val KEY_MINI_GAME_ENABLED = "mini_game_enabled"
        private const val KEY_GAME_BEST_SCORE = "deal_runner_best_score"
    }

    var dostStyle: DostStyle
        get() = DostStyle.fromKey(prefs.getString(KEY_DOST_STYLE, DostStyle.HINGLISH.key))
        set(value) = prefs.edit().putString(KEY_DOST_STYLE, value.key).apply()

    var isMiniGameEnabled: Boolean
        get() = prefs.getBoolean(KEY_MINI_GAME_ENABLED, true)
        set(value) = prefs.edit().putBoolean(KEY_MINI_GAME_ENABLED, value).apply()

    var dealRunnerBestScore: Int
        get() = prefs.getInt(KEY_GAME_BEST_SCORE, 0)
        set(value) {
            if (value > dealRunnerBestScore) {
                prefs.edit().putInt(KEY_GAME_BEST_SCORE, value).apply()
            }
        }

    fun getSavedDeals(): List<SavedDeal> {
        val raw = prefs.getString(KEY_SAVED_DEALS, "[]") ?: "[]"
        val list = mutableListOf<SavedDeal>()
        try {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val url = QueryParser.sanitizeOfficialUrl(obj.optString("productUrl")) ?: continue
                val price = obj.optInt("priceInr", 0)
                list.add(
                    SavedDeal(
                        title = obj.optString("title"),
                        priceInr = price,
                        priceFormatted = obj.optString("priceFormatted")
                            .ifBlank { DostResponder.formatInr(price) },
                        siteName = obj.optString("siteName"),
                        officialDomain = obj.optString("officialDomain"),
                        productUrl = url,
                        dateSaved = obj.optString("dateSaved"),
                        queryHint = obj.optString("queryHint").ifBlank { obj.optString("title") }
                    )
                )
            }
        } catch (_: Exception) {
            return emptyList()
        }
        return list
    }

    fun isSaved(productUrl: String): Boolean {
        val normalized = QueryParser.sanitizeOfficialUrl(productUrl) ?: return false
        return getSavedDeals().any { it.productUrl == normalized }
    }

    /**
     * Toggles saved state for a product card. Returns true if saved, false if removed.
     */
    fun toggleSave(result: ProductResult, queryHint: String): Boolean {
        val safeUrl = QueryParser.sanitizeOfficialUrl(result.productUrl) ?: return false
        val current = getSavedDeals().toMutableList()
        val existingIdx = current.indexOfFirst { it.productUrl == safeUrl }
        return if (existingIdx >= 0) {
            current.removeAt(existingIdx)
            persistDeals(current)
            false
        } else {
            current.add(
                0,
                SavedDeal(
                    title = result.title,
                    priceInr = result.priceInr,
                    priceFormatted = result.priceFormatted,
                    siteName = result.site.displayName,
                    officialDomain = result.site.officialDomain,
                    productUrl = safeUrl,
                    dateSaved = dateFormat.format(Date()),
                    queryHint = queryHint.ifBlank { result.title }
                )
            )
            persistDeals(current)
            true
        }
    }

    fun removeDeal(productUrl: String) {
        val safeUrl = QueryParser.sanitizeOfficialUrl(productUrl) ?: productUrl
        val updated = getSavedDeals().filterNot { it.productUrl == safeUrl }
        persistDeals(updated)
    }

    fun clearAllSavedDeals() {
        prefs.edit().remove(KEY_SAVED_DEALS).apply()
    }

    private fun persistDeals(deals: List<SavedDeal>) {
        val arr = JSONArray()
        deals.forEach { d ->
            val obj = JSONObject().apply {
                put("title", d.title)
                put("priceInr", d.priceInr)
                put("priceFormatted", d.priceFormatted)
                put("siteName", d.siteName)
                put("officialDomain", d.officialDomain)
                put("productUrl", d.productUrl)
                put("dateSaved", d.dateSaved)
                put("queryHint", d.queryHint)
            }
            arr.put(obj)
        }
        prefs.edit().putString(KEY_SAVED_DEALS, arr.toString()).apply()
    }
}
