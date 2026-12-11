package ma.shs.app.ui.search

import android.os.Bundle
import android.view.View
import androidx.fragment.app.Fragment
import androidx.hilt.navigation.fragment.hiltNavGraphViewModels
import androidx.navigation.fragment.findNavController
import androidx.recyclerview.widget.LinearLayoutManager
import dagger.hilt.android.AndroidEntryPoint
import ma.shs.app.R
import ma.shs.app.databinding.FragmentResultsBinding
import ma.shs.app.ui.common.applyStatusBarInset
import ma.shs.app.ui.common.collectWhenStarted

/** Résultats : liste classée. Le bouton Carte arrive avec S3-B3. */
@AndroidEntryPoint
class ResultsFragment : Fragment(R.layout.fragment_results) {

    private val viewModel: SearchFiltersViewModel by hiltNavGraphViewModels(R.id.nav_tenant)
    private var _binding: FragmentResultsBinding? = null
    private val binding get() = _binding!!

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        _binding = FragmentResultsBinding.bind(view)
        binding.root.applyStatusBarInset()

        val adapter = ListingAdapter(
            onOpen = { /* TODO(S2-B4) : Détail de l'annonce */ },
            onToggleFavorite = { viewModel.toggleFavorite(it.id) },
            footerText = R.string.search_results_note
        )
        binding.rvResults.layoutManager = LinearLayoutManager(requireContext())
        binding.rvResults.adapter = adapter

        binding.chipSort.isChecked = true
        binding.chipSort.isCheckable = false
        binding.chipFilters.isCheckable = false
        val openFilters = View.OnClickListener { findNavController().navigate(R.id.action_results_to_filters) }
        binding.chipSort.setOnClickListener(openFilters)
        binding.chipFilters.setOnClickListener(openFilters)

        collectWhenStarted(viewModel.results) { items ->
            adapter.submitList(items)
            binding.tvCount.text = resources.getQuantityString(R.plurals.search_results_count, items.size, items.size)
        }
        collectWhenStarted(viewModel.filters) { f ->
            binding.chipSort.setText(sortLabel(f.sort))
            binding.chipFilters.text = getString(R.string.search_chip_filters_count, f.activeCount)
        }
    }

    override fun onDestroyView() {
        _binding = null
        super.onDestroyView()
    }
}

internal fun sortLabel(sort: SortOrder) = when (sort) {
    SortOrder.COMPATIBILITY -> R.string.search_sort_compatibility
    SortOrder.PRICE -> R.string.search_sort_price
    SortOrder.DISTANCE -> R.string.search_sort_distance
}
