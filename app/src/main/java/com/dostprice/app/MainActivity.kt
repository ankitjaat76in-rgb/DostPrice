package com.dostprice.app

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognizerIntent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.switchmaterial.SwitchMaterial
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicLong

/**
 * AskAnything — Zero-server, OLED Dark Mode Android assistant.
 * - Welcome card with 12 clickable #hashtag feature chips (shown on launch & + New Chat)
 * - Mode A: Casual small talk (Hinglish or Simple English)
 * - Mode B: 5-site live e-commerce price, review & return-policy checker
 * - Mode C: 4-source live general web answerer with cross-check & AI accuracy disclaimer
 * - Includes Deal Runner mini-game, Voice Search, Share-to-App, and 4-tab bottom nav.
 */
class MainActivity : AppCompatActivity() {

    private enum class AppTab { HOME, SAVED, SETTINGS }

    private lateinit var hiddenWebViewContainer: FrameLayout
    private lateinit var chatRecyclerView: RecyclerView
    private lateinit var savedTabContainer: View
    private lateinit var settingsTabContainer: View
    private lateinit var inputBarWrapper: LinearLayout

    private lateinit var etMessage: EditText
    private lateinit var btnSend: ImageButton
    private lateinit var btnMic: ImageButton
    private lateinit var btnClearChat: LinearLayout
    private lateinit var tvStatus: TextView
    private lateinit var statusDot: View

    // Bottom Navigation Views
    private lateinit var navHome: LinearLayout
    private lateinit var navNewChat: LinearLayout
    private lateinit var navSaved: LinearLayout
    private lateinit var navSettings: LinearLayout
    private lateinit var ivNavHome: ImageView
    private lateinit var tvNavHome: TextView
    private lateinit var ivNavSaved: ImageView
    private lateinit var tvNavSaved: TextView
    private lateinit var ivNavSettings: ImageView
    private lateinit var tvNavSettings: TextView

    // Saved Tab Views
    private lateinit var savedRecyclerView: RecyclerView
    private lateinit var savedEmptyState: LinearLayout
    private lateinit var savedAdapter: SavedDealsAdapter

    // Settings Tab Views
    private lateinit var rgDostStyle: RadioGroup
    private lateinit var rbStyleHinglish: RadioButton
    private lateinit var rbStyleEnglish: RadioButton
    private lateinit var switchMiniGame: SwitchMaterial
    private lateinit var btnClearAllSaved: TextView

    private lateinit var savedStorage: SavedStorage
    private lateinit var adapter: ChatAdapter
    private lateinit var priceFetcher: LivePriceFetcher
    private lateinit var webAnswerer: MultiSourceWebAnswerer

    // Strictly in-memory chat state — zero Room, SQLite, or server storage.
    private val messages = mutableListOf<ChatMessage>()
    private val pendingReadyMessages = mutableMapOf<Long, ChatMessage>()
    private val gameInteractedForBubble = mutableSetOf<Long>()
    private val mainHandler = Handler(Looper.getMainLooper())
    private val idCounter = AtomicLong(1L)
    private val timeFormat = SimpleDateFormat("hh:mm a", Locale.US)
    private var activeTab = AppTab.HOME
    private var activeSearchingBubbleId: Long? = null

    private val speechLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val spoken = result.data
                ?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
                ?.firstOrNull()
                ?.trim()
            if (!spoken.isNullOrEmpty()) {
                switchToTab(AppTab.HOME)
                handleUserInput(spoken, isVoice = true)
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        savedStorage = SavedStorage(this)
        bindViews()
        priceFetcher = LivePriceFetcher(this, hiddenWebViewContainer)
        webAnswerer = MultiSourceWebAnswerer(this, hiddenWebViewContainer)

        setupChatList()
        setupSavedTab()
        setupSettingsTab()
        setupBottomNav()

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

        switchToTab(AppTab.HOME)
        showWelcomeConversation()
        handleIncomingShareIntent(intent)
    }

