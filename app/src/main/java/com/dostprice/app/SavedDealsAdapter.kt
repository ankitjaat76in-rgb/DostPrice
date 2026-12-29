package com.dostprice.app

import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageButton
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.RecyclerView

class SavedDealsAdapter(
    private val deals: MutableList<SavedDeal>,
    private val onCheckLiveClick: (SavedDeal) -> Unit,
    private val onOpenLinkClick: (SavedDeal) -> Unit,
    private val onDeleteClick: (SavedDeal) -> Unit
) : RecyclerView.Adapter<SavedDealsAdapter.SavedViewHolder>() {

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): SavedViewHolder {
        val view = LayoutInflater.from(parent.context)
            .inflate(R.layout.item_saved_deal, parent, false)
        return SavedViewHolder(view)
    }

    override fun getItemCount(): Int = deals.size

    override fun onBindViewHolder(holder: SavedViewHolder, position: Int) {
        holder.bind(deals[position], onCheckLiveClick, onOpenLinkClick, onDeleteClick)
    }

    fun replaceAll(updated: List<SavedDeal>) {
        deals.clear()
        deals.addAll(updated)
        notifyDataSetChanged()
    }

    class SavedViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        private val tvStoreBadge: TextView = itemView.findViewById(R.id.tvSavedStoreBadge)
        private val tvSiteName: TextView = itemView.findViewById(R.id.tvSavedSiteName)
        private val tvDate: TextView = itemView.findViewById(R.id.tvSavedDate)
        private val tvPrice: TextView = itemView.findViewById(R.id.tvSavedPrice)
        private val tvTitle: TextView = itemView.findViewById(R.id.tvSavedTitle)
        private val btnDelete: ImageButton = itemView.findViewById(R.id.btnDeleteSaved)
        private val btnCheckLive: TextView = itemView.findViewById(R.id.btnCheckLiveAgain)
        private val btnOpenLink: TextView = itemView.findViewById(R.id.btnOpenSavedLink)

        fun bind(
            deal: SavedDeal,
            onCheckLiveClick: (SavedDeal) -> Unit,
            onOpenLinkClick: (SavedDeal) -> Unit,
            onDeleteClick: (SavedDeal) -> Unit
        ) {
            val ctx = itemView.context
            val site = StoreSite.fromHost(deal.officialDomain) ?: StoreSite.AMAZON

            val badgeBg = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 7f * ctx.resources.displayMetrics.density
                setColor(Color.parseColor(site.badgeBgColorHex))
                if (site == StoreSite.VIJAY_SALES) {
                    setStroke(1, ContextCompat.getColor(ctx, R.color.border_subtle))
                }
            }
            tvStoreBadge.background = badgeBg
            tvStoreBadge.text = site.badgeText
            tvStoreBadge.setTextColor(Color.parseColor(site.badgeTextColorHex))

            tvSiteName.text = deal.siteName
            tvDate.text = "Saved on ${deal.dateSaved}"
            tvPrice.text = deal.priceFormatted
            tvTitle.text = deal.title

            btnCheckLive.setOnClickListener { onCheckLiveClick(deal) }
            btnOpenLink.setOnClickListener { onOpenLinkClick(deal) }
            btnDelete.setOnClickListener { onDeleteClick(deal) }
        }
    }
}
