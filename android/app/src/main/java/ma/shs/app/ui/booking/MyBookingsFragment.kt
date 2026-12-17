package ma.shs.app.ui.booking

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.navigation.fragment.findNavController
import dagger.hilt.android.AndroidEntryPoint
import ma.shs.app.R
import ma.shs.app.common.UiState
import ma.shs.app.common.toText
import ma.shs.app.data.booking.BookingDto
import ma.shs.app.data.booking.BookingScope
import ma.shs.app.databinding.FragmentMyBookingsBinding
import ma.shs.app.ui.common.collectWhenStarted

/** Mes réservations (En cours / Historique), ouvert depuis Profil par le lien profond shs://bookings. */
@AndroidEntryPoint
class MyBookingsFragment : Fragment() {
    private var _binding: FragmentMyBookingsBinding? = null
    private val binding get() = _binding!!
    private val viewModel: MyBookingsViewModel by viewModels()

    private val adapter = BookingsAdapter(
        onOpen = { findNavController().navigate(MyBookingsFragmentDirections.actionMyBookingsToDetail(it.id)) },
        onCancel = { findNavController().navigate(MyBookingsFragmentDirections.actionMyBookingsToCancel(it.id)) },
        onReview = { findNavController().navigate(MyBookingsFragmentDirections.actionMyBookingsToReview(it.id)) }
    )

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View =
        FragmentMyBookingsBinding.inflate(inflater, container, false).also { _binding = it }.root

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        binding.rvBookings.adapter = adapter
        binding.cgScope.check(
            if (viewModel.scope.value == BookingScope.ACTIVE) R.id.chip_active else R.id.chip_history
        )
        binding.cgScope.setOnCheckedStateChangeListener { _, ids ->
            when (ids.firstOrNull()) {
                R.id.chip_active -> viewModel.select(BookingScope.ACTIVE)
                R.id.chip_history -> viewModel.select(BookingScope.HISTORY)
            }
        }
        binding.btnRetry.setOnClickListener { viewModel.refresh() }
        binding.btnExplore.setOnClickListener { findNavController().navigate(R.id.nav_tenant) }

        // La boîte « Annuler la demande » dépose ce résultat quand le locataire confirme (étape 3.2).
        val handle = findNavController().currentBackStackEntry?.savedStateHandle
        handle?.getLiveData<Boolean>(KEY_CANCELLED)?.observe(viewLifecycleOwner) { cancelled ->
            if (cancelled == true) {
                handle.remove<Boolean>(KEY_CANCELLED)
                viewModel.refresh()
            }
        }

        collectWhenStarted(viewModel.state) { render(it) }
        collectWhenStarted(viewModel.activeCount) {
            binding.chipActive.text = getString(R.string.booking_filter_active, it)
        }
        viewModel.refresh()
    }

    private fun render(state: UiState<List<BookingDto>>) {
        binding.progress.isVisible = state is UiState.Loading
        binding.rvBookings.isVisible = state is UiState.Content
        binding.llEmpty.isVisible = state is UiState.Empty
        binding.llError.isVisible = state is UiState.Error
        when (state) {
            UiState.Loading -> Unit
            is UiState.Content -> adapter.submitList(state.data)
            UiState.Empty -> {
                val active = viewModel.scope.value == BookingScope.ACTIVE
                binding.tvEmptyTitle.setText(if (active) R.string.booking_empty_active else R.string.booking_empty_history)
                binding.tvEmptyHint.isVisible = active
                binding.btnExplore.isVisible = active
            }
            is UiState.Error -> binding.tvError.text = state.error.toText(requireContext())
        }
    }

    override fun onDestroyView() {
        _binding = null
        super.onDestroyView()
    }

    companion object {
        /** Clé du résultat « réservation annulée » (posée par BookingCancelDialogFragment). */
        const val KEY_CANCELLED = "booking_cancelled"
    }
}