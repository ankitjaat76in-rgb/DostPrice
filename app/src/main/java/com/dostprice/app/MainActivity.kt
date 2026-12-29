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
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.switchmaterial.SwitchMaterial
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicLong

/**
 * AskAnything — Zero-server, OLED Dark Mode Android assistant.
 * - Clean 56dp centered top bar sitting strictly below the system status bar
 * - Edge-to-edge IME window insets: hides bottom nav & pushes input bar cleanly above keyboard
 * - Safe try/catch initialization guards for WindowInsets, SavedStorage, and WebView engines
 * - Welcome card with 12 clickable #hashtag feature chips
 * - Mode B: 5-site live shopping price, review & return-policy checker
 * - Mode C: Direct Wikipedia REST API -> DuckDuckGo Instant Answer API -> WebView fallback
 */
class MainActivity : AppCompatActivity() {

    private enum class AppTab { HOME, SAVED, SETTINGS }

    private var rootContainer: FrameLayout? = null
    private var hiddenWebViewContainer: FrameLayout? = null
    private var chatRecyclerView: RecyclerView? = null
    private var savedTabContainer: View? = null
    private var settingsTabContainer: View? = null
    private var inputBarWrapper: LinearLayout? = null
    private var bottomNavDivider: View? = null
    private var bottomNavBar: LinearLayout? = null

    private var etMessage: EditText? = null
    private var btnSend: ImageButton? = null
    private var btnMic: ImageButton? = null
    private var btnClearChat: ImageButton? = null

    // Bottom Navigation Views
    private var navHome: LinearLayout? = null
    private var navNewChat: LinearLayout? = null
    private var navSaved: LinearLayout? = null
    private var navSettings: LinearLayout? = null
    private var ivNavHome: ImageView? = null
    private var tvNavHome: TextView? = null
    private var ivNavSaved: ImageView? = null
    private var tvNavSaved: TextView? = null
    private var ivNavSettings: ImageView? = null
    private var tvNavSettings: TextView? = null

    // Saved Tab Views
    private var savedRecyclerView: RecyclerView? = null
    private var savedEmptyState: LinearLayout? = null
    private var savedAdapter: SavedDealsAdapter? = null

    // Settings Tab Views
    private var rgDostStyle: RadioGroup? = null
    private var rbStyleHinglish: RadioButton? = null
    private var rbStyleEnglish: RadioButton? = null
    private var switchMiniGame: SwitchMaterial? = null
    private var btnClearAllSaved: TextView? = null

    private lateinit var savedStorage: SavedStorage
    private lateinit var adapter: ChatAdapter
    private var priceFetcher: LivePriceFetcher? = null
    private var webAnswerer: MultiSourceWebAnswerer? = null

    // Strictly in-memory chat state — zero Room, SQLite, or server storage.
    private val messages = mutableListOf<ChatMessage>()
    private val pendingReadyMessages = mutableMapOf<Long, ChatMessage>()
    private val gameInteractedForBubble = mutableSetOf<Long>()
    private val mainHandler = Handler(Looper.getMainLooper())
    private val idCounter = AtomicLong(1L)
    private val timeFormat = SimpleDateFormat("hh:mm a", Locale.US)
    private var activeTab = AppTab.HOME
    private var activeSearchingBubbleId: Long? = null
    private var wasKeyboardVisible = false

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

        try {
            WindowCompat.setDecorFitsSystemWindows(window, false)
        } catch (e: Exception) {
            e.printStackTrace()
        }

        setContentView(R.layout.activity_main)

        savedStorage = try {
            SavedStorage(this)
        } catch (e: Exception) {
            e.printStackTrace()
            SavedStorage(applicationContext)
        }

        bindViews()
        applyEdgeToEdgeImeInsets()

