package ma.shs.app.ui.owner.listings

import android.os.Bundle
import android.view.View
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.navigation.fragment.findNavController
import com.google.android.material.chip.Chip
import dagger.hilt.android.AndroidEntryPoint
import ma.shs.app.R
import ma.shs.app.common.UiState
import ma.shs.app.common.toText
import ma.shs.app.databinding.FragmentMyListingsBinding
import ma.shs.app.ui.common.collectWhenStarted

/** Mes annonces (S2-A4) : liste, filtres par statut, état vide, bouton « + Publier ». */
@AndroidEntryPoint
class MyListingsFragment : Fragment(R.layout.fragment_my_listings) {

    private val vm: MyListingsViewModel by viewModels()
    private var _binding: FragmentMyListingsBinding? = null
    private val binding get() = _binding!!

    // TODO S3-A4 : ouvrir « Gestion · publiée / en attente / suspendue » (maquettes Gestion · …)
    private val adapter = MyListingAdapter { }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        _binding = FragmentMyListingsBinding.bind(view)
        binding.rvListings.adapter = adapter
        binding.fabPublish.setOnClickListener { findNavController().navigate(R.id.action_global_publish) }
        binding.btnRetry.setOnClickListener { vm.refresh() }

        collectWhenStarted(vm.state) { render() }
        collectWhenStarted(vm.filter) { render() }
    }

    override fun onStart() {
        super.onStart()
        vm.refreshQuietly() // retour de la publication : la nouvelle annonce apparaît
    }

    private fun render() = with(binding) {
        val state = vm.state.value
        val filter = vm.filter.value
        val all = (state as? UiState.Content)?.data.orEmpty()
        val shown = MyListingsFilter.apply(all, filter)

        progress.isVisible = state is UiState.Loading
        groupError.isVisible = state is UiState.Error
        groupEmpty.isVisible = state is UiState.Empty
        tvFilterEmpty.isVisible = state is UiState.Content && shown.isEmpty()
        rvListings.isVisible = state is UiState.Content && shown.isNotEmpty()
        adapter.submitList(shown)

        if (state is UiState.Error) tvError.text = state.error.toText(requireContext())

        chipCount.isVisible = state is UiState.Content
        if (state is UiState.Content) {
            chipCount.text = resources.getQuantityString(R.plurals.owner_listings_count, all.size, all.size)
        }
        renderFilters(all, filter)
    }

    private fun renderFilters(all: List<MyListingUi>, selected: OwnerListingStatus?) {
        val group = binding.cgFilters
        group.removeAllViews()
        MyListingsFilter.ORDER.forEach { status ->
            val count = MyListingsFilter.count(all, status)
            val label = getString(labelOf(status))
            val chip = layoutInflater.inflate(R.layout.item_chip_filter, group, false) as Chip
            chip.text = if (status == null || count > 0) getString(R.string.owner_filter_with_count, label, count) else label
            chip.isChecked = status == selected
            chip.setOnClickListener { vm.setFilter(status) }
            group.addView(chip)
        }
    }

    private fun labelOf(status: OwnerListingStatus?) = when (status) {
        null -> R.string.owner_filter_all
        OwnerListingStatus.PUBLISHED -> R.string.owner_status_published
        OwnerListingStatus.DRAFT -> R.string.owner_status_draft
        OwnerListingStatus.UNDER_REVIEW -> R.string.owner_status_review
        OwnerListingStatus.ON_HOLD -> R.string.owner_status_hold
        OwnerListingStatus.SUSPENDED -> R.string.owner_status_suspended
    }

    override fun onDestroyView() { binding.rvListings.adapter = null; _binding = null; super.onDestroyView() }
}