    private fun bindViews() {
        hiddenWebViewContainer = findViewById(R.id.hiddenWebViewContainer)
        chatRecyclerView = findViewById(R.id.chatRecyclerView)
        savedTabContainer = findViewById(R.id.savedTabContainer)
        settingsTabContainer = findViewById(R.id.settingsTabContainer)
        inputBarWrapper = findViewById(R.id.inputBarWrapper)

        etMessage = findViewById(R.id.etMessage)
        btnSend = findViewById(R.id.btnSend)
        btnMic = findViewById(R.id.btnMic)
        btnClearChat = findViewById(R.id.btnClearChat)
        tvStatus = findViewById(R.id.tvStatus)
        statusDot = findViewById(R.id.statusDot)

        navHome = findViewById(R.id.navHome)
        navNewChat = findViewById(R.id.navNewChat)
        navSaved = findViewById(R.id.navSaved)
        navSettings = findViewById(R.id.navSettings)
        ivNavHome = findViewById(R.id.ivNavHome)
        tvNavHome = findViewById(R.id.tvNavHome)
        ivNavSaved = findViewById(R.id.ivNavSaved)
        tvNavSaved = findViewById(R.id.tvNavSaved)
        ivNavSettings = findViewById(R.id.ivNavSettings)
        tvNavSettings = findViewById(R.id.tvNavSettings)

        savedRecyclerView = savedTabContainer.findViewById(R.id.savedRecyclerView)
        savedEmptyState = savedTabContainer.findViewById(R.id.savedEmptyState)

        rgDostStyle = settingsTabContainer.findViewById(R.id.rgDostStyle)
        rbStyleHinglish = settingsTabContainer.findViewById(R.id.rbStyleHinglish)
        rbStyleEnglish = settingsTabContainer.findViewById(R.id.rbStyleEnglish)
        switchMiniGame = settingsTabContainer.findViewById(R.id.switchMiniGame)
        btnClearAllSaved = settingsTabContainer.findViewById(R.id.btnClearAllSaved)
    }

    private fun setupChatList() {
        adapter = ChatAdapter(
            items = messages,
            savedStorage = savedStorage,
            onBuyClick = { product -> openGenuineProductUrl(product.productUrl) },
            onShareDealClick = { shareText -> sharePlainText(shareText) },
            onToggleSaveClick = { product, queryHint ->
                val saved = savedStorage.toggleSave(product, queryHint)
                val toastRes = if (saved) R.string.deal_saved_toast else R.string.deal_removed_toast
                Toast.makeText(this, toastRes, Toast.LENGTH_SHORT).show()
                if (activeTab == AppTab.SAVED) refreshSavedTab()
            },
            onViewReadyResultsClick = { bubbleId ->
                revealPendingMessage(bubbleId)
            },
            onGameInteracted = {
                activeSearchingBubbleId?.let { gameInteractedForBubble.add(it) }
            },
            onQuickChipClick = { chipText ->
                handleUserInput(chipText, isVoice = false)
            },
            onHashtagChipClick = { feature ->
                handleHashtagClick(feature)
            }
        )

        chatRecyclerView.layoutManager = LinearLayoutManager(this).apply {
            stackFromEnd = false
        }
        chatRecyclerView.adapter = adapter
    }

    private fun handleHashtagClick(feature: HashtagFeature) {
        if (feature.focusInputOnly) {
            etMessage.hint = "Kuch bhi puch le bhai..."
            etMessage.requestFocus()
            val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
            imm?.showSoftInput(etMessage, InputMethodManager.SHOW_IMPLICIT)
            return
        }
        handleUserInput(
            rawText = feature.promptQuery,
            isVoice = false,
            forcedMode = feature.forcedMode
        )
    }

    private fun setupSavedTab() {
        savedAdapter = SavedDealsAdapter(
            deals = mutableListOf(),
            onCheckLiveClick = { deal ->
                switchToTab(AppTab.HOME)
                handleUserInput(deal.queryHint, isVoice = false, forcedMode = QueryMode.SHOPPING)
            },
            onOpenLinkClick = { deal ->
                openGenuineProductUrl(deal.productUrl)
            },
            onDeleteClick = { deal ->
                savedStorage.removeDeal(deal.productUrl)
                refreshSavedTab()
                adapter.notifyDataSetChanged()
                Toast.makeText(this, R.string.deal_removed_toast, Toast.LENGTH_SHORT).show()
            }
        )
        savedRecyclerView.layoutManager = LinearLayoutManager(this)
        savedRecyclerView.adapter = savedAdapter
    }

    private fun setupSettingsTab() {
        if (savedStorage.dostStyle == DostStyle.ENGLISH) {
            rbStyleEnglish.isChecked = true
        } else {
            rbStyleHinglish.isChecked = true
        }
        switchMiniGame.isChecked = savedStorage.isMiniGameEnabled

        rgDostStyle.setOnCheckedChangeListener { _, checkedId ->
            savedStorage.dostStyle = if (checkedId == R.id.rbStyleEnglish) {
                DostStyle.ENGLISH
            } else {
                DostStyle.HINGLISH
            }
        }

        switchMiniGame.setOnCheckedChangeListener { _, isChecked ->
            savedStorage.isMiniGameEnabled = isChecked
        }

        btnClearAllSaved.setOnClickListener {
            savedStorage.clearAllSavedDeals()
            refreshSavedTab()
            adapter.notifyDataSetChanged()
            Toast.makeText(this, R.string.setting_saved_cleared, Toast.LENGTH_SHORT).show()
        }
    }

