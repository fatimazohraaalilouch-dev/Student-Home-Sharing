package ma.shs.app.ui.booking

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
import ma.shs.app.databinding.FragmentOwnerBookingRequestsBinding
import ma.shs.app.ui.common.collectWhenStarted

/** Demandes reçues par le propriétaire. */
@AndroidEntryPoint
class OwnerBookingRequestsFragment : Fragment(R.layout.fragment_owner_booking_requests) {

    private val viewModel: OwnerBookingRequestsViewModel by viewModels()
    private var _binding: FragmentOwnerBookingRequestsBinding? = null
    private val binding get() = _binding!!
    private val adapter = OwnerBookingRequestsAdapter(
        onAccept = { viewModel.accept(it.id) },
        onRefuse = { viewModel.refuse(it.id) },
        onRefresh = { viewModel.refresh() }
    )

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        _binding = FragmentOwnerBookingRequestsBinding.bind(view)
        binding.rvRequests.adapter = adapter
        binding.btnRetry.setOnClickListener { viewModel.refresh() }
        binding.btnViewListings.setOnClickListener { findNavController().navigate(R.id.ownerListingsFragment) }

        collectWhenStarted(viewModel.uiState) { render(it) }
    }

    private fun render(uiState: OwnerBookingRequestsUiState) = with(binding) {
        val state = uiState.loadState
        val conflict = uiState.conflict
        val shown = conflict?.let { listOf(it.requested) } ?: uiState.filteredBookings

        tvTitle.setText(if (conflict == null) R.string.owner_nav_requests else R.string.owner_requests_conflict_title)
        progress.isVisible = state is UiState.Loading
        groupError.isVisible = state is UiState.Error && conflict == null
        cgFilters.isVisible = conflict == null && (state is UiState.Content || state is UiState.Empty)
        groupEmpty.isVisible = conflict == null && (state is UiState.Empty || state is UiState.Content && shown.isEmpty())
        rvRequests.isVisible = conflict != null || state is UiState.Content && shown.isNotEmpty()
        val noRequests = state is UiState.Empty && conflict == null
        tvEmptyHint.isVisible = noRequests
        btnViewListings.isVisible = noRequests
        tvActionError.isVisible = uiState.actionError != null
        uiState.actionError?.let { tvActionError.text = it.toText(requireContext()) }
        adapter.setConflict(conflict)
        adapter.setActionInProgress(uiState.actionInProgressId)
        adapter.submitList(shown)

        when (state) {
            UiState.Loading -> Unit
            is UiState.Content -> if (shown.isEmpty()) tvEmpty.setText(R.string.owner_requests_filter_empty)
            UiState.Empty -> tvEmpty.setText(R.string.owner_requests_empty_title)
            is UiState.Error -> tvError.text = state.error.toText(requireContext())
        }
        renderFilters(uiState)
    }

    private fun renderFilters(uiState: OwnerBookingRequestsUiState) {
        val group = binding.cgFilters
        group.removeAllViews()
        OwnerBookingCategory.ORDER.forEach { filter ->
            val count = uiState.counts[filter] ?: 0
            val chip = layoutInflater.inflate(R.layout.item_chip_filter, group, false) as Chip
            chip.text = getString(R.string.owner_filter_with_count, getString(labelOf(filter)), count)
            chip.isChecked = filter == uiState.selectedCategory
            chip.setOnClickListener { viewModel.setFilter(filter) }
            group.addView(chip)
        }
    }

    private fun labelOf(filter: OwnerBookingCategory) = when (filter) {
        OwnerBookingCategory.PENDING -> R.string.owner_requests_filter_pending
        OwnerBookingCategory.ACCEPTED -> R.string.owner_requests_filter_accepted
        OwnerBookingCategory.REFUSED -> R.string.owner_requests_filter_refused
        OwnerBookingCategory.HISTORY -> R.string.owner_requests_filter_history
    }

    override fun onDestroyView() {
        binding.rvRequests.adapter = null
        _binding = null
        super.onDestroyView()
    }
}