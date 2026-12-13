package ma.shs.app.ui.owner.publish

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.view.isVisible
import androidx.recyclerview.widget.RecyclerView
import coil.load
import ma.shs.app.R
import ma.shs.app.databinding.ItemPublishPhotoBinding
import ma.shs.app.data.owner.MediaUrls

/** Photos + une case « Ajouter » en dernier tant que la limite n'est pas atteinte. */
class PublishPhotoAdapter(
    private val onRemove: (PhotoUi) -> Unit,
    private val onAdd: () -> Unit
) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {

    class PhotoHolder(val b: ItemPublishPhotoBinding) : RecyclerView.ViewHolder(b.root)
    class AddHolder(view: View) : RecyclerView.ViewHolder(view)

    var photos: List<PhotoUi> = emptyList(); private set
    private var canAdd = true

    fun submit(list: List<PhotoUi>) {
        photos = list
        canAdd = list.size < PublishDraft.MAX_PHOTOS
        notifyDataSetChanged()
    }

    /** Déplacement pendant le glisser (aucune requête tant que le doigt n'est pas relâché). */
    fun move(from: Int, to: Int) {
        photos = photos.toMutableList().also { it.add(to, it.removeAt(from)) }
        notifyItemMoved(from, to)
        notifyItemChanged(0); notifyItemChanged(to) // met à jour le badge « Couverture »
    }

    override fun getItemCount() = photos.size + if (canAdd) 1 else 0
    override fun getItemViewType(position: Int) = if (position < photos.size) TYPE_PHOTO else TYPE_ADD

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        val inflater = LayoutInflater.from(parent.context)
        return if (viewType == TYPE_PHOTO) PhotoHolder(ItemPublishPhotoBinding.inflate(inflater, parent, false))
        else AddHolder(inflater.inflate(R.layout.item_publish_add_photo, parent, false))
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        when (holder) {
            is PhotoHolder -> {
                val photo = photos[position]
                // Si remoteUrl seule (reprise de brouillon) : préfixée par l'URL de base des médias (décision 37)
                holder.b.ivPhoto.load(photo.localUri ?: MediaUrls.absolute(photo.remoteUrl))
                holder.b.tvCover.isVisible = position == 0
                holder.b.btnRemove.setOnClickListener { onRemove(photo) }
            }
            else -> holder.itemView.findViewById<View>(R.id.tile).setOnClickListener { onAdd() }
        }
    }

    private companion object { const val TYPE_PHOTO = 0; const val TYPE_ADD = 1 }
}