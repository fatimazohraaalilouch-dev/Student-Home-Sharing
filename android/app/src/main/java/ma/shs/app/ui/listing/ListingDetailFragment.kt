package ma.shs.app.ui.listing

import android.os.Bundle
import android.view.View
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.navigation.fragment.findNavController
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.PagerSnapHelper
import androidx.recyclerview.widget.RecyclerView
import coil.load
import com.google.android.material.chip.Chip
import com.google.android.material.snackbar.Snackbar
import dagger.hilt.android.AndroidEntryPoint
import ma.shs.app.R
import ma.shs.app.common.ApiErrorCode
import ma.shs.app.common.UiState
import ma.shs.app.databinding.FragmentListingDetailBinding
import ma.shs.app.ui.common.applyStatusBarInset
import ma.shs.app.ui.common.collectWhenStarted
import ma.shs.app.ui.search.RiskLevel
import ma.shs.app.ui.search.amenityLabel
import ma.shs.app.ui.search.searchMessage
import java.text.NumberFormat

/** Tenant · Annonce · Détail : galerie, prix, badges, compatibilité, risque, description, équipements. */
@AndroidEntryPoint
class ListingDetailFragment : Fragment(R.layout.fragment_listing_detail) {

    private val viewModel: ListingDetailViewModel by viewModels()
    private var _binding: FragmentListingDetailBinding? = null
    private val binding get() = _binding!!

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        _binding = FragmentListingDetailBinding.bind(view)
        binding.root.applyStatusBarInset()

