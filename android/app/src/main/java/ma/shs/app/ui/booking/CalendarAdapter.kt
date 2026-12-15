package ma.shs.app.ui.booking

import android.annotation.SuppressLint
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import ma.shs.app.databinding.ItemCalendarDayBinding
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/** Grille 7 colonnes du mois (GridLayoutManager posé dans le layout). Une grille de 42 cases : on remplace tout. */
class CalendarAdapter(private val onDayClick: (LocalDate) -> Unit) :
    RecyclerView.Adapter<CalendarAdapter.Holder>() {

    class Holder(val binding: ItemCalendarDayBinding) : RecyclerView.ViewHolder(binding.root)

    private var cells: List<CalendarCell> = emptyList()

    @SuppressLint("NotifyDataSetChanged")
    fun submit(newCells: List<CalendarCell>) {
        cells = newCells
        notifyDataSetChanged()
    }

    override fun getItemCount() = cells.size

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) =
        Holder(ItemCalendarDayBinding.inflate(LayoutInflater.from(parent.context), parent, false))

    override fun onBindViewHolder(holder: Holder, position: Int) {
        val cell = cells[position]
        val textView = holder.binding.tvDay
        val day = cell.day
        if (day == null) {
            textView.visibility = View.INVISIBLE
            textView.setOnClickListener(null)
            textView.isClickable = false
            return
        }
        val locale = textView.resources.configuration.locales[0]
        textView.visibility = View.VISIBLE
        textView.text = day.dayOfMonth.toString()
        textView.isEnabled = cell.enabled
        textView.isSelected = cell.selected
        textView.contentDescription = day.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.FULL).withLocale(locale))
        textView.setOnClickListener { onDayClick(day) }
    }
}