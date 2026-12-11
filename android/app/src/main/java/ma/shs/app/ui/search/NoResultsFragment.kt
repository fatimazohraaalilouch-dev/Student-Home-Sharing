package ma.shs.app.ui.search

import android.os.Bundle
import android.view.View
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.hilt.navigation.fragment.hiltNavGraphViewModels
import androidx.navigation.fragment.findNavController
import com.google.android.material.chip.Chip
import dagger.hilt.android.AndroidEntryPoint
import ma.shs.app.R
import ma.shs.app.databinding.FragmentNoResultsBinding
import ma.shs.app.ui.common.applyStatusBarInset
import ma.shs.app.ui.common.collectWhenStarted
import java.text.NumberFormat

/** Aucun résultat : critères actifs, assouplissement, accès à Copilot. */
@AndroidEntryPoint
class NoResultsFragment : Fragment(R.layout.fragment_no_results) {

    private val viewModel: SearchFiltersViewModel by hiltNavGraphViewModels(R.id.nav_tenant)
    private var _binding: FragmentNoResultsBinding? = null
    private val binding get() = _binding!!

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        _binding = FragmentNoResultsBinding.bind(view)
        binding.root.applyStatusBarInset()

        binding.btnEditFilters.setOnClickListener { findNavController().navigate(R.id.action_empty_to_filters) }
        binding.btnWiden.setOnClickListener {
            widenedDistanceKm(viewModel.filters.value.maxDistanceKm)?.let { km ->
                viewModel.update { it.copy(maxDistanceKm = km) }
                findNavController().navigate(R.id.action_empty_to_loading)
            }
        }
        binding.cardCopilot.setOnClickListener { findNavController().navigate(R.id.action_empty_to_copilot) }

        collectWhenStarted(viewModel.filters) { f ->
            val group = binding.cgCriteria
            group.removeAllViews()
            val nf = NumberFormat.getIntegerInstance()
            val km = NumberFormat.getNumberInstance().apply { maximumFractionDigits = 1 }
            listOf(
                getString(R.string.search_chip_budget, nf.format(f.budgetMax)),
                getString(R.string.search_chip_distance, km.format(f.maxDistanceKm))
            ).forEach { label ->
                val chip = layoutInflater.inflate(R.layout.item_chip_filter, group, false) as Chip
                chip.text = label
                chip.isChecked = true
                chip.isCheckable = false
                group.addView(chip)
            }
            // Le libellé suit le rayon actuel ; le bouton disparaît quand le rayon est déjà au maximum
            val widenKm = widenedDistanceKm(f.maxDistanceKm)
            binding.btnWiden.isVisible = widenKm != null
            if (widenKm != null) {
                binding.btnWiden.text =
                    getString(R.string.search_empty_widen, NumberFormat.getNumberInstance().format(widenKm))
            }
        }
    }

    override fun onDestroyView() {
        _binding = null
        super.onDestroyView()
    }
}