    private fun setupBottomNav() {
        navHome.setOnClickListener { switchToTab(AppTab.HOME) }
        navNewChat.setOnClickListener {
            clearChatAndReset()
            switchToTab(AppTab.HOME)
        }
        navSaved.setOnClickListener {
            refreshSavedTab()
            switchToTab(AppTab.SAVED)
        }
        navSettings.setOnClickListener { switchToTab(AppTab.SETTINGS) }
    }

    private fun switchToTab(tab: AppTab) {
        activeTab = tab
        chatRecyclerView.visibility = if (tab == AppTab.HOME) View.VISIBLE else View.GONE
        inputBarWrapper.visibility = if (tab == AppTab.HOME) View.VISIBLE else View.GONE
        btnClearChat.visibility = if (tab == AppTab.HOME) View.VISIBLE else View.GONE
        savedTabContainer.visibility = if (tab == AppTab.SAVED) View.VISIBLE else View.GONE
        settingsTabContainer.visibility = if (tab == AppTab.SETTINGS) View.VISIBLE else View.GONE

        val activeColor = ContextCompat.getColor(this, R.color.bubble_user)
        val inactiveColor = ContextCompat.getColor(this, R.color.text_secondary)

        ivNavHome.imageTintList = ColorStateList.valueOf(if (tab == AppTab.HOME) activeColor else inactiveColor)
        tvNavHome.setTextColor(if (tab == AppTab.HOME) activeColor else inactiveColor)

        ivNavSaved.imageTintList = ColorStateList.valueOf(if (tab == AppTab.SAVED) activeColor else inactiveColor)
        tvNavSaved.setTextColor(if (tab == AppTab.SAVED) activeColor else inactiveColor)

        ivNavSettings.imageTintList = ColorStateList.valueOf(if (tab == AppTab.SETTINGS) activeColor else inactiveColor)
        tvNavSettings.setTextColor(if (tab == AppTab.SETTINGS) activeColor else inactiveColor)
    }

    private fun refreshSavedTab() {
        val list = savedStorage.getSavedDeals()
        savedAdapter.replaceAll(list)
        savedEmptyState.visibility = if (list.isEmpty()) View.VISIBLE else View.GONE
        savedRecyclerView.visibility = if (list.isEmpty()) View.GONE else View.VISIBLE
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingShareIntent(intent)
    }

    override fun onDestroy() {
        mainHandler.removeCallbacksAndMessages(null)
        priceFetcher.destroy()
        webAnswerer.destroy()
        messages.clear()
        pendingReadyMessages.clear()
        super.onDestroy()
    }

    private fun showWelcomeConversation() {
        messages.clear()
        pendingReadyMessages.clear()
        gameInteractedForBubble.clear()
        activeSearchingBubbleId = null
        etMessage.hint = getString(R.string.input_hint)
        messages.add(ChatMessage.DateHeader(nextId(), getString(R.string.today_label)))
        messages.add(
            ChatMessage.WelcomeCard(
                id = nextId(),
                text = DostResponder.welcomeMessage(savedStorage.dostStyle),
                timestamp = currentTime()
            )
        )
        adapter.notifyDataSetChanged()
        setStatusReady()
    }

    private fun clearChatAndReset() {
        mainHandler.removeCallbacksAndMessages(null)
        priceFetcher.cancelAll()
        webAnswerer.cancelAll()
        showWelcomeConversation()
    }

    private fun submitTypedMessage() {
        val text = etMessage.text.toString().trim()
        if (text.isEmpty()) return
        etMessage.text.clear()
        etMessage.hint = getString(R.string.input_hint)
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
        intent.removeExtra(Intent.EXTRA_TEXT)
        if (sharedText.isNotEmpty()) {
            switchToTab(AppTab.HOME)
            handleUserInput(sharedText, isVoice = false)
        }
    }