        val webContainer = hiddenWebViewContainer
        if (webContainer != null) {
            try {
                priceFetcher = LivePriceFetcher(this, webContainer)
            } catch (e: Exception) {
                e.printStackTrace()
            }
            try {
                webAnswerer = MultiSourceWebAnswerer(this, webContainer)
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }

        setupChatList()
        setupSavedTab()
        setupSettingsTab()
        setupBottomNav()

        btnSend?.setOnClickListener { submitTypedMessage() }
        btnMic?.setOnClickListener { startVoiceSearch() }
        btnClearChat?.setOnClickListener { clearChatAndReset() }

        etMessage?.setOnEditorActionListener { _, actionId, _ ->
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

    private fun applyEdgeToEdgeImeInsets() {
        val root = rootContainer ?: return
        try {
            ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
                try {
                    val systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
                    val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
                    val isKeyboardVisible = ime.bottom > 0

                    // Keep top bar cleanly below status bar & push input bar cleanly above keyboard
                    view.setPadding(
                        systemBars.left,
                        systemBars.top,
                        systemBars.right,
                        maxOf(systemBars.bottom, ime.bottom)
                    )

                    // Hide 4-button bottom nav while typing so the input bar has full breathing room
                    val navVisibility = if (isKeyboardVisible) View.GONE else View.VISIBLE
                    bottomNavDivider?.visibility = navVisibility
                    bottomNavBar?.visibility = navVisibility

                    if (isKeyboardVisible && !wasKeyboardVisible && activeTab == AppTab.HOME && messages.isNotEmpty()) {
                        chatRecyclerView?.post {
                            chatRecyclerView?.scrollToPosition(messages.lastIndex)
                        }
                    }
                    wasKeyboardVisible = isKeyboardVisible
                } catch (e: Exception) {
                    e.printStackTrace()
                }
                insets
            }
            ViewCompat.requestApplyInsets(root)
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    private fun bindViews() {
        rootContainer = findViewById(R.id.rootContainer)
        hiddenWebViewContainer = findViewById(R.id.hiddenWebViewContainer)
        chatRecyclerView = findViewById(R.id.chatRecyclerView)
        savedTabContainer = findViewById(R.id.savedTabContainer)
        settingsTabContainer = findViewById(R.id.settingsTabContainer)
        inputBarWrapper = findViewById(R.id.inputBarWrapper)
        bottomNavDivider = findViewById(R.id.bottomNavDivider)
        bottomNavBar = findViewById(R.id.bottomNavBar)

        etMessage = findViewById(R.id.etMessage)
        btnSend = findViewById(R.id.btnSend)
        btnMic = findViewById(R.id.btnMic)
        btnClearChat = findViewById(R.id.btnClearChat)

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

        savedRecyclerView = savedTabContainer?.findViewById(R.id.savedRecyclerView)
        savedEmptyState = savedTabContainer?.findViewById(R.id.savedEmptyState)

        rgDostStyle = settingsTabContainer?.findViewById(R.id.rgDostStyle)
        rbStyleHinglish = settingsTabContainer?.findViewById(R.id.rbStyleHinglish)
        rbStyleEnglish = settingsTabContainer?.findViewById(R.id.rbStyleEnglish)
        switchMiniGame = settingsTabContainer?.findViewById(R.id.switchMiniGame)
        btnClearAllSaved = settingsTabContainer?.findViewById(R.id.btnClearAllSaved)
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

        chatRecyclerView?.layoutManager = LinearLayoutManager(this).apply {
            stackFromEnd = false
        }
        chatRecyclerView?.adapter = adapter
    }

    private fun handleHashtagClick(feature: HashtagFeature) {
        if (feature.focusInputOnly) {
            etMessage?.apply {
                hint = "Kuch bhi puch le bhai..."
                requestFocus()
                val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
                imm?.showSoftInput(this, InputMethodManager.SHOW_IMPLICIT)
            }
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
        savedRecyclerView?.layoutManager = LinearLayoutManager(this)
        savedRecyclerView?.adapter = savedAdapter
    }

    private fun setupSettingsTab() {
        if (savedStorage.dostStyle == DostStyle.ENGLISH) {
            rbStyleEnglish?.isChecked = true
        } else {
            rbStyleHinglish?.isChecked = true
        }
        switchMiniGame?.isChecked = savedStorage.isMiniGameEnabled

        rgDostStyle?.setOnCheckedChangeListener { _, checkedId ->
            savedStorage.dostStyle = if (checkedId == R.id.rbStyleEnglish) {
                DostStyle.ENGLISH
            } else {
                DostStyle.HINGLISH
            }
        }

        switchMiniGame?.setOnCheckedChangeListener { _, isChecked ->
            savedStorage.isMiniGameEnabled = isChecked
        }

        btnClearAllSaved?.setOnClickListener {
            savedStorage.clearAllSavedDeals()
            refreshSavedTab()
            adapter.notifyDataSetChanged()
            Toast.makeText(this, R.string.setting_saved_cleared, Toast.LENGTH_SHORT).show()
        }
    }

    private fun setupBottomNav() {
        navHome?.setOnClickListener { switchToTab(AppTab.HOME) }
        navNewChat?.setOnClickListener {
            clearChatAndReset()
            switchToTab(AppTab.HOME)
        }
        navSaved?.setOnClickListener {
            refreshSavedTab()
            switchToTab(AppTab.SAVED)
        }
        navSettings?.setOnClickListener { switchToTab(AppTab.SETTINGS) }
    }

    private fun switchToTab(tab: AppTab) {
        activeTab = tab
        chatRecyclerView?.visibility = if (tab == AppTab.HOME) View.VISIBLE else View.GONE
        inputBarWrapper?.visibility = if (tab == AppTab.HOME) View.VISIBLE else View.GONE
        btnClearChat?.visibility = if (tab == AppTab.HOME) View.VISIBLE else View.GONE
        savedTabContainer?.visibility = if (tab == AppTab.SAVED) View.VISIBLE else View.GONE
        settingsTabContainer?.visibility = if (tab == AppTab.SETTINGS) View.VISIBLE else View.GONE

        val activeColor = ContextCompat.getColor(this, R.color.bubble_user)
        val inactiveColor = ContextCompat.getColor(this, R.color.text_secondary)

        ivNavHome?.imageTintList = ColorStateList.valueOf(if (tab == AppTab.HOME) activeColor else inactiveColor)
        tvNavHome?.setTextColor(if (tab == AppTab.HOME) activeColor else inactiveColor)

        ivNavSaved?.imageTintList = ColorStateList.valueOf(if (tab == AppTab.SAVED) activeColor else inactiveColor)
        tvNavSaved?.setTextColor(if (tab == AppTab.SAVED) activeColor else inactiveColor)

        ivNavSettings?.imageTintList = ColorStateList.valueOf(if (tab == AppTab.SETTINGS) activeColor else inactiveColor)
        tvNavSettings?.setTextColor(if (tab == AppTab.SETTINGS) activeColor else inactiveColor)
    }

    private fun refreshSavedTab() {
        val list = savedStorage.getSavedDeals()
        savedAdapter?.replaceAll(list)
        savedEmptyState?.visibility = if (list.isEmpty()) View.VISIBLE else View.GONE
        savedRecyclerView?.visibility = if (list.isEmpty()) View.GONE else View.VISIBLE
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingShareIntent(intent)
    }

    override fun onDestroy() {
        mainHandler.removeCallbacksAndMessages(null)
        try {
            priceFetcher?.destroy()
            webAnswerer?.destroy()
        } catch (e: Exception) {
            e.printStackTrace()
        }
        messages.clear()
        pendingReadyMessages.clear()
        super.onDestroy()
    }

    private fun showWelcomeConversation() {
        messages.clear()
        pendingReadyMessages.clear()
        gameInteractedForBubble.clear()
        activeSearchingBubbleId = null
        etMessage?.hint = getString(R.string.input_hint)
        messages.add(ChatMessage.DateHeader(nextId(), getString(R.string.today_label)))
        messages.add(
            ChatMessage.WelcomeCard(
                id = nextId(),
                text = DostResponder.welcomeMessage(savedStorage.dostStyle),
                timestamp = currentTime()
            )
        )
        adapter.notifyDataSetChanged()
    }

    private fun clearChatAndReset() {
        mainHandler.removeCallbacksAndMessages(null)
        try {
            priceFetcher?.cancelAll()
            webAnswerer?.cancelAll()
        } catch (e: Exception) {
            e.printStackTrace()
        }
        showWelcomeConversation()
    }

    private fun submitTypedMessage() {
        val text = etMessage?.text?.toString()?.trim().orEmpty()
        if (text.isEmpty()) return
        etMessage?.text?.clear()
        etMessage?.hint = getString(R.string.input_hint)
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
        val answerer = webAnswerer
        if (answerer == null) {
            appendMessage(ChatMessage.DostText(nextId(), DostResponder.noResultsReply(style), currentTime()))
            return
        }

        priceFetcher?.cancelAll()
        answerer.cancelAll()

        val searchingId = nextId()
        val showGame = savedStorage.isMiniGameEnabled
        activeSearchingBubbleId = searchingId

        appendMessage(
            ChatMessage.DostSearching(
                id = searchingId,
                text = DostResponder.webSearchingReply(showGame = showGame, style = style),
                totalSites = 3,
                completedSites = 0,
                showMiniGame = showGame,
                progressUnit = "sources",
                timestamp = currentTime()
            )
        )

        answerer.fetchAnswer(question, object : MultiSourceWebAnswerer.AnswerCallback {
            override fun onSourceProgress(
                completedCount: Int,
                totalCount: Int,
                source: MultiSourceWebAnswerer.WebSource
            ) {
                val idx = messages.indexOfFirst { it.id == searchingId }
                if (idx == -1) return
                val current = messages[idx]
                if (current is ChatMessage.DostSearching) {
                    messages[idx] = current.copy(completedSites = completedCount, totalSites = totalCount)
                    adapter.notifyItemChanged(idx)
                }
            }

            override fun onComplete(answer: SynthesizedAnswer?, failedSources: List<String>) {
                val finalMessage: ChatMessage = if (answer != null) {
                    ChatMessage.DostWebAnswer(
                        id = searchingId,
                        headerText = "",
                        answerText = answer.answerText,
                        checkedSourcesText = "Source: ${answer.matchedSources.joinToString(", ")}",
                        failedNote = "",
                        disclaimerText = DostResponder.aiDisclaimer(style),
                        shareText = DostResponder.formatShareAnswerText(question, answer),
                        timestamp = currentTime()
                    )
                } else {
                    ChatMessage.DostText(
                        id = searchingId,
                        text = DostResponder.noResultsReply(style),
                        timestamp = currentTime()
                    )
                }
                deliverWithOptionalGameBanner(searchingId, finalMessage, style)
            }
        })
    }

    private fun handleProductUrlSearch(parsed: ParsedQuery, style: DostStyle) {
        val fetcher = priceFetcher
        if (fetcher == null) {
            appendMessage(ChatMessage.DostText(nextId(), DostResponder.noResultsReply(style), currentTime()))
            return
        }

        webAnswerer?.cancelAll()
        val url = parsed.extractedUrl ?: return
        val initialSites = parsed.targetSites
        val searchingId = nextId()
        val showGame = savedStorage.isMiniGameEnabled
        activeSearchingBubbleId = searchingId

        appendMessage(
            ChatMessage.DostSearching(
                id = searchingId,
                text = DostResponder.searchingReply(initialSites, showGame = showGame, style = style),
                totalSites = initialSites.size,
                completedSites = 0,
                showMiniGame = showGame,
                progressUnit = "sites",
                timestamp = currentTime()
            )
        )

        fetcher.extractTitleFromProductUrl(url, style, object : LivePriceFetcher.LinkTitleCallback {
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
                    return
                }

                val category = QueryParser.detectCategory(effectiveQuery)
                val targetSites = QueryParser.getTargetSites(category)
                replaceMessage(
                    searchingId,
                    ChatMessage.DostSearching(
                        id = searchingId,
                        text = DostResponder.searchingReply(targetSites, showGame = showGame, style = style),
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
        if (priceFetcher == null) {
            appendMessage(ChatMessage.DostText(nextId(), DostResponder.noResultsReply(style), currentTime()))
            return
        }

        webAnswerer?.cancelAll()
        val searchingId = nextId()
        val showGame = savedStorage.isMiniGameEnabled
        activeSearchingBubbleId = searchingId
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
        priceFetcher?.fetchPrices(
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
            chatRecyclerView?.scrollToPosition(idx)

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

    private fun appendMessage(message: ChatMessage) {
        messages.add(message)
        val pos = messages.lastIndex
        adapter.notifyItemInserted(pos)
        chatRecyclerView?.scrollToPosition(pos)
    }

    private fun replaceMessage(messageId: Long, newMessage: ChatMessage) {
        val idx = messages.indexOfFirst { it.id == messageId }
        if (idx != -1) {
            messages[idx] = newMessage
            adapter.notifyItemChanged(idx)
            chatRecyclerView?.scrollToPosition(idx)
        } else {
            appendMessage(newMessage)
        }
    }

    private fun nextId(): Long = idCounter.getAndIncrement()

    private fun currentTime(): String = timeFormat.format(Date())
}
