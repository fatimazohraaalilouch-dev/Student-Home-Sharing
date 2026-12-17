package ma.shs.app.ui.search

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.annotation.StringRes
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import coil.load
import ma.shs.app.R
import ma.shs.app.databinding.ItemListingCardBinding
import java.text.NumberFormat

/**
 * Liste de cartes d'annonce, partagée par Explorer, Résultats, Favoris, Carte et Copilot.
 * [footerText] : ligne de texte facultative après la dernière carte.
 */
class ListingAdapter(
    private val onOpen: (ListingCardUi) -> Unit,
    private val onToggleFavorite: (ListingCardUi) -> Unit,
    @StringRes private val footerText: Int? = null
) : ListAdapter<ListingCardUi, RecyclerView.ViewHolder>(Diff) {

    override fun getItemCount() = super.getItemCount() + if (footerText != null) 1 else 0

    override fun getItemViewType(position: Int) =
        if (position < super.getItemCount()) TYPE_CARD else TYPE_FOOTER

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        val inflater = LayoutInflater.from(parent.context)
        return if (viewType == TYPE_CARD) {
            Holder(ItemListingCardBinding.inflate(inflater, parent, false))
        } else {
            FooterHolder(inflater.inflate(R.layout.item_list_note, parent, false) as TextView)
        }
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        when (holder) {
            is Holder -> holder.bind(getItem(position))
            is FooterHolder -> footerText?.let { holder.view.setText(it) }
        }
    }

    class FooterHolder(val view: TextView) : RecyclerView.ViewHolder(view)

    inner class Holder(private val b: ItemListingCardBinding) : RecyclerView.ViewHolder(b.root) {

        fun bind(item: ListingCardUi) {
            val ctx = b.root.context
            val integers = NumberFormat.getIntegerInstance()
            val decimals = NumberFormat.getNumberInstance().apply { maximumFractionDigits = 1 }

            // Hors classement (Favoris), il n'y a pas de rang : on n'affiche que la compatibilité
            b.chipRank.text =
                if (item.rank > 0) ctx.getString(R.string.search_listing_rank, item.rank, item.compatibilityPercent)
                else ctx.getString(R.string.search_listing_compat, item.compatibilityPercent)
            b.tvPrice.text = ctx.getString(R.string.search_listing_price, integers.format(item.priceMonthly))
            b.tvTitle.text = item.title
            b.tvLocation.text =
                if (item.distanceKm == null) item.city
                else ctx.getString(R.string.search_listing_location, item.city, decimals.format(item.distanceKm))
            // Sans URL (annonces d'exemple) ou en cas d'échec, le fond gris du layout reste visible
            b.ivCover.load(item.coverUrl) { crossfade(true) }
            b.chipVerified.isVisible = item.verified
            b.tvReason.isVisible = item.reason != null
            b.tvReason.text = item.reason

            // Sans indice de risque calculé, on n'affiche pas de pastille plutôt que d'en inventer une
            b.chipRisk.isVisible = item.risk != null
            val badge = when (item.risk) {
                RiskLevel.LOW -> Triple(R.color.shs_badge_ok_bg, R.color.shs_badge_ok_text, R.string.search_risk_low)
                RiskLevel.MEDIUM ->
                    Triple(R.color.shs_badge_warn_bg, R.color.shs_badge_warn_text, R.string.search_risk_medium)
                RiskLevel.HIGH ->
                    Triple(R.color.shs_badge_danger_bg, R.color.shs_badge_danger_text, R.string.search_risk_high)
                null -> null
            }
            if (badge != null) {
                val (background, text, label) = badge
                b.chipRisk.setText(label)
                b.chipRisk.setChipBackgroundColorResource(background)
                b.chipRisk.setTextColor(ContextCompat.getColor(ctx, text))
            }

            b.btnFavorite.setImageResource(
                if (item.favorite) R.drawable.ic_favorite else R.drawable.ic_favorite_border
            )
            b.btnFavorite.contentDescription = ctx.getString(
                if (item.favorite) R.string.search_listing_favorite_remove else R.string.search_listing_favorite_add
            )

            b.root.setOnClickListener { onOpen(item) }
            b.btnFavorite.setOnClickListener { onToggleFavorite(item) }
        }
    }

    private object Diff : DiffUtil.ItemCallback<ListingCardUi>() {
        override fun areItemsTheSame(a: ListingCardUi, b: ListingCardUi) = a.id == b.id
        override fun areContentsTheSame(a: ListingCardUi, b: ListingCardUi) = a == b
    }

    private companion object {
        const val TYPE_CARD = 0
        const val TYPE_FOOTER = 1
    }
}
