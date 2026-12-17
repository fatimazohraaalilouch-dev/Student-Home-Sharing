package ma.shs.app.ui.search

import android.os.Bundle
import android.view.View
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.hilt.navigation.fragment.hiltNavGraphViewModels
import androidx.navigation.fragment.findNavController
import dagger.hilt.android.AndroidEntryPoint
import ma.shs.app.R
import ma.shs.app.common.UiState
import ma.shs.app.databinding.FragmentSearchLoadingBinding
import ma.shs.app.ui.common.applyStatusBarInset
import ma.shs.app.ui.common.collectWhenStarted

/**
 * Chargement : squelette pendant l'appel à l'API, puis Résultats, Aucun résultat ou un message d'erreur.
 * La recherche part à l'ouverture de l'écran ; après une rotation elle n'est pas relancée.
 */
@AndroidEntryPoint
class SearchLoadingFragment : Fragment(R.layout.fragment_search_loading) {

    private val viewModel: SearchViewModel by hiltNavGraphViewModels(R.id.nav_tenant)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val binding = FragmentSearchLoadingBinding.bind(view)
        binding.root.applyStatusBarInset()
        binding.errorBox.btnRetry.setOnClickListener { viewModel.refresh() }

        // Avant de s'abonner : l'état passe à Loading tout de suite, on ne lit donc pas d'anciens résultats
        if (savedInstanceState == null) viewModel.refresh()

        collectWhenStarted(viewModel.state) { state ->
            binding.errorBox.root.isVisible = state is UiState.Error
            val nav = findNavController()
            if (nav.currentDestination?.id != R.id.searchLoadingFragment) return@collectWhenStarted
            when (state) {
                is UiState.Content -> nav.navigate(
                    if (state.data.relaxed != null) R.id.action_loading_to_alternatives
                    else R.id.action_loading_to_results
                )
                UiState.Empty -> nav.navigate(R.id.action_loading_to_empty)
                is UiState.Error -> binding.errorBox.tvError.setText(state.error.searchMessage())
                UiState.Loading -> Unit
            }
        }
    }
}
