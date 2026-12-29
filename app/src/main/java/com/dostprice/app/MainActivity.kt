package com.dostprice.app

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.res.ColorStateList
import android.net.Uri
import android.os.Bundle
import android.speech.RecognizerIntent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicLong

/**
 * Dost Price — Zero-server, zero-storage, live Hinglish chat price & review advisor.
 * All chat messages live strictly in RAM and clear on close or when tapping "Clear Chat".
 */
class MainActivity : AppCompatActivity() {

    private lateinit var hiddenWebViewContainer: FrameLayout
    private lateinit var chatRecyclerView: RecyclerView
    private lateinit var etMessage: EditText
    private lateinit var btnSend: ImageButton
    private lateinit var btnMic: ImageButton
    private lateinit var btnClearChat: LinearLayout
    private lateinit var tvStatus: TextView
    private lateinit var statusDot: View

    private lateinit var adapter: ChatAdapter
    private lateinit var priceFetcher: LivePriceFetcher

    // Strictly in-memory chat state — zero Room, SQLite, SharedPreferences, or files.
    private val messages = mutableListOf<ChatMessage>()
    private val idCounter = AtomicLong(1L)
    private val timeFormat = SimpleDateFormat("hh:mm a", Locale.US)

    private val speechLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val spoken = result.data
                ?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
                ?.firstOrNull()
                ?.trim()
            if (!spoken.isNullOrEmpty()) {
                handleUserInput(spoken, isVoice = true)
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        hiddenWebViewContainer = findViewById(R.id.hiddenWebViewContainer)
        chatRecyclerView = findViewById(R.id.chatRecyclerView)
        etMessage = findViewById(R.id.etMessage)
        btnSend = findViewById(R.id.btnSend)
        btnMic = findViewById(R.id.btnMic)
        btnClearChat = findViewById(R.id.btnClearChat)
        tvStatus = findViewById(R.id.tvStatus)
        statusDot = findViewById(R.id.statusDot)

        priceFetcher = LivePriceFetcher(this, hiddenWebViewContainer)

        adapter = ChatAdapter(
            items = messages,
            onBuyClick = { product -> openGenuineProductUrl(product.productUrl) },
            onShareDealClick = { shareText -> shareDeal(shareText) }
        )

        chatRecyclerView.layoutManager = LinearLayoutManager(this).apply {
            stackFromEnd = false
        }
        chatRecyclerView.adapter = adapter

        btnSend.setOnClickListener { submitTypedMessage() }
        btnMic.setOnClickListener { startVoiceSearch() }
        btnClearChat.setOnClickListener { clearChatAndReset() }

        etMessage.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEND) {
                submitTypedMessage()
                true
            } else {
                false
            }
        }

        showWelcomeConversation()
        handleIncomingShareIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingShareIntent(intent)
    }

    override fun onDestroy() {
        priceFetcher.destroy()
        messages.clear()
        super.onDestroy()
    }

    private fun showWelcomeConversation() {
        messages.clear()
        messages.add(ChatMessage.DateHeader(nextId(), getString(R.string.today_label)))
        messages.add(ChatMessage.DostText(nextId(), DostResponder.welcomeMessage(), currentTime()))
        adapter.notifyDataSetChanged()
        setStatusReady()
    }

    private fun clearChatAndReset() {
        priceFetcher.cancelAll()
        showWelcomeConversation()
    }

    private fun submitTypedMessage() {
        val text = etMessage.text.toString().trim()
        if (text.isEmpty()) return
        etMessage.text.clear()
        handleUserInput(text, isVoice = false)
    }

    private fun startVoiceSearch() {
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "en-IN")
            putExtra(RecognizerIntent.EXTRA_PROMPT, getString(R.string.voice_prompt))
        }
        try {
            speechLauncher.launch(intent)
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(this, R.string.voice_unavailable, Toast.LENGTH_SHORT).show()
        }
    }

    private fun handleIncomingShareIntent(intent: Intent?) {
        if (intent?.action != Intent.ACTION_SEND || intent.type != "text/plain") return
        val sharedText = intent.getStringExtra(Intent.EXTRA_TEXT)?.trim() ?: return
        // Prevent re-processing on rotation
        intent.removeExtra(Intent.EXTRA_TEXT)
        if (sharedText.isNotEmpty()) {
            handleUserInput(sharedText, isVoice = false)
        }
    }

    private fun handleUserInput(rawText: String, isVoice: Boolean) {
        val now = currentTime()
        val anyUrl = QueryParser.extractFirstUrl(rawText)
        val parsed = QueryParser.parse(rawText)

        // Add user bubble immediately
        appendMessage(
            ChatMessage.UserText(
                id = nextId(),
                text = rawText,
                timestamp = now,
                isVoice = isVoice,
                sharedTitle = parsed.cleanedQuery.ifBlank { null },
                sharedSiteName = parsed.urlSourceSite?.displayName,
                sharedUrl = parsed.extractedUrl
            )
        )

        // 1. Small talk check — never triggers WebView scrapes
        val smallTalkReply = DostResponder.detectSmallTalkReply(rawText)
        if (smallTalkReply != null && anyUrl == null) {
            appendMessage(ChatMessage.DostText(nextId(), smallTalkReply, currentTime()))
            return
        }

        // 2. Reject non-official / sketchy URLs strictly
        if (anyUrl != null && parsed.extractedUrl == null) {
            appendMessage(ChatMessage.DostText(nextId(), DostResponder.unsupportedLinkReply(), currentTime()))
            return
        }

        // 3. Direct official product URL flow
        if (parsed.extractedUrl != null) {
            handleProductUrlSearch(parsed)
            return
        }

        // 4. Plain product query flow
        val cleanQuery = parsed.cleanedQuery.ifBlank { rawText.trim() }
        if (cleanQuery.length < 2) {
            appendMessage(ChatMessage.DostText(nextId(), DostResponder.noResultsReply(), currentTime()))
            return
        }
        runFiveSiteLiveSearch(cleanQuery, parsed.targetSites, seedResult = null)
    }

    private fun handleProductUrlSearch(parsed: ParsedQuery) {
        val url = parsed.extractedUrl ?: return
        val initialSites = parsed.targetSites
        val searchingId = nextId()
        setStatusChecking()

        val initialText = if (parsed.cleanedQuery.isNotBlank()) {
            DostResponder.linkIntroReply(parsed.urlSourceSite, parsed.cleanedQuery, initialSites)
        } else {
            val fromSite = parsed.urlSourceSite?.displayName ?: "official site"
            "Oye, $fromSite ka link mil gaya! Product ka naam nikal ke baaki sites pe live check karta hoon…"
        }

        appendMessage(
            ChatMessage.DostSearching(
                id = searchingId,
                text = initialText,
                totalSites = initialSites.size,
                completedSites = 0,
                timestamp = currentTime()
            )
        )

        priceFetcher.extractTitleFromProductUrl(url, object : LivePriceFetcher.LinkTitleCallback {
            override fun onTitleExtracted(
                cleanTitle: String?,
                sourceSite: StoreSite?,
                pageResult: ProductResult?
            ) {
                val effectiveQuery = cleanTitle?.takeIf { it.length >= 4 }
                    ?: parsed.cleanedQuery.takeIf { it.length >= 3 }

                if (effectiveQuery == null) {
                    replaceMessage(
                        searchingId,
                        ChatMessage.DostText(
                            id = searchingId,
                            text = DostResponder.linkExtractionFailedReply(),
                            timestamp = currentTime()
                        )
                    )
                    setStatusReady()
                    return
                }

                val category = QueryParser.detectCategory(effectiveQuery)
                val targetSites = QueryParser.getTargetSites(category)
                replaceMessage(
                    searchingId,
                    ChatMessage.DostSearching(
                        id = searchingId,
                        text = DostResponder.linkIntroReply(sourceSite, effectiveQuery, targetSites),
                        totalSites = targetSites.size,
                        completedSites = if (pageResult != null) 1 else 0,
                        timestamp = currentTime()
                    )
                )

                executeFetchIntoBubble(searchingId, effectiveQuery, targetSites, pageResult)
            }
        })
    }

    private fun runFiveSiteLiveSearch(
        query: String,
        sites: List<StoreSite>,
        seedResult: ProductResult?
    ) {
        val searchingId = nextId()
        setStatusChecking()
        appendMessage(
            ChatMessage.DostSearching(
                id = searchingId,
                text = DostResponder.searchingReply(sites),
                totalSites = sites.size,
                completedSites = 0,
                timestamp = currentTime()
            )
        )
        executeFetchIntoBubble(searchingId, query, sites, seedResult)
    }

    private fun executeFetchIntoBubble(
        bubbleId: Long,
        query: String,
        sites: List<StoreSite>,
        seedResult: ProductResult?
    ) {
        priceFetcher.fetchPrices(
            query = query,
            sites = sites,
            seedResult = seedResult,
            callback = object : LivePriceFetcher.FetchCallback {
                override fun onSiteProgress(
                    completedCount: Int,
                    totalCount: Int,
                    lastSite: StoreSite
                ) {
                    val idx = messages.indexOfFirst { it.id == bubbleId }
                    if (idx == -1) return
                    val current = messages[idx]
                    if (current is ChatMessage.DostSearching) {
                        messages[idx] = current.copy(completedSites = completedCount)
                        adapter.notifyItemChanged(idx)
                    }
                }

                override fun onComplete(
                    results: List<ProductResult>,
                    failedSites: List<StoreSite>
                ) {
                    setStatusReady()
                    val summary = DostResponder.resultsSummary(results, query)
                    val failedNote = DostResponder.failedSitesNote(failedSites)
                    val shareText = DostResponder.formatShareDealText(query, results)

                    replaceMessage(
                        bubbleId,
                        ChatMessage.DostResults(
                            id = bubbleId,
                            summaryText = summary,
                            queryTitle = query,
                            results = results,
                            failedSiteNote = failedNote,
                            shareText = shareText,
                            timestamp = currentTime()
                        )
                    )
                }
            }
        )
    }

    /**
     * Opens ONLY verified official Indian retail URLs via standard ACTION_VIEW intent.
     */
    private fun openGenuineProductUrl(rawUrl: String) {
        val safeUrl = QueryParser.sanitizeOfficialUrl(rawUrl)
        if (safeUrl == null) {
            Toast.makeText(this, R.string.invalid_link_blocked, Toast.LENGTH_SHORT).show()
            return
        }
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(safeUrl))
        try {
            startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(this, R.string.browser_unavailable, Toast.LENGTH_SHORT).show()
        }
    }

    private fun shareDeal(dealText: String) {
        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, dealText)
        }
        startActivity(Intent.createChooser(shareIntent, getString(R.string.share_this_deal)))
    }

    private fun setStatusReady() {
        tvStatus.text = getString(R.string.status_ready)
        statusDot.backgroundTintList =
            ColorStateList.valueOf(ContextCompat.getColor(this, R.color.status_ready))
    }

    private fun setStatusChecking() {
        tvStatus.text = getString(R.string.status_checking)
        statusDot.backgroundTintList =
            ColorStateList.valueOf(ContextCompat.getColor(this, R.color.status_checking))
    }

    private fun appendMessage(message: ChatMessage) {
        messages.add(message)
        val pos = messages.lastIndex
        adapter.notifyItemInserted(pos)
        chatRecyclerView.scrollToPosition(pos)
    }

    private fun replaceMessage(messageId: Long, newMessage: ChatMessage) {
        val idx = messages.indexOfFirst { it.id == messageId }
        if (idx != -1) {
            messages[idx] = newMessage
            adapter.notifyItemChanged(idx)
            chatRecyclerView.scrollToPosition(idx)
        } else {
            appendMessage(newMessage)
        }
    }

    private fun nextId(): Long = idCounter.getAndIncrement()

    private fun currentTime(): String = timeFormat.format(Date())
}
