package ma.shs.app.ui.listing

import android.os.Bundle
import android.view.View
import androidx.core.os.bundleOf
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.navigation.fragment.findNavController
import androidx.recyclerview.widget.LinearLayoutManager
import com.google.android.material.snackbar.Snackbar
import dagger.hilt.android.AndroidEntryPoint
import ma.shs.app.R
import ma.shs.app.common.UiState
import ma.shs.app.databinding.FragmentFavoritesBinding
import ma.shs.app.ui.common.applyStatusBarInset
import ma.shs.app.ui.common.collectWhenStarted
import ma.shs.app.ui.search.ListingAdapter
import ma.shs.app.ui.search.searchMessage

/** Tenant · Favoris : liste des annonces enregistrées, ou état vide avec accès à Explorer. */
@AndroidEntryPoint
class FavoritesFragment : Fragment(R.layout.fragment_favorites) {

    private val viewModel: FavoritesViewModel by viewModels()
    private var _binding: FragmentFavoritesBinding? = null
    private val binding get() = _binding!!

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        _binding = FragmentFavoritesBinding.bind(view)
        binding.root.applyStatusBarInset()

        val adapter = ListingAdapter(
            onOpen = {
                findNavController().navigate(
                    R.id.action_favorites_to_detail,
                    bundleOf(ListingDetailViewModel.ARG_LISTING_ID to it.id)
                )
            },
            // Sur cet écran, le cœur est toujours plein : le toucher retire la carte de la liste
            onToggleFavorite = { viewModel.remove(it.id) },
            footerText = R.string.favorites_footer
        )
        binding.rvFavorites.layoutManager = LinearLayoutManager(requireContext())
        binding.rvFavorites.adapter = adapter

        binding.btnExplore.setOnClickListener { findNavController().navigate(R.id.action_favorites_to_explore) }
        binding.errorBox.btnRetry.setOnClickListener { viewModel.refresh() }

        collectWhenStarted(viewModel.state) { state ->
            binding.progress.isVisible = state is UiState.Loading
            binding.rvFavorites.isVisible = state is UiState.Content
            binding.boxEmpty.isVisible = state is UiState.Empty
            binding.errorBox.root.isVisible = state is UiState.Error
            when (state) {
                is UiState.Content -> {
                    adapter.submitList(state.data)
                    binding.tvSubtitle.text = resources.getQuantityString(
                        R.plurals.favorites_subtitle, state.data.size, state.data.size
                    )
                }
                UiState.Empty -> {
                    adapter.submitList(emptyList())
                    binding.tvSubtitle.setText(R.string.favorites_subtitle_empty)
                }
                is UiState.Error -> {
                    binding.tvSubtitle.text = ""
                    binding.errorBox.tvError.setText(state.error.searchMessage())
                }
                UiState.Loading -> Unit
            }
        }
        collectWhenStarted(viewModel.errors) {
            Snackbar.make(binding.root, R.string.search_favorite_error, Snackbar.LENGTH_SHORT).show()
        }
    }

    /** Un favori a pu être ajouté ou retiré depuis le détail : on recharge à chaque retour sur l'écran. */
    override fun onStart() {
        super.onStart()
        viewModel.refresh()
    }

    override fun onDestroyView() {
        _binding = null
        super.onDestroyView()
    }
}