        val photos = PhotoAdapter()
        val layoutManager = LinearLayoutManager(requireContext(), LinearLayoutManager.HORIZONTAL, false)
        binding.rvPhotos.layoutManager = layoutManager
        binding.rvPhotos.adapter = photos
        PagerSnapHelper().attachToRecyclerView(binding.rvPhotos)
        binding.rvPhotos.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) = renderPhotoCount(layoutManager, photos)
        })

        binding.btnBack.setOnClickListener { findNavController().popBackStack() }
        binding.btnErrorBack.setOnClickListener { findNavController().popBackStack() }
        binding.btnFavorite.setOnClickListener { viewModel.toggleFavorite() }
        binding.btnReport.setOnClickListener {
            val listingId = requireArguments().getString(ListingDetailViewModel.ARG_LISTING_ID).orEmpty()
            findNavController().navigate(ListingDetailFragmentDirections.actionDetailToReport(listingId))
        }
        binding.errorBox.btnRetry.setOnClickListener { viewModel.load() }
        // Contacter et Réserver arrivent avec S2-C4 : on le dit plutôt que de laisser un bouton muet
        val soon = View.OnClickListener {
            Snackbar.make(binding.root, R.string.listing_detail_soon, Snackbar.LENGTH_SHORT).show()
        }
        binding.btnContact.setOnClickListener(soon)
        binding.btnBook.setOnClickListener(soon)

        collectWhenStarted(viewModel.state) { render(it, photos, layoutManager) }
        collectWhenStarted(viewModel.favorite) { renderFavorite(it) }
        collectWhenStarted(viewModel.favoriteErrors) {
            Snackbar.make(binding.root, R.string.search_favorite_error, Snackbar.LENGTH_SHORT).show()
        }
    }

    private fun render(state: UiState<ListingDetailUi>, photos: PhotoAdapter, lm: LinearLayoutManager) {
        binding.progress.isVisible = state is UiState.Loading
        binding.scroll.isVisible = state is UiState.Content
        binding.boxError.isVisible = state is UiState.Error
        when (state) {
            is UiState.Content -> bind(state.data, photos, lm)
            is UiState.Error -> {
                val notFound = state.error.code == ApiErrorCode.NOT_FOUND
                binding.errorBox.root.isVisible = true
                binding.errorBox.btnRetry.isVisible = !notFound
                binding.errorBox.tvError.setText(
                    if (notFound) R.string.listing_detail_not_found else state.error.searchMessage()
                )
            }
            UiState.Loading, UiState.Empty -> Unit
        }
    }

    private fun bind(d: ListingDetailUi, photos: PhotoAdapter, lm: LinearLayoutManager) {
        val integers = NumberFormat.getIntegerInstance()
        val decimals = NumberFormat.getNumberInstance().apply { maximumFractionDigits = 1 }

        photos.submit(d.photoUrls)
        renderPhotoCount(lm, photos)

        binding.tvPrice.text = getString(R.string.listing_detail_price, integers.format(d.priceMonthly))
        binding.tvTitle.text = d.title
        binding.tvSubtitle.text = listOfNotNull(
            d.city.takeIf { it.isNotBlank() },
            d.surfaceM2?.let { getString(R.string.listing_detail_surface, it) },
            getString(R.string.listing_detail_furnished).takeIf { d.furnished }
        ).joinToString(" · ")
        binding.boxVerified.isVisible = d.verified
        binding.tvCompat.text = getString(R.string.listing_detail_compat, d.compatibilityPercent)

        binding.cardRisk.isVisible = d.risk != null
        d.risk?.let {
            binding.tvRiskTitle.setText(
                when (it) {
                    RiskLevel.LOW -> R.string.listing_detail_risk_low
                    RiskLevel.MEDIUM -> R.string.listing_detail_risk_medium
                    RiskLevel.HIGH -> R.string.listing_detail_risk_high
                }
            )
        }

        // Points forts et de vigilance : textes du service de classement, en français pour l'instant
        renderBullets(binding.titleStrengths, binding.tvStrengths, d.strengths)
        renderBullets(binding.titleCautions, binding.tvCautions, d.cautions)

        binding.titleAbout.isVisible = d.description != null
        binding.tvDescription.isVisible = d.description != null
        binding.tvDescription.text = d.description

        binding.titleAmenities.isVisible = d.amenities.isNotEmpty()
        binding.cgAmenities.isVisible = d.amenities.isNotEmpty()
        binding.cgAmenities.removeAllViews()
        d.amenities.forEach { amenity ->
            val chip = layoutInflater.inflate(R.layout.item_chip_filter, binding.cgAmenities, false) as Chip
            chip.setText(amenityLabel(amenity))
            chip.isChecked = true
            chip.isCheckable = false
            binding.cgAmenities.addView(chip)
        }

        // Sans établissement dans le profil, le serveur ne calcule pas de distance : on masque le bloc
        val hasDistance = d.distanceKm != null
        binding.tvDistance.isVisible = hasDistance
        binding.tvDistanceNote.isVisible = hasDistance
        if (d.distanceKm != null) {
            binding.tvDistance.text = getString(R.string.listing_detail_distance, decimals.format(d.distanceKm))
        }
    }

    private fun renderBullets(title: View, body: android.widget.TextView, lines: List<String>) {
        title.isVisible = lines.isNotEmpty()
        body.isVisible = lines.isNotEmpty()
        body.text = lines.joinToString("\n") { "• $it" }
    }

    /** « 2 / 6 photos » : la page visible est celle dont le bord gauche est le plus avancé. */
    private fun renderPhotoCount(lm: LinearLayoutManager, photos: PhotoAdapter) {
        val total = photos.itemCount
        binding.tvPhotoCount.isVisible = total > 0 && photos.hasRealPhotos
        if (!binding.tvPhotoCount.isVisible) return
        val position = lm.findFirstCompletelyVisibleItemPosition()
            .takeIf { it >= 0 } ?: lm.findFirstVisibleItemPosition().coerceAtLeast(0)
        binding.tvPhotoCount.text =
            resources.getQuantityString(R.plurals.listing_detail_photo_count, total, position + 1, total)
    }

    private fun renderFavorite(favorite: Boolean) {
        binding.btnFavorite.setImageResource(if (favorite) R.drawable.ic_favorite else R.drawable.ic_favorite_border)
        binding.btnFavorite.contentDescription = getString(
            if (favorite) R.string.search_listing_favorite_remove else R.string.search_listing_favorite_add
        )
    }

    override fun onDestroyView() {
        _binding = null
        super.onDestroyView()
    }
}

/** Galerie : une photo par page. Sans photo, une page grise unique (le fond du layout). */
internal class PhotoAdapter : RecyclerView.Adapter<PhotoAdapter.Holder>() {

    private var urls: List<String?> = listOf(null)

    val hasRealPhotos: Boolean get() = urls.any { it != null }

    fun submit(newUrls: List<String>) {
        urls = newUrls.ifEmpty { listOf(null) }
        notifyDataSetChanged()
    }

    override fun getItemCount() = urls.size

    override fun onCreateViewHolder(parent: android.view.ViewGroup, viewType: Int): Holder {
        val image = android.view.LayoutInflater.from(parent.context)
            .inflate(R.layout.item_listing_photo, parent, false) as android.widget.ImageView
        return Holder(image)
    }

    override fun onBindViewHolder(holder: Holder, position: Int) {
        holder.image.load(urls[position]) { crossfade(true) }
    }

    class Holder(val image: android.widget.ImageView) : RecyclerView.ViewHolder(image)
}
