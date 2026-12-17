package ma.shs.app.ui.feedback

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.navigation.fragment.findNavController
import dagger.hilt.android.AndroidEntryPoint
import ma.shs.app.R
import ma.shs.app.databinding.FragmentReviewPublishedBinding
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/** Avis vérifié · Publié : affiche l'avis tel que le serveur l'a enregistré (auteur déjà réduit à « Prénom N. »). */
@AndroidEntryPoint
class ReviewPublishedFragment : Fragment() {
    private var _binding: FragmentReviewPublishedBinding? = null
    private val binding get() = _binding!!

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View =
        FragmentReviewPublishedBinding.inflate(inflater, container, false).also { _binding = it }.root

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val args = requireArguments()
        val rating = args.getInt(ARG_RATING).coerceIn(ReviewViewModel.MIN_RATING, ReviewViewModel.MAX_RATING)
        val comment = args.getString(ARG_COMMENT)?.takeIf { it.isNotBlank() }
        val author = args.getString(ARG_AUTHOR)?.takeIf { it.isNotBlank() }

        binding.llStars.showStars(rating)
        binding.tvRating.text = getString(R.string.review_published_rating, rating)
        binding.tvComment.isVisible = comment != null
        binding.tvComment.text = comment

        val format = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(resources.configuration.locales[0])
        val start = parse(args.getString(ARG_START))?.format(format)
        val end = parse(args.getString(ARG_END))?.format(format)
        binding.tvMeta.isVisible = author != null || (start != null && end != null)
        binding.tvMeta.text = when {
            author != null && start != null && end != null -> getString(R.string.review_published_meta, author, start, end)
            start != null && end != null -> getString(R.string.review_published_stay, start, end)
            else -> author.orEmpty()
        }

        binding.btnBack.setOnClickListener {
            val nav = findNavController()
            // Mes réservations se recharge toute seule en revenant : l'avis n'y est plus proposé
            if (!nav.popBackStack(R.id.myBookingsFragment, false)) nav.navigate(R.id.action_review_published_to_my_bookings)
        }
    }

    private fun parse(value: String?): LocalDate? = value?.let { runCatching { LocalDate.parse(it) }.getOrNull() }

    override fun onDestroyView() {
        _binding = null
        super.onDestroyView()
    }

    companion object {
        const val ARG_RATING = "rating"
        const val ARG_COMMENT = "comment"
        const val ARG_AUTHOR = "authorName"
        const val ARG_START = "startDate"
        const val ARG_END = "endDate"
    }
}
