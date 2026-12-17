package ma.shs.app.ui.feedback

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageButton
import androidx.core.os.bundleOf
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.navigation.fragment.findNavController
import dagger.hilt.android.AndroidEntryPoint
import ma.shs.app.R
import ma.shs.app.common.ApiErrorCode
import ma.shs.app.common.UiState
import ma.shs.app.common.toText
import ma.shs.app.data.booking.BookingDto
import ma.shs.app.data.feedback.ReviewDto
import ma.shs.app.databinding.FragmentReviewBinding
import ma.shs.app.ui.booking.showListing
import ma.shs.app.ui.common.collectWhenStarted
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/** Avis vérifié · Rédaction. Reçoit bookingId par la navigation ; publie puis ouvre « Avis publié ». */
@AndroidEntryPoint
class ReviewFragment : Fragment() {
    private var _binding: FragmentReviewBinding? = null
    private val binding get() = _binding!!
    private val viewModel: ReviewViewModel by viewModels()

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View =
        FragmentReviewBinding.inflate(inflater, container, false).also { _binding = it }.root

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        for (i in 0 until binding.llStars.childCount) {
            (binding.llStars.getChildAt(i) as ImageButton).apply {
                contentDescription = getString(R.string.review_star_description, i + 1)
                setOnClickListener { viewModel.setRating(i + 1) }
            }
        }
        binding.etComment.doAfterTextChanged { viewModel.setComment(it?.toString().orEmpty()) }
        binding.btnPublish.setOnClickListener { viewModel.submit() }
        binding.btnRetry.setOnClickListener { viewModel.loadBooking() }

        collectWhenStarted(viewModel.booking) { renderBooking(it) }
        collectWhenStarted(viewModel.rating) { renderRating(it) }
        collectWhenStarted(viewModel.ratingMissing) { binding.tvRatingError.isVisible = it }
        collectWhenStarted(viewModel.result) { renderResult(it) }
        viewModel.loadBooking()
    }

    private fun renderBooking(state: UiState<BookingDto>) {
        binding.progress.isVisible = state is UiState.Loading
        binding.boxLoadError.isVisible = state is UiState.Error
        val content = (state as? UiState.Content)?.data
        binding.includeListing.root.isVisible = content?.listing != null
        binding.tvStay.isVisible = content != null
        when (state) {
            is UiState.Content -> {
                val booking = state.data
                val locale = resources.configuration.locales[0]
                booking.listing?.let { binding.includeListing.showListing(it, locale) }
                binding.tvStay.text = getString(R.string.review_stay_done, stayDates(booking))
                // Le serveur reste juge ; on évite seulement d'inviter à écrire un avis qu'il refusera.
                val eligible = booking.canReview != false
                binding.btnPublish.isEnabled = eligible
                binding.tvError.isVisible = !eligible
                if (!eligible) binding.tvError.setText(R.string.review_not_eligible)
            }
            is UiState.Error -> binding.tvLoadError.text = state.error.toText(requireContext())
            UiState.Loading, UiState.Empty -> Unit
        }
    }

    private fun stayDates(booking: BookingDto): String {
        val format = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(resources.configuration.locales[0])
        return getString(
            R.string.booking_dates_range,
            LocalDate.parse(booking.startDate).format(format),
            LocalDate.parse(booking.endDate).format(format)
        )
    }

    private fun renderRating(rating: Int) {
        binding.llStars.showStars(rating)
        binding.tvRatingLabel.text = if (rating == 0) {
            getString(R.string.review_rating_none)
        } else {
            getString(R.string.review_rating_value, rating, getString(ratingWordRes(rating)))
        }
    }

    private fun renderResult(state: UiState<ReviewDto>?) {
        val sending = state is UiState.Loading
        val eligible = (viewModel.booking.value as? UiState.Content)?.data?.canReview != false
        binding.btnPublish.isEnabled = !sending && eligible
        when (state) {
            is UiState.Content -> openPublished(state.data)
            is UiState.Error -> {
                binding.tvError.isVisible = true
                // 422 INVALID_STATE : séjour non terminé ou avis déjà publié → message dédié
                binding.tvError.text =
                    if (state.error.code == ApiErrorCode.INVALID_STATE) getString(R.string.review_not_eligible)
                    else state.error.toText(requireContext())
            }
            else -> if (eligible) binding.tvError.isVisible = false
        }
    }

    private fun openPublished(review: ReviewDto) {
        val booking = (viewModel.booking.value as? UiState.Content)?.data
        findNavController().navigate(
            R.id.action_review_to_published,
            bundleOf(
                ReviewPublishedFragment.ARG_RATING to (review.rating ?: viewModel.rating.value),
                ReviewPublishedFragment.ARG_COMMENT to review.comment,
                ReviewPublishedFragment.ARG_AUTHOR to review.authorName,
                ReviewPublishedFragment.ARG_START to booking?.startDate,
                ReviewPublishedFragment.ARG_END to booking?.endDate
            )
        )
    }

    override fun onDestroyView() {
        _binding = null
        super.onDestroyView()
    }
}
