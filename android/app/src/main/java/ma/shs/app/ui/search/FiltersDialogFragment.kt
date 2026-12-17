package ma.shs.app.ui.search

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.hilt.navigation.fragment.hiltNavGraphViewModels
import androidx.navigation.fragment.findNavController
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.bottomsheet.BottomSheetDialogFragment
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import com.google.android.material.datepicker.MaterialDatePicker
import dagger.hilt.android.AndroidEntryPoint
import ma.shs.app.R
import ma.shs.app.databinding.FragmentFiltersBinding
import ma.shs.app.ui.common.collectWhenStarted
import ma.shs.app.ui.profile.Amenity
import ma.shs.app.ui.profile.ListingType
import ma.shs.app.ui.profile.TenantProfileDraft
import java.text.NumberFormat
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/** Filtres : feuille par-dessus Explorer. « Afficher » lance la recherche (Chargement). */
@AndroidEntryPoint
class FiltersDialogFragment : BottomSheetDialogFragment() {

    private val viewModel: SearchViewModel by hiltNavGraphViewModels(R.id.nav_tenant)
    private var _binding: FragmentFiltersBinding? = null
    private val binding get() = _binding!!

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View =
        inflater.inflate(R.layout.fragment_filters, container, false)

    override fun onStart() {
        super.onStart()
        (dialog as? BottomSheetDialog)?.behavior?.apply {
            state = BottomSheetBehavior.STATE_EXPANDED
            skipCollapsed = true
        }
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        _binding = FragmentFiltersBinding.bind(view)

        binding.sliderBudget.apply {
            valueFrom = TenantProfileDraft.BUDGET_MIN.toFloat()
            valueTo = TenantProfileDraft.BUDGET_MAX.toFloat()
            stepSize = BUDGET_STEP
            addOnChangeListener { slider, _, fromUser ->
                if (fromUser) {
                    viewModel.update {
                        it.copy(budgetMin = slider.values[0].toInt(), budgetMax = slider.values[1].toInt())
                    }
                }
            }
        }
        binding.sliderDistance.apply {
            valueFrom = TenantProfileDraft.DISTANCE_MIN_KM
            valueTo = TenantProfileDraft.DISTANCE_MAX_KM
            stepSize = DISTANCE_STEP
            addOnChangeListener { _, value, fromUser ->
                if (fromUser) viewModel.update { it.copy(maxDistanceKm = value) }
            }
        }

        binding.btnClose.setOnClickListener { dismiss() }
        binding.btnReset.setOnClickListener {
            viewModel.reset()
            bindControls(viewModel.filters.value)
        }
        binding.btnApply.setOnClickListener { findNavController().navigate(R.id.action_filters_to_loading) }

        binding.etAvailable.setOnClickListener { pickDate() }
        binding.tilAvailable.setEndIconOnClickListener {
            viewModel.update { it.copy(availableFrom = null) }
        }

        bindControls(viewModel.filters.value)
        collectWhenStarted(viewModel.filters) { renderSummary(it) }
        collectWhenStarted(viewModel.previewTotal) { renderApplyCount(it) }
    }

    /** Pose l'état courant sur les contrôles (au départ et après « Réinitialiser »). */
    private fun bindControls(f: SearchFilters) {
        binding.sliderBudget.values = listOf(f.budgetMin.toFloat(), f.budgetMax.toFloat())
        binding.sliderDistance.value = f.maxDistanceKm

        fill(binding.cgTypes, TYPE_ORDER.associateWith { typeLabel(it) }, f.types) { type ->
            viewModel.update { cur ->
                cur.copy(types = if (type in cur.types) cur.types - type else cur.types + type)
            }
        }
        fill(binding.cgAmenities, AMENITY_ORDER.associateWith { amenityLabel(it) }, f.amenities) { a ->
            viewModel.update { cur ->
                cur.copy(amenities = if (a in cur.amenities) cur.amenities - a else cur.amenities + a)
            }
        }

        binding.switchFurnished.setOnCheckedChangeListener(null)
        binding.switchFurnished.isChecked = f.furnished
        binding.switchFurnished.setOnCheckedChangeListener { _, checked ->
            viewModel.update { it.copy(furnished = checked) }
        }

        binding.cgSort.removeAllViews()
        SortOrder.entries.forEach { sort ->
            val chip = newChip(binding.cgSort, sortLabel(sort))
            chip.isChecked = sort == f.sort
            chip.setOnClickListener { viewModel.update { it.copy(sort = sort) } }
        }
    }

    /** Textes qui dépendent des critères : valeurs des curseurs, date, bouton « Afficher les N logements ». */
    private fun renderSummary(f: SearchFilters) {
        val nf = NumberFormat.getIntegerInstance()
        binding.tvBudget.text = getString(R.string.search_filters_budget, nf.format(f.budgetMin), nf.format(f.budgetMax))
        binding.tvDistance.text = getString(
            R.string.search_filters_distance,
            NumberFormat.getNumberInstance().apply { maximumFractionDigits = 1 }.format(f.maxDistanceKm)
        )
        binding.etAvailable.setText(
            f.availableFrom?.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.LONG)).orEmpty()
        )
        binding.tilAvailable.isEndIconVisible = f.availableFrom != null

    }

    /** Nombre de logements renvoyé par l'API pour les critères en cours (null : pas encore connu). */
    private fun renderApplyCount(count: Int?) {
        // 0 : le pluriel français prend la forme du singulier (« Afficher le logement »), d'où une chaîne à part
        binding.btnApply.text = when (count) {
            null -> getString(R.string.search_filters_apply_unknown)
            0 -> getString(R.string.search_filters_apply_none)
            else -> resources.getQuantityString(R.plurals.search_filters_apply, count, count)
        }
    }

    private fun pickDate() {
        val current = viewModel.filters.value.availableFrom ?: LocalDate.now()
        val picker = MaterialDatePicker.Builder.datePicker()
            .setTitleText(R.string.search_filters_available)
            .setSelection(current.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli())
            .build()
        picker.addOnPositiveButtonClickListener { millis ->
            val date = java.time.Instant.ofEpochMilli(millis).atZone(ZoneOffset.UTC).toLocalDate()
            viewModel.update { it.copy(availableFrom = date) }
        }
        picker.show(childFragmentManager, TAG_DATE)
    }

    private fun newChip(group: ChipGroup, label: Int): Chip {
        val chip = layoutInflater.inflate(R.layout.item_chip_filter, group, false) as Chip
        chip.setText(label)
        group.addView(chip)
        return chip
    }

    private fun <T> fill(group: ChipGroup, labels: Map<T, Int>, selected: Set<T>, onToggle: (T) -> Unit) {
        group.removeAllViews()
        labels.forEach { (value, label) ->
            val chip = newChip(group, label)
            chip.isChecked = value in selected
            chip.setOnCheckedChangeListener { _, _ -> onToggle(value) }
        }
    }

    override fun onDestroyView() {
        _binding = null
        super.onDestroyView()
    }

    private companion object {
        const val BUDGET_STEP = 50f
        const val DISTANCE_STEP = 0.5f
        const val TAG_DATE = "filters_date"
        val TYPE_ORDER = listOf(ListingType.SHARED_ROOM, ListingType.STUDIO, ListingType.ROOM, ListingType.APARTMENT)
        val AMENITY_ORDER = listOf(
            Amenity.WIFI, Amenity.HOT_WATER, Amenity.KITCHEN, Amenity.WASHER, Amenity.DESK, Amenity.AIR_CONDITIONING
        )
    }
}
