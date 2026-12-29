package ma.shs.app.ui.messaging

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.constraintlayout.widget.ConstraintLayout
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import ma.shs.app.R
import ma.shs.app.data.messaging.MessageDto
import ma.shs.app.data.messaging.MessageRiskFlag
import ma.shs.app.data.messaging.knownRiskFlags
import ma.shs.app.databinding.ItemMessageBinding
import java.time.OffsetDateTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

class MessageAdapter : ListAdapter<MessageDto, MessageAdapter.Holder>(Diff) {

    private enum class Author { OUTGOING, INCOMING, UNKNOWN }

    private var currentUserId: String? = null

    class Holder(val binding: ItemMessageBinding) : RecyclerView.ViewHolder(binding.root)

    fun setCurrentUserId(userId: String?) {
        val normalized = userId?.takeIf(String::isNotBlank)
        if (currentUserId == normalized) return
        currentUserId = normalized
        if (itemCount > 0) notifyItemRangeChanged(0, itemCount)
    }

    private object Diff : DiffUtil.ItemCallback<MessageDto>() {
        override fun areItemsTheSame(old: MessageDto, new: MessageDto) = old.id == new.id
        override fun areContentsTheSame(old: MessageDto, new: MessageDto) = old == new
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) =
        Holder(ItemMessageBinding.inflate(LayoutInflater.from(parent.context), parent, false))

    override fun onBindViewHolder(holder: Holder, position: Int) {
        val message = getItem(position)
        val context = holder.binding.root.context
        val locale = context.resources.configuration.locales[0]
        val author = when {
            currentUserId == null || message.senderId.isBlank() -> Author.UNKNOWN
            currentUserId == message.senderId -> Author.OUTGOING
            else -> Author.INCOMING
        }
        val bubbleLayoutParams = holder.binding.messageBubble.layoutParams as ConstraintLayout.LayoutParams
        bubbleLayoutParams.horizontalBias = when (author) {
            Author.OUTGOING -> 1f
            Author.INCOMING -> 0f
            Author.UNKNOWN -> 0.5f
        }
        holder.binding.messageBubble.layoutParams = bubbleLayoutParams
        holder.binding.messageBubble.setCardBackgroundColor(
            ContextCompat.getColor(
                context,
                when (author) {
                    Author.OUTGOING -> R.color.shs_teal_container
                    Author.INCOMING -> R.color.shs_surface
                    Author.UNKNOWN -> R.color.shs_disabled_container
                }
            )
        )
        holder.binding.messageBubble.strokeColor = ContextCompat.getColor(
            context,
            if (author == Author.OUTGOING) R.color.shs_teal_accent else R.color.shs_outline
        )
        holder.binding.tvMessage.text = message.content
        holder.binding.tvMessage.contentDescription = context.getString(
            when (author) {
                Author.OUTGOING -> R.string.messaging_message_sent_accessibility
                Author.INCOMING -> R.string.messaging_message_received_accessibility
                Author.UNKNOWN -> R.string.messaging_message_author_unknown_accessibility
            },
            message.content
        )
        holder.binding.tvSentAt.text = formatDate(message.sentAt, locale)

        val labels = if (author == Author.INCOMING) {
            message.knownRiskFlags().map { context.getString(it.labelResource()) }
        } else {
            emptyList()
        }
        holder.binding.tvRiskNotice.isVisible = labels.isNotEmpty()
        if (labels.isNotEmpty()) {
            holder.binding.tvRiskNotice.text = labels.joinToString("\n") {
                context.getString(R.string.messaging_risk_notice, it)
            }
        }
    }

    private fun MessageRiskFlag.labelResource(): Int = when (this) {
        MessageRiskFlag.DEPOSIT_BEFORE_VISIT -> R.string.messaging_risk_deposit_before_visit
        MessageRiskFlag.PAYMENT_OFF_PLATFORM -> R.string.messaging_risk_payment_off_platform
        MessageRiskFlag.PRESSURE -> R.string.messaging_risk_pressure
        MessageRiskFlag.PRICE_CHANGE -> R.string.messaging_risk_price_change
    }

    private fun formatDate(value: String, locale: Locale): String = runCatching {
        OffsetDateTime.parse(value)
            .format(DateTimeFormatter.ofLocalizedDateTime(FormatStyle.SHORT).withLocale(locale))
    }.getOrDefault(value)
}