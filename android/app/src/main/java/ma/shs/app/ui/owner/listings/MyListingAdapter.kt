package ma.shs.app.ui.owner.listings

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import coil.load
import ma.shs.app.R
import ma.shs.app.databinding.ItemMyListingCompactBinding
import ma.shs.app.databinding.ItemMyListingLargeBinding
import java.text.NumberFormat

/** Annonce publiée : grande carte avec couverture ; les autres états : carte compacte (maquette « Mes annonces »). */
class MyListingAdapter(
    private val onOpen: (MyListingUi) -> Unit
) : ListAdapter<MyListingUi, RecyclerView.ViewHolder>(Diff) {

    override fun getItemViewType(position: Int) =
        if (getItem(position).status == OwnerListingStatus.PUBLISHED) TYPE_LARGE else TYPE_COMPACT

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        val inflater = LayoutInflater.from(parent.context)
        return if (viewType == TYPE_LARGE) Large(ItemMyListingLargeBinding.inflate(inflater, parent, false))
        else Compact(ItemMyListingCompactBinding.inflate(inflater, parent, false))
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        val item = getItem(position)
        when (holder) {
            is Large -> holder.bind(item)
            is Compact -> holder.bind(item)
        }
    }

    private fun price(item: MyListingUi, ctx: android.content.Context) =
        ctx.getString(R.string.owner_listing_price, NumberFormat.getIntegerInstance().format(item.priceMonthly))

    inner class Large(private val b: ItemMyListingLargeBinding) : RecyclerView.ViewHolder(b.root) {
        fun bind(item: MyListingUi) {
            b.ivCover.load(item.coverUrl) { crossfade(true) }
            b.chipStatus.bindStatus(item.status)
            b.tvPrice.text = price(item, b.root.context)
            b.tvTitle.text = item.title
            b.tvLocation.text = item.city
            b.chipProof.bindProof(item.proof)
            b.chipRisk.bindRisk(item.risk)
            b.root.setOnClickListener { onOpen(item) }
        }
    }

    inner class Compact(private val b: ItemMyListingCompactBinding) : RecyclerView.ViewHolder(b.root) {
        fun bind(item: MyListingUi) {
            b.ivThumb.load(item.coverUrl) { crossfade(true) }
            b.tvTitle.text = item.title.ifBlank { b.root.context.getString(R.string.owner_listing_untitled) }
            b.tvPrice.text = price(item, b.root.context)
            b.chipStatus.bindStatus(item.status)
            b.chipProof.bindProof(item.proof)
            b.chipRisk.bindRisk(item.risk)
            b.root.setOnClickListener { onOpen(item) }
        }
    }

    private object Diff : DiffUtil.ItemCallback<MyListingUi>() {
        override fun areItemsTheSame(a: MyListingUi, b: MyListingUi) = a.id == b.id
        override fun areContentsTheSame(a: MyListingUi, b: MyListingUi) = a == b
    }

    private companion object { const val TYPE_LARGE = 0; const val TYPE_COMPACT = 1 }
}
