package ma.shs.app.ui.search

import android.os.Bundle
import android.view.View
import androidx.fragment.app.Fragment
import androidx.core.os.bundleOf
import androidx.core.view.isVisible
import androidx.hilt.navigation.fragment.hiltNavGraphViewModels
import androidx.navigation.fragment.findNavController
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.snackbar.Snackbar
import dagger.hilt.android.AndroidEntryPoint
import ma.shs.app.R
import ma.shs.app.common.UiState
import ma.shs.app.databinding.FragmentResultsBinding
import ma.shs.app.ui.common.applyStatusBarInset
import ma.shs.app.ui.common.collectWhenStarted
import ma.shs.app.ui.listing.ListingDetailViewModel

/** Résultats : liste classée, avec accès à la carte. Un critère assoupli par le serveur ouvre Alternatives proches. */
@AndroidEntryPoint
class ResultsFragment : Fragment(R.layout.fragment_results) {

    private val viewModel: SearchViewModel by hiltNavGraphViewModels(R.id.nav_tenant)
    private var _binding: FragmentResultsBinding? = null
    private val binding get() = _binding!!

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        _binding = FragmentResultsBinding.bind(view)
        binding.root.applyStatusBarInset()

        val adapter = ListingAdapter(
            onOpen = {
                findNavController().navigate(
                    R.id.action_results_to_detail,
                    bundleOf(ListingDetailViewModel.ARG_LISTING_ID to it.id)
                )
            },
            onToggleFavorite = { viewModel.toggleFavorite(it.id) },
            footerText = R.string.search_results_note
        )
        val layoutManager = LinearLayoutManager(requireContext())
        binding.rvResults.layoutManager = layoutManager
        binding.rvResults.adapter = adapter
        // Défilement infini : on demande la page suivante quand il reste quelques cartes avant la fin
        binding.rvResults.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) {
                if (dy > 0 && layoutManager.findLastVisibleItemPosition() >= adapter.itemCount - LOAD_MORE_MARGIN) {
                    viewModel.loadMore()
                }
            }
        })
        binding.errorBox.btnRetry.setOnClickListener { viewModel.refresh() }

        binding.chipSort.isChecked = true
        binding.chipSort.isCheckable = false
        binding.chipFilters.isCheckable = false
        binding.chipMap.isCheckable = false
        binding.chipMap.setOnClickListener { findNavController().navigate(R.id.action_results_to_map) }
        val openFilters = View.OnClickListener { findNavController().navigate(R.id.action_results_to_filters) }
        binding.chipSort.setOnClickListener(openFilters)
        binding.chipFilters.setOnClickListener(openFilters)

        collectWhenStarted(viewModel.state) { state ->
            val box = binding.errorBox
            binding.progress.isVisible = state is UiState.Loading
            binding.rvResults.isVisible = state is UiState.Content
            box.root.isVisible = state is UiState.Error
            when (state) {
                is UiState.Content -> {
                    // Critère assoupli par le serveur (ex. : relance après « Réessayer ») : écran dédié
                    if (state.data.relaxed != null) {
                        findNavController().navigate(R.id.action_results_to_alternatives)
                        return@collectWhenStarted
                    }
                    adapter.submitList(state.data.items)
                    binding.tvCount.text =
                        resources.getQuantityString(R.plurals.search_results_count, state.data.total, state.data.total)
                }
                UiState.Loading -> Unit
                // Plus aucun résultat (filtres modifiés ailleurs) : on passe à l'écran dédié
                UiState.Empty -> findNavController().navigate(R.id.action_results_to_empty)
                is UiState.Error -> {
                    binding.tvCount.text = ""
                    box.tvError.setText(state.error.searchMessage())
                }
            }
        }
        collectWhenStarted(viewModel.favoriteErrors) {
            Snackbar.make(binding.root, R.string.search_favorite_error, Snackbar.LENGTH_SHORT).show()
        }
        collectWhenStarted(viewModel.filters) { f ->
            binding.chipSort.setText(sortLabel(f.sort))
            binding.chipFilters.text = getString(R.string.search_chip_filters_count, f.activeCount)
        }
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
        const val LOAD_MORE_MARGIN = 5
    }
}

internal fun sortLabel(sort: SortOrder) = when (sort) {
    SortOrder.COMPATIBILITY -> R.string.search_sort_compatibility
    SortOrder.PRICE -> R.string.search_sort_price
    SortOrder.DISTANCE -> R.string.search_sort_distance
}
