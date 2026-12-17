package ma.shs.app.ui.search

import android.os.Bundle
import android.view.View
import androidx.core.os.bundleOf
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.hilt.navigation.fragment.hiltNavGraphViewModels
import androidx.navigation.fragment.findNavController
import androidx.recyclerview.widget.LinearLayoutManager
import com.google.android.material.chip.Chip
import com.google.android.material.snackbar.Snackbar
import dagger.hilt.android.AndroidEntryPoint
import ma.shs.app.R
import ma.shs.app.common.UiState
import ma.shs.app.databinding.FragmentAlternativesBinding
import ma.shs.app.ui.common.applyStatusBarInset
import ma.shs.app.ui.common.collectWhenStarted
import ma.shs.app.ui.listing.ListingDetailViewModel
import java.text.NumberFormat
import kotlin.math.roundToInt

/** Budget que le serveur utilise quand il assouplit le budget : +10 %, arrondi au dirham. */
internal fun relaxedBudget(budgetMax: Int): Int = (budgetMax * RELAXED_BUDGET_FACTOR).roundToInt()

/** Rayon que le serveur utilise quand il assouplit la distance : +50 %. */
internal fun relaxedDistanceKm(maxDistanceKm: Float): Float = maxDistanceKm * RELAXED_DISTANCE_FACTOR

private const val RELAXED_BUDGET_FACTOR = 1.10
private const val RELAXED_DISTANCE_FACTOR = 1.5f

/**
 * Alternatives proches : le serveur n'a rien trouvé avec les critères demandés et en a assoupli un
 * (`relaxed` = BUDGET puis DISTANCE). On le dit clairement ; les critères de l'utilisateur ne sont jamais modifiés.
 */
@AndroidEntryPoint
class AlternativesFragment : Fragment(R.layout.fragment_alternatives) {

    private val viewModel: SearchViewModel by hiltNavGraphViewModels(R.id.nav_tenant)
    private var _binding: FragmentAlternativesBinding? = null
    private val binding get() = _binding!!

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        _binding = FragmentAlternativesBinding.bind(view)
        binding.root.applyStatusBarInset()

        val adapter = ListingAdapter(
            onOpen = {
                findNavController().navigate(
                    R.id.action_alternatives_to_detail,
                    bundleOf(ListingDetailViewModel.ARG_LISTING_ID to it.id)
                )
            },
            onToggleFavorite = { viewModel.toggleFavorite(it.id) },
            footerText = R.string.alt_footer
        )
        binding.rvAlternatives.layoutManager = LinearLayoutManager(requireContext())
        binding.rvAlternatives.adapter = adapter
        binding.errorBox.btnRetry.setOnClickListener { viewModel.refresh() }

        collectWhenStarted(viewModel.state) { state ->
            binding.progress.isVisible = state is UiState.Loading
            binding.errorBox.root.isVisible = state is UiState.Error
            binding.rvAlternatives.isVisible = state is UiState.Content
            val nav = findNavController()
            if (nav.currentDestination?.id != R.id.alternativesFragment) return@collectWhenStarted
            when (state) {
                is UiState.Content -> {
                    // Les critères ont changé et la recherche n'a plus besoin d'assouplissement : retour aux Résultats
                    if (state.data.relaxed == null) nav.navigate(R.id.action_alternatives_to_results)
                    else adapter.submitList(state.data.items)
                }
                UiState.Empty -> nav.navigate(R.id.action_alternatives_to_empty)
                is UiState.Error -> {
                    binding.errorBox.tvError.setText(state.error.searchMessage())
                }
                UiState.Loading -> Unit
            }
        }
        collectWhenStarted(viewModel.favoriteErrors) {
            Snackbar.make(binding.root, R.string.search_favorite_error, Snackbar.LENGTH_SHORT).show()
        }
        // Le bandeau se calcule avec les critères demandés et le critère assoupli annoncé par le serveur
        collectWhenStarted(viewModel.filters) { renderBanner() }
        collectWhenStarted(viewModel.state) { renderBanner() }
    }

    private fun renderBanner() {
        val relaxed = (viewModel.state.value as? UiState.Content)?.data?.relaxed ?: return
        val f = viewModel.filters.value
        val integers = NumberFormat.getIntegerInstance()
        val decimals = NumberFormat.getNumberInstance().apply { maximumFractionDigits = 1 }

        val chips = mutableListOf(getString(R.string.alt_chip_budget, integers.format(relaxedBudget(f.budgetMax))))
        if (relaxed == RELAXED_DISTANCE) {
            binding.tvBannerTitle.setText(R.string.alt_banner_distance_title)
            binding.tvBannerBody.text = getString(R.string.alt_banner_distance_body, decimals.format(f.maxDistanceKm))
            chips += getString(R.string.alt_chip_distance, decimals.format(relaxedDistanceKm(f.maxDistanceKm)))
        } else {
            binding.tvBannerTitle.setText(R.string.alt_banner_budget_title)
            binding.tvBannerBody.text = getString(R.string.alt_banner_budget_body, integers.format(f.budgetMax))
        }

        val group = binding.cgRelaxed
        group.removeAllViews()
        chips.forEach { label ->
            val chip = layoutInflater.inflate(R.layout.item_chip_filter, group, false) as Chip
            chip.text = label
            chip.isChecked = true
            chip.isCheckable = false
            group.addView(chip)
        }
        val edit = layoutInflater.inflate(R.layout.item_chip_filter, group, false) as Chip
        edit.setText(R.string.alt_edit)
        edit.isCheckable = false
        edit.setOnClickListener { findNavController().navigate(R.id.action_alternatives_to_filters) }
        group.addView(edit)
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
        const val RELAXED_DISTANCE = "DISTANCE"
    }
}
