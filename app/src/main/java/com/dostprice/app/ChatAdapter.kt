package com.dostprice.app

import android.animation.AnimatorSet
import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.SpannableString
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.RecyclerView

class ChatAdapter(
    private val items: MutableList<ChatMessage>,
    private val savedStorage: SavedStorage,
    private val onBuyClick: (ProductResult) -> Unit,
    private val onShareDealClick: (String) -> Unit,
    private val onToggleSaveClick: (ProductResult, String) -> Unit,
    private val onViewReadyResultsClick: (Long) -> Unit,
    private val onGameInteracted: () -> Unit,
    private val onQuickChipClick: (String) -> Unit,
    private val onHashtagChipClick: (HashtagFeature) -> Unit
) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {

    companion object {
        private const val TYPE_DATE = 0
        private const val TYPE_USER = 1
        private const val TYPE_DOST = 2
        private const val TYPE_WEB_ANSWER = 3
        private const val TYPE_QUICK_CHIPS = 4
        private const val TYPE_WELCOME = 5
    }

    override fun getItemViewType(position: Int): Int {
        return when (items[position]) {
            is ChatMessage.DateHeader -> TYPE_DATE
            is ChatMessage.WelcomeCard -> TYPE_WELCOME
            is ChatMessage.QuickChips -> TYPE_QUICK_CHIPS
            is ChatMessage.UserText -> TYPE_USER
            is ChatMessage.DostWebAnswer -> TYPE_WEB_ANSWER
            is ChatMessage.DostText,
            is ChatMessage.DostSearching,
            is ChatMessage.DostResults -> TYPE_DOST
        }
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        val inflater = LayoutInflater.from(parent.context)
        return when (viewType) {
            TYPE_DATE -> DateViewHolder(inflater.inflate(R.layout.item_date_chip, parent, false))
            TYPE_WELCOME -> WelcomeViewHolder(inflater.inflate(R.layout.item_message_welcome, parent, false))
            TYPE_QUICK_CHIPS -> QuickChipsViewHolder(inflater.inflate(R.layout.item_quick_chips, parent, false))
            TYPE_USER -> UserViewHolder(inflater.inflate(R.layout.item_message_user, parent, false))
            TYPE_WEB_ANSWER -> WebAnswerViewHolder(inflater.inflate(R.layout.item_message_web_answer, parent, false))
            else -> DostViewHolder(inflater.inflate(R.layout.item_message_dost, parent, false))
        }
    }

    override fun getItemCount(): Int = items.size

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        when (val msg = items[position]) {
            is ChatMessage.DateHeader -> (holder as DateViewHolder).bind(msg)
            is ChatMessage.WelcomeCard -> (holder as WelcomeViewHolder).bind(msg, onHashtagChipClick)
            is ChatMessage.QuickChips -> (holder as QuickChipsViewHolder).bind(onQuickChipClick)
            is ChatMessage.UserText -> (holder as UserViewHolder).bind(msg)
            is ChatMessage.DostWebAnswer -> (holder as WebAnswerViewHolder).bind(msg, onShareDealClick)
            is ChatMessage.DostText -> (holder as DostViewHolder).bindText(msg)
            is ChatMessage.DostSearching -> (holder as DostViewHolder).bindSearching(
                msg, savedStorage, onViewReadyResultsClick, onGameInteracted
            )
            is ChatMessage.DostResults -> (holder as DostViewHolder).bindResults(
                msg, savedStorage, onBuyClick, onShareDealClick, onToggleSaveClick
            )
        }
    }

    override fun onViewRecycled(holder: RecyclerView.ViewHolder) {
        if (holder is DostViewHolder) {
            holder.stopAnimations()
        }
        super.onViewRecycled(holder)
    }

    private class DateViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        private val tvDatePill: TextView = itemView.findViewById(R.id.tvDatePill)
        fun bind(msg: ChatMessage.DateHeader) {
            tvDatePill.text = msg.label
        }
    }

    private class WelcomeViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        private val tvWelcomeMessage: TextView = itemView.findViewById(R.id.tvWelcomeMessage)
        private val tvWelcomeTime: TextView = itemView.findViewById(R.id.tvWelcomeTime)

        private val chipBindings = listOf(
            R.id.chipPriceTracker to HashtagFeature.PRICE_TRACKER,
            R.id.chipTodayNews to HashtagFeature.TODAY_NEWS,
            R.id.chipTrendingMovie to HashtagFeature.TRENDING_MOVIE,
            R.id.chipLiveCricket to HashtagFeature.LIVE_CRICKET,
            R.id.chipWeatherNow to HashtagFeature.WEATHER_NOW,
            R.id.chipGoldSilverRate to HashtagFeature.GOLD_SILVER_RATE,
            R.id.chipPetrolDiesel to HashtagFeature.PETROL_DIESEL,
            R.id.chipSastaOffer to HashtagFeature.SASTA_OFFER,
            R.id.chipTechUpdates to HashtagFeature.TECH_UPDATES,
            R.id.chipGovtJobs to HashtagFeature.GOVT_JOBS,
            R.id.chipStockCrypto to HashtagFeature.STOCK_CRYPTO,
            R.id.chipAskAnything to HashtagFeature.ASK_ANYTHING
        )

        fun bind(msg: ChatMessage.WelcomeCard, onHashtagClick: (HashtagFeature) -> Unit) {
            val ctx = itemView.context
            val blueAccent = ContextCompat.getColor(ctx, R.color.bubble_user)
            val greenAccent = ContextCompat.getColor(ctx, R.color.status_ready)

            tvWelcomeMessage.text = msg.text
            tvWelcomeTime.text = msg.timestamp

            chipBindings.forEach { (viewId, feature) ->
                val chip = itemView.findViewById<TextView>(viewId)
                val accentColor = if (feature.isGreenAccent) greenAccent else blueAccent
                val styled = SpannableString(feature.label).apply {
                    setSpan(
                        ForegroundColorSpan(accentColor),
                        0,
                        1,
                        Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
                    )
                }
                chip.text = styled
                chip.setOnClickListener { onHashtagClick(feature) }
            }
        }
    }

    private class QuickChipsViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        private val chipIphone: TextView = itemView.findViewById(R.id.chipIphone)
        private val chipPm: TextView = itemView.findViewById(R.id.chipPm)
        private val chipShoes: TextView = itemView.findViewById(R.id.chipShoes)

        fun bind(onQuickChipClick: (String) -> Unit) {
            val ctx = itemView.context
            chipIphone.setOnClickListener { onQuickChipClick(ctx.getString(R.string.chip_iphone)) }
            chipPm.setOnClickListener { onQuickChipClick(ctx.getString(R.string.chip_pm)) }
            chipShoes.setOnClickListener { onQuickChipClick(ctx.getString(R.string.chip_shoes)) }
        }
    }

    private class WebAnswerViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        private val tvHeader: TextView = itemView.findViewById(R.id.tvWebAnswerHeader)
        private val tvBody: TextView = itemView.findViewById(R.id.tvWebAnswerBody)
        private val tvSources: TextView = itemView.findViewById(R.id.tvCheckedSources)
        private val tvFailedNote: TextView = itemView.findViewById(R.id.tvWebFailedNote)
        private val tvDisclaimer: TextView = itemView.findViewById(R.id.tvAiDisclaimer)
        private val btnShare: LinearLayout = itemView.findViewById(R.id.btnShareWebAnswer)
        private val tvTime: TextView = itemView.findViewById(R.id.tvWebAnswerTime)

        fun bind(msg: ChatMessage.DostWebAnswer, onShareClick: (String) -> Unit) {
            if (msg.headerText.isNotBlank()) {
                tvHeader.visibility = View.VISIBLE
                tvHeader.text = msg.headerText
            } else {
                tvHeader.visibility = View.GONE
            }
            tvBody.text = msg.answerText
            tvSources.text = msg.checkedSourcesText
            tvDisclaimer.text = msg.disclaimerText
            tvTime.text = msg.timestamp

            if (msg.failedNote.isNotBlank()) {
                tvFailedNote.visibility = View.VISIBLE
                tvFailedNote.text = msg.failedNote
            } else {
                tvFailedNote.visibility = View.GONE
            }

            btnShare.setOnClickListener { onShareClick(msg.shareText) }
        }
    }

    private class UserViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        private val tvMessage: TextView = itemView.findViewById(R.id.tvUserMessage)
        private val tvTime: TextView = itemView.findViewById(R.id.tvUserTime)
        private val linkPreview: LinearLayout = itemView.findViewById(R.id.sharedLinkPreview)
        private val tvSharedTitle: TextView = itemView.findViewById(R.id.tvSharedTitle)
        private val tvSharedDomain: TextView = itemView.findViewById(R.id.tvSharedDomain)

        fun bind(msg: ChatMessage.UserText) {
            val prefix = if (msg.isVoice) "\uD83C\uDF99\uFE0F " else ""
            tvMessage.text = if (msg.isVoice) "$prefix'${msg.text}'" else msg.text
            tvTime.text = msg.timestamp

            if (!msg.sharedUrl.isNullOrBlank()) {
                linkPreview.visibility = View.VISIBLE
                tvSharedTitle.text = msg.sharedTitle?.ifBlank { msg.sharedUrl } ?: msg.sharedUrl
                val fromSite = msg.sharedSiteName ?: "Web"
                tvSharedDomain.text = "(shared from $fromSite)"
            } else {
                linkPreview.visibility = View.GONE
            }
        }
    }

    private class DostViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        private val typingContainer: LinearLayout = itemView.findViewById(R.id.typingDotsContainer)
        private val dot1: View = itemView.findViewById(R.id.typingDot1)
        private val dot2: View = itemView.findViewById(R.id.typingDot2)
        private val dot3: View = itemView.findViewById(R.id.typingDot3)
        private val tvSearchProgress: TextView = itemView.findViewById(R.id.tvSearchProgress)
        private val tvMessage: TextView = itemView.findViewById(R.id.tvDostMessage)
        private val loadingGameContainer: View = itemView.findViewById(R.id.includedLoadingGame)
        private val tvLoadingStatus: TextView = loadingGameContainer.findViewById(R.id.tvLoadingStatus)
        private val dealRunnerView: DealRunnerView = loadingGameContainer.findViewById(R.id.dealRunnerView)
        private val btnViewReadyResults: TextView = loadingGameContainer.findViewById(R.id.btnViewReadyResults)
        private val priceCardsContainer: LinearLayout = itemView.findViewById(R.id.priceCardsContainer)
        private val tvAdvisorNote: TextView = itemView.findViewById(R.id.tvAdvisorNote)
        private val tvFailedNote: TextView = itemView.findViewById(R.id.tvFailedNote)
        private val btnShareDeal: LinearLayout = itemView.findViewById(R.id.btnShareDeal)
        private val tvTypingFooter: TextView = itemView.findViewById(R.id.tvTypingFooter)
        private val tvTime: TextView = itemView.findViewById(R.id.tvDostTime)

        private var typingAnimator: AnimatorSet? = null

        fun bindText(msg: ChatMessage.DostText) {
            stopAnimations()
            typingContainer.visibility = View.GONE
            loadingGameContainer.visibility = View.GONE
            priceCardsContainer.visibility = View.GONE
            priceCardsContainer.removeAllViews()
            tvAdvisorNote.visibility = View.GONE
            tvFailedNote.visibility = View.GONE
            btnShareDeal.visibility = View.GONE
            tvTypingFooter.visibility = View.GONE
            tvMessage.visibility = View.VISIBLE

            tvMessage.text = renderBoldMarkdown(msg.text)
            tvTime.text = msg.timestamp
        }

        fun bindSearching(
            msg: ChatMessage.DostSearching,
            savedStorage: SavedStorage,
            onViewReadyResultsClick: (Long) -> Unit,
            onGameInteracted: () -> Unit
        ) {
            priceCardsContainer.visibility = View.GONE
            priceCardsContainer.removeAllViews()
            tvAdvisorNote.visibility = View.GONE
            tvFailedNote.visibility = View.GONE
            btnShareDeal.visibility = View.GONE

            typingContainer.visibility = View.VISIBLE
            tvTypingFooter.visibility = View.GONE
            tvSearchProgress.text = "${msg.completedSites}/${msg.totalSites} ${msg.progressUnit} checked"
            tvTime.text = msg.timestamp

            if (msg.resultsReady) {
                stopTypingAnimation()
            } else {
                startTypingAnimation()
            }

            if (msg.showMiniGame) {
                tvMessage.visibility = View.GONE
                loadingGameContainer.visibility = View.VISIBLE
                tvLoadingStatus.text = msg.text
                dealRunnerView.setBestScore(savedStorage.dealRunnerBestScore)
                dealRunnerView.scoreListener = object : DealRunnerView.ScoreListener {
                    override fun onNewBestScore(bestScore: Int) {
                        savedStorage.dealRunnerBestScore = bestScore
                    }

                    override fun onUserInteracted() {
                        onGameInteracted()
                    }
                }
                dealRunnerView.startOrResume()

                if (msg.resultsReady) {
                    btnViewReadyResults.visibility = View.VISIBLE
                    btnViewReadyResults.text = msg.readyBannerText.ifBlank {
                        itemView.context.getString(R.string.results_ready_btn)
                    }
                    btnViewReadyResults.setOnClickListener {
                        dealRunnerView.pauseGame()
                        onViewReadyResultsClick(msg.id)
                    }
                } else {
                    btnViewReadyResults.visibility = View.GONE
                }
            } else {
                dealRunnerView.pauseGame()
                loadingGameContainer.visibility = View.GONE
                tvMessage.visibility = View.VISIBLE
                tvMessage.text = renderBoldMarkdown(msg.text)
            }
        }

        fun bindResults(
            msg: ChatMessage.DostResults,
            savedStorage: SavedStorage,
            onBuyClick: (ProductResult) -> Unit,
            onShareDealClick: (String) -> Unit,
            onToggleSaveClick: (ProductResult, String) -> Unit
        ) {
            stopAnimations()
            typingContainer.visibility = View.GONE
            loadingGameContainer.visibility = View.GONE
            tvTypingFooter.visibility = View.GONE
            tvMessage.visibility = View.VISIBLE

            tvMessage.text = renderBoldMarkdown(msg.summaryText)
            tvTime.text = msg.timestamp

            priceCardsContainer.removeAllViews()
            if (msg.results.isNotEmpty()) {
                priceCardsContainer.visibility = View.VISIBLE
                val inflater = LayoutInflater.from(itemView.context)
                msg.results.forEachIndexed { index, result ->
                    val card = inflater.inflate(R.layout.item_price_card, priceCardsContainer, false)
                    bindPriceCard(
                        card = card,
                        result = result,
                        queryHint = msg.queryTitle,
                        isLast = (index == msg.results.lastIndex),
                        savedStorage = savedStorage,
                        onBuyClick = onBuyClick,
                        onToggleSaveClick = onToggleSaveClick
                    )
                    priceCardsContainer.addView(card)
                }

                btnShareDeal.visibility = View.VISIBLE
                btnShareDeal.setOnClickListener { onShareDealClick(msg.shareText) }
            } else {
                priceCardsContainer.visibility = View.GONE
                btnShareDeal.visibility = View.GONE
            }

            if (msg.advisorNote.isNotBlank()) {
                tvAdvisorNote.visibility = View.VISIBLE
                tvAdvisorNote.text = msg.advisorNote
            } else {
                tvAdvisorNote.visibility = View.GONE
            }

            if (msg.failedSiteNote.isNotBlank()) {
                tvFailedNote.visibility = View.VISIBLE
                tvFailedNote.text = msg.failedSiteNote
            } else {
                tvFailedNote.visibility = View.GONE
            }
        }

        private fun bindPriceCard(
            card: View,
            result: ProductResult,
            queryHint: String,
            isLast: Boolean,
            savedStorage: SavedStorage,
            onBuyClick: (ProductResult) -> Unit,
            onToggleSaveClick: (ProductResult, String) -> Unit
        ) {
            val ctx = card.context
            val root = card.findViewById<LinearLayout>(R.id.priceCardRoot)
            val tvStoreBadge = card.findViewById<TextView>(R.id.tvStoreBadge)
            val tvStoreName = card.findViewById<TextView>(R.id.tvStoreName)
            val tvPrice = card.findViewById<TextView>(R.id.tvPrice)
            val btnBookmark = card.findViewById<ImageButton>(R.id.btnBookmark)
            val tvProductTitle = card.findViewById<TextView>(R.id.tvProductTitle)
            val tvBankOffer = card.findViewById<TextView>(R.id.tvBankOffer)
            val tvDeliveryHint = card.findViewById<TextView>(R.id.tvDeliveryHint)
            val tvReturnPolicyAlert = card.findViewById<TextView>(R.id.tvReturnPolicyAlert)
            val reviewSection = card.findViewById<LinearLayout>(R.id.reviewSection)
            val tvRating = card.findViewById<TextView>(R.id.tvRating)
            val tvReviewCount = card.findViewById<TextView>(R.id.tvReviewCount)
            val tvVerdictBadge = card.findViewById<TextView>(R.id.tvVerdictBadge)
            val tvVerdictSummary = card.findViewById<TextView>(R.id.tvVerdictSummary)
            val tvFakeReviewAlert = card.findViewById<TextView>(R.id.tvFakeReviewAlert)
            val tvProsCons = card.findViewById<TextView>(R.id.tvProsCons)
            val tvLowestBadge = card.findViewById<TextView>(R.id.tvLowestBadge)
            val btnBuy = card.findViewById<TextView>(R.id.btnBuy)

            val lp = root.layoutParams as? ViewGroup.MarginLayoutParams
            if (lp != null && isLast) {
                lp.bottomMargin = 0
                root.layoutParams = lp
            }

            root.setBackgroundResource(
                if (result.isLowest) R.drawable.bg_price_card_lowest else R.drawable.bg_price_card
            )

            val badgeBg = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 7f * ctx.resources.displayMetrics.density
                setColor(Color.parseColor(result.site.badgeBgColorHex))
                if (result.site == StoreSite.VIJAY_SALES) {
                    setStroke(1, ContextCompat.getColor(ctx, R.color.border_subtle))
                }
            }
            tvStoreBadge.background = badgeBg
            tvStoreBadge.text = result.site.badgeText
            tvStoreBadge.setTextColor(Color.parseColor(result.site.badgeTextColorHex))

            tvStoreName.text = result.site.displayName
            tvPrice.text = result.priceFormatted
            tvProductTitle.text = result.title

            fun renderBookmark(isSaved: Boolean) {
                btnBookmark.setImageResource(
                    if (isSaved) R.drawable.ic_bookmark_filled else R.drawable.ic_bookmark
                )
                btnBookmark.imageTintList = ColorStateList.valueOf(
                    ContextCompat.getColor(
                        ctx,
                        if (isSaved) R.color.bubble_user else R.color.text_secondary
                    )
                )
            }
            renderBookmark(savedStorage.isSaved(result.productUrl))
            btnBookmark.setOnClickListener {
                onToggleSaveClick(result, queryHint)
                renderBookmark(savedStorage.isSaved(result.productUrl))
            }

            if (result.bankOfferHint.isNotBlank()) {
                tvBankOffer.visibility = View.VISIBLE
                tvBankOffer.text = "\uD83C\uDFE6 ${result.bankOfferHint}"
            } else {
                tvBankOffer.visibility = View.GONE
            }

            val metaParts = buildList {
                if (result.deliveryHint.isNotBlank()) add(result.deliveryHint)
                if (!result.isNonReturnable && result.returnPolicyLabel.isNotBlank()) add(result.returnPolicyLabel)
                addAll(result.trustBadges)
            }
            if (metaParts.isNotEmpty()) {
                tvDeliveryHint.visibility = View.VISIBLE
                tvDeliveryHint.text = metaParts.joinToString(" • ")
            } else {
                tvDeliveryHint.visibility = View.GONE
            }

            if (result.isNonReturnable) {
                tvReturnPolicyAlert.visibility = View.VISIBLE
                tvReturnPolicyAlert.text = "\u26A0 Non-returnable — soch samajh ke order karna!"
            } else {
                tvReturnPolicyAlert.visibility = View.GONE
            }

            val review = result.review
            if (review != null && (review.ratingText.isNotEmpty() || review.verdictSummary.isNotEmpty())) {
                reviewSection.visibility = View.VISIBLE
                tvRating.text = review.ratingText
                tvRating.visibility = if (review.ratingText.isNotEmpty()) View.VISIBLE else View.GONE
                tvReviewCount.text = if (review.reviewCount.isNotEmpty()) "(${review.reviewCount})" else ""
                tvReviewCount.visibility = if (review.reviewCount.isNotEmpty()) View.VISIBLE else View.GONE

                val useEnglish = savedStorage.dostStyle == DostStyle.ENGLISH
                when (review.verdict) {
                    ReviewVerdict.MUST_BUY -> {
                        tvVerdictBadge.visibility = View.VISIBLE
                        tvVerdictBadge.text = if (useEnglish) review.verdict.englishLabel else review.verdict.badgeLabel
                        tvVerdictBadge.setBackgroundResource(R.drawable.bg_verdict_must_buy)
                        tvVerdictBadge.setTextColor(ContextCompat.getColor(ctx, R.color.verdict_must_buy_text))
                    }
                    ReviewVerdict.DECENT -> {
                        tvVerdictBadge.visibility = View.VISIBLE
                        tvVerdictBadge.text = if (useEnglish) review.verdict.englishLabel else review.verdict.badgeLabel
                        tvVerdictBadge.setBackgroundResource(R.drawable.bg_verdict_decent)
                        tvVerdictBadge.setTextColor(ContextCompat.getColor(ctx, R.color.verdict_decent_text))
                    }
                    ReviewVerdict.AVOID -> {
                        tvVerdictBadge.visibility = View.VISIBLE
                        tvVerdictBadge.text = if (useEnglish) review.verdict.englishLabel else review.verdict.badgeLabel
                        tvVerdictBadge.setBackgroundResource(R.drawable.bg_verdict_avoid)
                        tvVerdictBadge.setTextColor(ContextCompat.getColor(ctx, R.color.verdict_avoid_text))
                    }
                    ReviewVerdict.UNKNOWN -> tvVerdictBadge.visibility = View.GONE
                }

                tvVerdictSummary.text = review.verdictSummary
                tvVerdictSummary.visibility = if (review.verdictSummary.isNotEmpty()) View.VISIBLE else View.GONE

                if (review.fakeReviewWarning.isNotBlank()) {
                    tvFakeReviewAlert.visibility = View.VISIBLE
                    tvFakeReviewAlert.text = "\u26A0 ${review.fakeReviewWarning}"
                } else {
                    tvFakeReviewAlert.visibility = View.GONE
                }

                val bullets = buildList {
                    if (review.pros.isNotEmpty()) add("\u2713 " + review.pros.joinToString(", "))
                    if (review.cons.isNotEmpty()) add("\u26A0 " + review.cons.joinToString(", "))
                }.joinToString("  •  ")
                if (bullets.isNotEmpty()) {
                    tvProsCons.visibility = View.VISIBLE
                    tvProsCons.text = bullets
                } else {
                    tvProsCons.visibility = View.GONE
                }
            } else {
                reviewSection.visibility = View.GONE
            }

            if (result.isLowest) {
                tvLowestBadge.visibility = View.VISIBLE
                tvLowestBadge.text = ctx.getString(R.string.lowest_badge) + " \u25CF"
                btnBuy.text = ctx.getString(R.string.buy_now)
                btnBuy.setBackgroundResource(R.drawable.bg_btn_buy_now)
            } else {
                tvLowestBadge.visibility = View.GONE
                btnBuy.text = ctx.getString(R.string.buy)
                btnBuy.setBackgroundResource(R.drawable.bg_btn_buy)
            }

            btnBuy.setOnClickListener { onBuyClick(result) }
            root.setOnClickListener { onBuyClick(result) }
        }

        private fun startTypingAnimation() {
            if (typingAnimator?.isRunning == true) return
            val anim1 = ObjectAnimator.ofFloat(dot1, "alpha", 0.35f, 1f).apply {
                duration = 450L
                repeatMode = ValueAnimator.REVERSE
                repeatCount = ValueAnimator.INFINITE
            }
            val anim2 = ObjectAnimator.ofFloat(dot2, "alpha", 0.35f, 1f).apply {
                duration = 450L
                startDelay = 150L
                repeatMode = ValueAnimator.REVERSE
                repeatCount = ValueAnimator.INFINITE
            }
            val anim3 = ObjectAnimator.ofFloat(dot3, "alpha", 0.35f, 1f).apply {
                duration = 450L
                startDelay = 300L
                repeatMode = ValueAnimator.REVERSE
                repeatCount = ValueAnimator.INFINITE
            }
            typingAnimator = AnimatorSet().apply {
                playTogether(anim1, anim2, anim3)
                start()
            }
        }

        private fun stopTypingAnimation() {
            typingAnimator?.cancel()
            typingAnimator = null
            dot1.alpha = 1f
            dot2.alpha = 1f
            dot3.alpha = 1f
        }

        fun stopAnimations() {
            stopTypingAnimation()
            dealRunnerView.pauseGame()
        }

        private fun renderBoldMarkdown(raw: String): CharSequence {
            val builder = SpannableStringBuilder()
            var index = 0
            while (index < raw.length) {
                val start = raw.indexOf("**", index)
                if (start == -1) {
                    builder.append(raw.substring(index))
                    break
                }
                builder.append(raw.substring(index, start))
                val end = raw.indexOf("**", start + 2)
                if (end == -1) {
                    builder.append(raw.substring(start))
                    break
                }
                val boldStart = builder.length
                builder.append(raw.substring(start + 2, end))
                builder.setSpan(
                    StyleSpan(Typeface.BOLD),
                    boldStart,
                    builder.length,
                    Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
                )
                index = end + 2
            }
            return builder
        }
    }
}
