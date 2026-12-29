package ma.shs.app.ui.search

import android.os.Bundle
import android.view.View
import androidx.fragment.app.Fragment
import androidx.core.os.bundleOf
import androidx.core.view.isVisible
import androidx.hilt.navigation.fragment.hiltNavGraphViewModels
import androidx.navigation.fragment.findNavController
import androidx.recyclerview.widget.LinearLayoutManager
import com.google.android.material.chip.Chip
import com.google.android.material.snackbar.Snackbar
import dagger.hilt.android.AndroidEntryPoint
import ma.shs.app.R
import ma.shs.app.common.UiState
import ma.shs.app.databinding.FragmentExploreBinding
import ma.shs.app.ui.common.applyStatusBarInset
import ma.shs.app.ui.common.collectWhenStarted
import ma.shs.app.ui.listing.ListingDetailViewModel
import ma.shs.app.ui.profile.Amenity
import ma.shs.app.ui.profile.ListingType
import java.text.NumberFormat

/** Explorer · Accueil : Copilot, critères actifs et annonces recommandées. */
@AndroidEntryPoint
class ExploreFragment : Fragment(R.layout.fragment_explore) {

    private val viewModel: SearchViewModel by hiltNavGraphViewModels(R.id.nav_tenant)
    private var _binding: FragmentExploreBinding? = null
    private val binding get() = _binding!!

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        _binding = FragmentExploreBinding.bind(view)
        binding.root.applyStatusBarInset()

        val adapter = ListingAdapter(
            onOpen = {
                findNavController().navigate(
                    R.id.action_explore_to_detail,
                    bundleOf(ListingDetailViewModel.ARG_LISTING_ID to it.id)
                )
            },
            onToggleFavorite = { viewModel.toggleFavorite(it.id) }
        )
        binding.rvRecommended.layoutManager = LinearLayoutManager(requireContext())
        binding.rvRecommended.adapter = adapter

        binding.cardCopilot.setOnClickListener { findNavController().navigate(R.id.action_explore_to_messages) }

        binding.errorBox.btnRetry.setOnClickListener { viewModel.refresh() }

        collectWhenStarted(viewModel.state) { render(it, adapter) }
        collectWhenStarted(viewModel.filters) { renderSummary(it) }
        collectWhenStarted(viewModel.favoriteErrors) {
            Snackbar.make(binding.root, R.string.search_favorite_error, Snackbar.LENGTH_SHORT).show()
        }
    }

    /** Les 3 premières annonces du classement, ou le chargement, ou un message avec « Réessayer ». */
    private fun render(state: UiState<SearchContent>, adapter: ListingAdapter) {
        val box = binding.errorBox
        binding.progress.isVisible = state is UiState.Loading
        val onlyRelaxed = state is UiState.Content && state.data.relaxed != null
        box.root.isVisible = state is UiState.Error || state is UiState.Empty || onlyRelaxed
        box.btnRetry.isVisible = state is UiState.Error
        when (state) {
            // Un critère assoupli (hors budget ou hors rayon) n'est pas une recommandation : elle est dans Alternatives proches
            is UiState.Content -> {
                adapter.submitList(
                    if (state.data.relaxed != null) emptyList() else state.data.items.take(RECOMMENDED_COUNT)
                )
                if (state.data.relaxed != null) box.tvError.setText(R.string.search_explore_empty)
            }
            UiState.Loading -> Unit // on garde les cartes déjà affichées pendant le rechargement
            UiState.Empty -> {
                adapter.submitList(emptyList())
                box.tvError.setText(R.string.search_explore_empty)
            }
            is UiState.Error -> {
                adapter.submitList(emptyList())
                box.tvError.setText(state.error.searchMessage())
            }
        }
    }

    /** Critères actifs (cochés), puis « Filtres », « Liste » et « Carte ». */
    private fun renderSummary(f: SearchFilters) {
        val group = binding.cgSummary
        group.removeAllViews()
        val nf = NumberFormat.getIntegerInstance()

        addChip(getString(R.string.search_chip_budget, nf.format(f.budgetMax)), checked = true)
        addChip(getString(R.string.search_chip_distance, NumberFormat.getNumberInstance().apply {
            maximumFractionDigits = 1
        }.format(f.maxDistanceKm)), checked = true)
        f.types.forEach { addChip(getString(typeLabel(it)), checked = true) }
        f.amenities.forEach { addChip(getString(amenityLabel(it)), checked = true) }
        if (f.furnished) addChip(getString(R.string.search_chip_furnished), checked = true)

        val filters = addChip(
            if (f.activeCount > 0) getString(R.string.search_chip_filters_count, f.activeCount)
            else getString(R.string.search_chip_filters),
            checked = false
        )
        filters.setOnClickListener { findNavController().navigate(R.id.action_explore_to_filters) }
        addChip(getString(R.string.search_chip_list), checked = false)
            .setOnClickListener { findNavController().navigate(R.id.action_explore_to_results) }
        addChip(getString(R.string.search_chip_map), checked = false)
            .setOnClickListener { findNavController().navigate(R.id.action_explore_to_map) }
    }

    private fun addChip(label: String, checked: Boolean): Chip {
        val chip = layoutInflater.inflate(R.layout.item_chip_filter, binding.cgSummary, false) as Chip
        chip.text = label
        chip.isChecked = checked
        chip.isCheckable = false // une puce non cochable garde son état « coché »
        binding.cgSummary.addView(chip)
        return chip
    }

    override fun onStart() {
        super.onStart()
        viewModel.reloadFavorites()
    }

    override fun onDestroyView() {
        _binding = null
        super.onDestroyView()
    }

    private companion object {
        const val RECOMMENDED_COUNT = 3
    }
}

internal fun typeLabel(type: ListingType) = when (type) {
    ListingType.SHARED_ROOM -> R.string.search_type_shared_room
    ListingType.STUDIO -> R.string.search_type_studio
    ListingType.ROOM -> R.string.search_type_room
    ListingType.APARTMENT -> R.string.search_type_apartment
}

internal fun amenityLabel(amenity: Amenity) = when (amenity) {
    Amenity.WIFI -> R.string.search_amenity_wifi
    Amenity.HOT_WATER -> R.string.search_amenity_hot_water
    Amenity.KITCHEN -> R.string.search_amenity_kitchen
    Amenity.WASHER -> R.string.search_amenity_washer
    Amenity.DESK -> R.string.search_amenity_desk
    Amenity.AIR_CONDITIONING -> R.string.search_amenity_air_conditioning
}
