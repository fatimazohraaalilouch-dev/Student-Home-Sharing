package ma.shs.app.ui.messaging

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.core.view.ViewCompat
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import ma.shs.app.R
import ma.shs.app.data.messaging.ConversationDto
import ma.shs.app.databinding.ItemConversationBinding
import java.time.OffsetDateTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

class ConversationAdapter(
    private val onOpen: (ConversationDto) -> Unit
) : ListAdapter<ConversationDto, ConversationAdapter.Holder>(Diff) {

    class Holder(val binding: ItemConversationBinding) : RecyclerView.ViewHolder(binding.root)

    private object Diff : DiffUtil.ItemCallback<ConversationDto>() {
        override fun areItemsTheSame(old: ConversationDto, new: ConversationDto) = old.id == new.id
        override fun areContentsTheSame(old: ConversationDto, new: ConversationDto) = old == new
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) =
        Holder(ItemConversationBinding.inflate(LayoutInflater.from(parent.context), parent, false))

    override fun onBindViewHolder(holder: Holder, position: Int) {
        val conversation = getItem(position)
        val context = holder.binding.root.context
        val locale = context.resources.configuration.locales[0]
        val listing = conversation.listing

        holder.binding.tvListingTitle.text = listing.title?.takeIf(String::isNotBlank)
            ?: context.getString(R.string.messaging_listing_title_unavailable)
        ViewCompat.setAccessibilityHeading(holder.binding.tvListingTitle, true)
        holder.binding.tvListingCity.text = listing.city?.takeIf(String::isNotBlank)
            ?: context.getString(R.string.messaging_listing_city_unavailable)
        holder.binding.tvLastActivity.text = context.getString(
            R.string.messaging_last_activity,
            formatDate(conversation.lastMessageAt, locale)
        )
        holder.binding.tvUnreadCount.text = if (conversation.unreadCount == 0) {
            context.getString(R.string.messaging_unread_none)
        } else {
            context.getString(R.string.messaging_unread_count, conversation.unreadCount)
        }
        holder.binding.tvReplyTime.text = conversation.typicalReplyHours?.let {
            context.getString(R.string.messaging_reply_hours, it)
        } ?: context.getString(R.string.messaging_reply_time_unavailable)
        holder.binding.root.setOnClickListener { onOpen(conversation) }
    }

    private fun formatDate(value: String, locale: Locale): String = runCatching {
        OffsetDateTime.parse(value)
            .format(DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM).withLocale(locale))
    }.getOrDefault(value)
}