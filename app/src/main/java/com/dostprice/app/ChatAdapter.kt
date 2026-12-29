package com.dostprice.app

import android.animation.AnimatorSet
import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.StyleSpan
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.RecyclerView

class ChatAdapter(
    private val items: MutableList<ChatMessage>,
    private val onBuyClick: (ProductResult) -> Unit,
    private val onShareDealClick: (String) -> Unit
) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {

    companion object {
        private const val TYPE_DATE = 0
        private const val TYPE_USER = 1
        private const val TYPE_DOST = 2
    }

    override fun getItemViewType(position: Int): Int {
        return when (items[position]) {
            is ChatMessage.DateHeader -> TYPE_DATE
            is ChatMessage.UserText -> TYPE_USER
            is ChatMessage.DostText,
            is ChatMessage.DostSearching,
            is ChatMessage.DostResults -> TYPE_DOST
        }
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        val inflater = LayoutInflater.from(parent.context)
        return when (viewType) {
            TYPE_DATE -> DateViewHolder(inflater.inflate(R.layout.item_date_chip, parent, false))
            TYPE_USER -> UserViewHolder(inflater.inflate(R.layout.item_message_user, parent, false))
            else -> DostViewHolder(inflater.inflate(R.layout.item_message_dost, parent, false))
        }
    }

    override fun getItemCount(): Int = items.size

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        when (val msg = items[position]) {
            is ChatMessage.DateHeader -> (holder as DateViewHolder).bind(msg)
            is ChatMessage.UserText -> (holder as UserViewHolder).bind(msg)
            is ChatMessage.DostText -> (holder as DostViewHolder).bindText(msg)
            is ChatMessage.DostSearching -> (holder as DostViewHolder).bindSearching(msg)
            is ChatMessage.DostResults -> (holder as DostViewHolder).bindResults(msg, onBuyClick, onShareDealClick)
        }
    }

    override fun onViewRecycled(holder: RecyclerView.ViewHolder) {
        if (holder is DostViewHolder) {
            holder.stopTypingAnimation()
        }
        super.onViewRecycled(holder)
    }

    private class DateViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        private val tvDatePill: TextView = itemView.findViewById(R.id.tvDatePill)
        fun bind(msg: ChatMessage.DateHeader) {
            tvDatePill.text = msg.label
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
        private val priceCardsContainer: LinearLayout = itemView.findViewById(R.id.priceCardsContainer)
        private val tvFailedNote: TextView = itemView.findViewById(R.id.tvFailedNote)
        private val btnShareDeal: LinearLayout = itemView.findViewById(R.id.btnShareDeal)
        private val tvTypingFooter: TextView = itemView.findViewById(R.id.tvTypingFooter)
        private val tvTime: TextView = itemView.findViewById(R.id.tvDostTime)

        private var typingAnimator: AnimatorSet? = null

        fun bindText(msg: ChatMessage.DostText) {
            stopTypingAnimation()
            typingContainer.visibility = View.GONE
            priceCardsContainer.visibility = View.GONE
            priceCardsContainer.removeAllViews()
            tvFailedNote.visibility = View.GONE
            btnShareDeal.visibility = View.GONE
            tvTypingFooter.visibility = View.GONE

            tvMessage.text = renderBoldMarkdown(msg.text)
            tvTime.text = msg.timestamp
        }

        fun bindSearching(msg: ChatMessage.DostSearching) {
            priceCardsContainer.visibility = View.GONE
            priceCardsContainer.removeAllViews()
            tvFailedNote.visibility = View.GONE
            btnShareDeal.visibility = View.GONE

            typingContainer.visibility = View.VISIBLE
            tvTypingFooter.visibility = View.VISIBLE
            tvSearchProgress.text = "${msg.completedSites}/${msg.totalSites} sites checked"
            tvMessage.text = renderBoldMarkdown(msg.text)
            tvTime.text = msg.timestamp

            startTypingAnimation()
        }

        fun bindResults(
            msg: ChatMessage.DostResults,
            onBuyClick: (ProductResult) -> Unit,
            onShareDealClick: (String) -> Unit
        ) {
            stopTypingAnimation()
            typingContainer.visibility = View.GONE
            tvTypingFooter.visibility = View.GONE

            tvMessage.text = renderBoldMarkdown(msg.summaryText)
            tvTime.text = msg.timestamp

            priceCardsContainer.removeAllViews()
            if (msg.results.isNotEmpty()) {
                priceCardsContainer.visibility = View.VISIBLE
                val inflater = LayoutInflater.from(itemView.context)
                msg.results.forEachIndexed { index, result ->
                    val card = inflater.inflate(R.layout.item_price_card, priceCardsContainer, false)
                    bindPriceCard(card, result, index == msg.results.lastIndex, onBuyClick)
                    priceCardsContainer.addView(card)
                }

                btnShareDeal.visibility = View.VISIBLE
                btnShareDeal.setOnClickListener { onShareDealClick(msg.shareText) }
            } else {
                priceCardsContainer.visibility = View.GONE
                btnShareDeal.visibility = View.GONE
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
            isLast: Boolean,
            onBuyClick: (ProductResult) -> Unit
        ) {
            val ctx = card.context
            val root = card.findViewById<LinearLayout>(R.id.priceCardRoot)
            val tvStoreBadge = card.findViewById<TextView>(R.id.tvStoreBadge)
            val tvStoreName = card.findViewById<TextView>(R.id.tvStoreName)
            val tvPrice = card.findViewById<TextView>(R.id.tvPrice)
            val tvProductTitle = card.findViewById<TextView>(R.id.tvProductTitle)
            val tvDeliveryHint = card.findViewById<TextView>(R.id.tvDeliveryHint)
            val reviewSection = card.findViewById<LinearLayout>(R.id.reviewSection)
            val tvRating = card.findViewById<TextView>(R.id.tvRating)
            val tvReviewCount = card.findViewById<TextView>(R.id.tvReviewCount)
            val tvVerdictBadge = card.findViewById<TextView>(R.id.tvVerdictBadge)
            val tvVerdictSummary = card.findViewById<TextView>(R.id.tvVerdictSummary)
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

            // Store icon badge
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

            if (result.deliveryHint.isNotBlank()) {
                tvDeliveryHint.visibility = View.VISIBLE
                tvDeliveryHint.text = result.deliveryHint
            } else {
                tvDeliveryHint.visibility = View.GONE
            }

            // Live Review & "Log Kya Bol Rahe Hain" Verdict
            val review = result.review
            if (review != null && (review.ratingText.isNotEmpty() || review.verdictSummary.isNotEmpty())) {
                reviewSection.visibility = View.VISIBLE
                tvRating.text = review.ratingText
                tvRating.visibility = if (review.ratingText.isNotEmpty()) View.VISIBLE else View.GONE
                tvReviewCount.text = if (review.reviewCount.isNotEmpty()) "(${review.reviewCount})" else ""
                tvReviewCount.visibility = if (review.reviewCount.isNotEmpty()) View.VISIBLE else View.GONE

                when (review.verdict) {
                    ReviewVerdict.MUST_BUY -> {
                        tvVerdictBadge.visibility = View.VISIBLE
                        tvVerdictBadge.text = review.verdict.badgeLabel
                        tvVerdictBadge.setBackgroundResource(R.drawable.bg_verdict_must_buy)
                        tvVerdictBadge.setTextColor(ContextCompat.getColor(ctx, R.color.verdict_must_buy_text))
                    }
                    ReviewVerdict.DECENT -> {
                        tvVerdictBadge.visibility = View.VISIBLE
                        tvVerdictBadge.text = review.verdict.badgeLabel
                        tvVerdictBadge.setBackgroundResource(R.drawable.bg_verdict_decent)
                        tvVerdictBadge.setTextColor(ContextCompat.getColor(ctx, R.color.verdict_decent_text))
                    }
                    ReviewVerdict.AVOID -> {
                        tvVerdictBadge.visibility = View.VISIBLE
                        tvVerdictBadge.text = review.verdict.badgeLabel
                        tvVerdictBadge.setBackgroundResource(R.drawable.bg_verdict_avoid)
                        tvVerdictBadge.setTextColor(ContextCompat.getColor(ctx, R.color.verdict_avoid_text))
                    }
                    ReviewVerdict.UNKNOWN -> {
                        tvVerdictBadge.visibility = View.GONE
                    }
                }

                tvVerdictSummary.text = review.verdictSummary
                tvVerdictSummary.visibility = if (review.verdictSummary.isNotEmpty()) View.VISIBLE else View.GONE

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

        fun stopTypingAnimation() {
            typingAnimator?.cancel()
            typingAnimator = null
            dot1.alpha = 1f
            dot2.alpha = 1f
            dot3.alpha = 1f
        }

        /**
         * Renders lightweight **bold** markers from DostResponder templates cleanly.
         */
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