    private fun handleUserInput(
        rawText: String,
        isVoice: Boolean,
        forcedMode: QueryMode? = null
    ) {
        val style = savedStorage.dostStyle
        val anyUrl = QueryParser.extractFirstUrl(rawText)
        val parsed = QueryParser.parse(rawText)
        val effectiveMode = forcedMode ?: parsed.mode

        appendMessage(
            ChatMessage.UserText(
                id = nextId(),
                text = rawText,
                timestamp = currentTime(),
                isVoice = isVoice,
                sharedTitle = parsed.cleanedQuery.ifBlank { null },
                sharedSiteName = parsed.urlSourceSite?.displayName,
                sharedUrl = parsed.extractedUrl
            )
        )

        // Reject non-official / third-party redirect URLs strictly
        if (anyUrl != null && parsed.extractedUrl == null) {
            appendMessage(
                ChatMessage.DostText(nextId(), DostResponder.unsupportedLinkReply(style), currentTime())
            )
            return
        }

        when (effectiveMode) {
            QueryMode.SMALL_TALK -> {
                val reply = DostResponder.detectSmallTalkReply(rawText, style)
                    ?: DostResponder.welcomeMessage(style)
                appendMessage(ChatMessage.DostText(nextId(), reply, currentTime()))
            }

            QueryMode.WEB_QUESTION -> {
                runMultiSourceWebAnswer(rawText.trim(), style)
            }

            QueryMode.SHOPPING -> {
                if (parsed.extractedUrl != null) {
                    handleProductUrlSearch(parsed, style)
                } else {
                    val cleanQuery = parsed.cleanedQuery.ifBlank { rawText.trim() }
                    if (cleanQuery.length < 2) {
                        appendMessage(ChatMessage.DostText(nextId(), DostResponder.noResultsReply(style), currentTime()))
                    } else {
                        runFiveSiteLiveSearch(cleanQuery, parsed.targetSites, style, seedResult = null)
                    }
                }
            }
        }
    }

    private fun runMultiSourceWebAnswer(question: String, style: DostStyle) {
        priceFetcher.cancelAll()
        webAnswerer.cancelAll()

        val searchingId = nextId()
        val showGame = savedStorage.isMiniGameEnabled
        activeSearchingBubbleId = searchingId
        setStatusChecking()

        appendMessage(
            ChatMessage.DostSearching(
                id = searchingId,
                text = DostResponder.webSearchingReply(showGame = showGame, style = style),
                totalSites = MultiSourceWebAnswerer.WebSource.entries.size,
                completedSites = 0,
                showMiniGame = showGame,
                progressUnit = "sources",
                timestamp = currentTime()
            )
        )

        webAnswerer.fetchAnswer(question, object : MultiSourceWebAnswerer.AnswerCallback {
            override fun onSourceProgress(
                completedCount: Int,
                totalCount: Int,
                source: MultiSourceWebAnswerer.WebSource
            ) {
                val idx = messages.indexOfFirst { it.id == searchingId }
                if (idx == -1) return
                val current = messages[idx]
                if (current is ChatMessage.DostSearching) {
                    messages[idx] = current.copy(completedSites = completedCount)
                    adapter.notifyItemChanged(idx)
                }
            }

            override fun onComplete(answer: SynthesizedAnswer?, failedSources: List<String>) {
                setStatusReady()
                val finalMessage: ChatMessage = if (answer != null) {
                    ChatMessage.DostWebAnswer(
                        id = searchingId,
                        headerText = DostResponder.webAnswerHeader(style),
                        answerText = answer.answerText,
                        checkedSourcesText = "Checked on: ${answer.matchedSources.joinToString(" • ")}",
                        failedNote = DostResponder.webFailedNote(failedSources, style),
                        disclaimerText = DostResponder.aiDisclaimer(style),
                        shareText = DostResponder.formatShareAnswerText(question, answer),
                        timestamp = currentTime()
                    )
                } else {
                    ChatMessage.DostText(
                        id = searchingId,
                        text = DostResponder.webNoAnswerReply(style),
                        timestamp = currentTime()
                    )
                }
                deliverWithOptionalGameBanner(searchingId, finalMessage, style)
            }
        })
    }

