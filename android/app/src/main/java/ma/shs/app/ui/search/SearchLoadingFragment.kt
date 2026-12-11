package ma.shs.app.ui.search

import android.os.Bundle
import android.view.View
import androidx.fragment.app.Fragment
import androidx.hilt.navigation.fragment.hiltNavGraphViewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.navigation.fragment.findNavController
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import ma.shs.app.R
import ma.shs.app.databinding.FragmentSearchLoadingBinding
import ma.shs.app.ui.common.applyStatusBarInset

/**
 * Chargement : squelette puis Résultats ou Aucun résultat.
 * TODO(S2-B4) : remplacer la pause par l'état Loading du SearchViewModel (UiState).
 */
@AndroidEntryPoint
class SearchLoadingFragment : Fragment(R.layout.fragment_search_loading) {

    private val viewModel: SearchFiltersViewModel by hiltNavGraphViewModels(R.id.nav_tenant)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        FragmentSearchLoadingBinding.bind(view).root.applyStatusBarInset()

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                delay(LOADING_MS)
                val nav = findNavController()
                if (nav.currentDestination?.id != R.id.searchLoadingFragment) return@repeatOnLifecycle
                nav.navigate(
                    if (viewModel.results.value.isEmpty()) R.id.action_loading_to_empty
                    else R.id.action_loading_to_results
                )
            }
        }
    }

    private companion object {
        const val LOADING_MS = 1_000L
    }
}
