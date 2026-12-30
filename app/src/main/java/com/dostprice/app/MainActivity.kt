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
 * AskAnything — Single-purpose, zero-server, OLED Dark Mode Android app.
 * Whatever the user types, says, taps, or shares goes straight to MultiSourceWebAnswerer:
 *   1. Wikipedia REST Summary API (exact extract)
 *   2. DuckDuckGo Instant Answer JSON API (exact AbstractText / RelatedTopics)
 *   3. Single hidden WebView fallback on DuckDuckGo HTML (.result__snippet)
 * Zero smart routing, zero category guessing, zero Amazon/Flipkart/Croma WebViews.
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

        savedStorage = SavedStorage(this)

        bindViews()
        applyEdgeToEdgeImeInsets()

        val webContainer = hiddenWebViewContainer
        if (webContainer != null) {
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
        handleUserInput(rawText = feature.promptQuery, isVoice = false)
    }

    private fun setupSavedTab() {
        savedAdapter = SavedDealsAdapter(
            deals = mutableListOf(),
            onCheckLiveClick = { deal ->
                switchToTab(AppTab.HOME)
                handleUserInput(deal.queryHint, isVoice = false)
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

    /**
     * Single-purpose handler: NO Mode A / B / C classification, NO shopping WebViews,
     * NO "0/5 sites checked". Every query fetches directly from Wikipedia -> DuckDuckGo API ->
     * DuckDuckGo HTML fallback snippet.
     */
    private fun handleUserInput(rawText: String, isVoice: Boolean) {
        val query = rawText.trim()
        if (query.isEmpty()) return

        val style = savedStorage.dostStyle
        appendMessage(
            ChatMessage.UserText(
                id = nextId(),
                text = query,
                timestamp = currentTime(),
                isVoice = isVoice
            )
        )

        val answerer = webAnswerer
        if (answerer == null) {
            appendMessage(
                ChatMessage.DostText(nextId(), DostResponder.noResultsReply(style), currentTime())
            )
            return
        }

        answerer.cancelAll()
        val searchingId = nextId()
        val showGame = savedStorage.isMiniGameEnabled
        activeSearchingBubbleId = searchingId

        appendMessage(
            ChatMessage.DostSearching(
                id = searchingId,
                text = "Checking...",
                totalSites = 1,
                completedSites = 0,
                showMiniGame = showGame,
                progressUnit = "direct",
                timestamp = currentTime()
            )
        )

        answerer.fetchAnswer(query, object : MultiSourceWebAnswerer.AnswerCallback {
            override fun onComplete(answer: SynthesizedAnswer?) {
                val finalMessage: ChatMessage = if (answer != null) {
                    ChatMessage.DostWebAnswer(
                        id = searchingId,
                        headerText = "",
                        answerText = answer.answerText,
                        checkedSourcesText = "Source: ${answer.matchedSources.joinToString(", ")}",
                        failedNote = "",
                        disclaimerText = DostResponder.aiDisclaimer(style),
                        shareText = DostResponder.formatShareAnswerText(query, answer),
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