    private fun handleProductUrlSearch(parsed: ParsedQuery, style: DostStyle) {
        webAnswerer.cancelAll()
        val url = parsed.extractedUrl ?: return
        val initialSites = parsed.targetSites
        val searchingId = nextId()
        val showGame = savedStorage.isMiniGameEnabled
        activeSearchingBubbleId = searchingId
        setStatusChecking()

        val initialText = if (parsed.cleanedQuery.isNotBlank()) {
            DostResponder.linkIntroReply(parsed.urlSourceSite, parsed.cleanedQuery, initialSites, style)
        } else {
            val fromSite = parsed.urlSourceSite?.displayName ?: "official site"
            if (style == DostStyle.ENGLISH) {
                "Got the $fromSite link! Extracting the product name and checking 5 stores live…"
            } else {
                "Oye, $fromSite ka link mil gaya! Product ka naam nikal ke baaki sites pe live check karta hoon…"
            }
        }

        appendMessage(
            ChatMessage.DostSearching(
                id = searchingId,
                text = initialText,
                totalSites = initialSites.size,
                completedSites = 0,
                showMiniGame = showGame,
                progressUnit = "sites",
                timestamp = currentTime()
            )
        )

        priceFetcher.extractTitleFromProductUrl(url, style, object : LivePriceFetcher.LinkTitleCallback {
            override fun onTitleExtracted(
                cleanTitle: String?,
                sourceSite: StoreSite?,
                pageResult: ProductResult?
            ) {
                val effectiveQuery = cleanTitle?.takeIf { it.length >= 4 }
                    ?: parsed.cleanedQuery.takeIf { it.length >= 3 }

                if (effectiveQuery == null) {
                    activeSearchingBubbleId = null
                    replaceMessage(
                        searchingId,
                        ChatMessage.DostText(
                            id = searchingId,
                            text = DostResponder.linkExtractionFailedReply(style),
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
                        text = DostResponder.linkIntroReply(sourceSite, effectiveQuery, targetSites, style),
                        totalSites = targetSites.size,
                        completedSites = if (pageResult != null) 1 else 0,
                        showMiniGame = showGame,
                        progressUnit = "sites",
                        timestamp = currentTime()
                    )
                )

                executeFetchIntoBubble(searchingId, effectiveQuery, targetSites, style, pageResult)
            }
        })
    }

    private fun runFiveSiteLiveSearch(
        query: String,
        sites: List<StoreSite>,
        style: DostStyle,
        seedResult: ProductResult?
    ) {
        webAnswerer.cancelAll()
        val searchingId = nextId()
        val showGame = savedStorage.isMiniGameEnabled
        activeSearchingBubbleId = searchingId
        setStatusChecking()
        appendMessage(
            ChatMessage.DostSearching(
                id = searchingId,
                text = DostResponder.searchingReply(sites, showGame = showGame, style = style),
                totalSites = sites.size,
                completedSites = 0,
                showMiniGame = showGame,
                progressUnit = "sites",
                timestamp = currentTime()
            )
        )
        executeFetchIntoBubble(searchingId, query, sites, style, seedResult)
    }

    private fun executeFetchIntoBubble(
        bubbleId: Long,
        query: String,
        sites: List<StoreSite>,
        style: DostStyle,
        seedResult: ProductResult?
    ) {
        priceFetcher.fetchPrices(
            query = query,
            sites = sites,
            style = style,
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
                    val resultMsg = ChatMessage.DostResults(
                        id = bubbleId,
                        summaryText = DostResponder.resultsSummary(results, style),
                        advisorNote = DostResponder.buildAdvisorNote(results, style),
                        queryTitle = query,
                        results = results,
                        failedSiteNote = DostResponder.failedSitesNote(failedSites, style),
                        shareText = DostResponder.formatShareDealText(query, results),
                        timestamp = currentTime()
                    )
                    deliverWithOptionalGameBanner(bubbleId, resultMsg, style)
                }
            }
        )
    }

    private fun deliverWithOptionalGameBanner(
        bubbleId: Long,
        finalMessage: ChatMessage,
        style: DostStyle
    ) {
        val idx = messages.indexOfFirst { it.id == bubbleId }
        val current = if (idx != -1) messages[idx] as? ChatMessage.DostSearching else null

        if (current != null && current.showMiniGame) {
            pendingReadyMessages[bubbleId] = finalMessage
            val banner = if (style == DostStyle.ENGLISH) {
                getString(R.string.results_ready_btn_en)
            } else {
                getString(R.string.results_ready_btn)
            }
            messages[idx] = current.copy(
                completedSites = current.totalSites,
                resultsReady = true,
                readyBannerText = banner
            )
            adapter.notifyItemChanged(idx)
            chatRecyclerView.scrollToPosition(idx)

            mainHandler.postDelayed({
                if (pendingReadyMessages.containsKey(bubbleId) &&
                    bubbleId !in gameInteractedForBubble
                ) {
                    revealPendingMessage(bubbleId)
                }
            }, 1100L)
        } else {
            activeSearchingBubbleId = null
            replaceMessage(bubbleId, finalMessage)
        }
    }

    private fun revealPendingMessage(bubbleId: Long) {
        val ready = pendingReadyMessages.remove(bubbleId) ?: return
        gameInteractedForBubble.remove(bubbleId)
        if (activeSearchingBubbleId == bubbleId) activeSearchingBubbleId = null
        replaceMessage(bubbleId, ready)
    }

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

    private fun sharePlainText(text: String) {
        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, text)
        }
        startActivity(Intent.createChooser(shareIntent, getString(R.string.share_answer)))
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
