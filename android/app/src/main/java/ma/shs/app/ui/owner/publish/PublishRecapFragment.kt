package ma.shs.app.ui.owner.publish

import android.os.Bundle
import android.view.View
import androidx.fragment.app.Fragment
import androidx.hilt.navigation.fragment.hiltNavGraphViewModels
import androidx.navigation.fragment.findNavController
import coil.load
import dagger.hilt.android.AndroidEntryPoint
import ma.shs.app.R
import ma.shs.app.common.UiState
import ma.shs.app.databinding.FragmentPublishRecapBinding
import ma.shs.app.ui.common.collectWhenStarted
import ma.shs.app.ui.profile.Amenity
import ma.shs.app.ui.profile.ListingType
import java.text.NumberFormat
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import ma.shs.app.data.owner.MediaUrls

/** Récapitulatif : relecture, « Modifier » (retour à l'étape 1), soumission (POST /submit → UNDER_REVIEW). */
@AndroidEntryPoint
class PublishRecapFragment : Fragment(R.layout.fragment_publish_recap) {

    private val vm: PublishViewModel by hiltNavGraphViewModels(R.id.nav_owner_publish)
    private var _binding: FragmentPublishRecapBinding? = null
    private val binding get() = _binding!!

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        _binding = FragmentPublishRecapBinding.bind(view)
        binding.header.render(0, null)
        binding.header.btnBack.setOnClickListener { findNavController().navigateUp() }
        binding.footer.btnNext.setText(R.string.publish_submit)
        binding.footer.btnNext.icon = null
        binding.footer.tvNote.setText(R.string.publish_submit_note)
        binding.btnEdit.setOnClickListener { findNavController().popBackStack(R.id.publishInfoFragment, false) }
        binding.footer.btnNext.setOnClickListener { vm.submit() }

        render(vm.draft.value)

        collectWhenStarted(vm.op) { state ->
            binding.footer.btnNext.isEnabled = state !is UiState.Loading
            when (state) {
                is UiState.Content -> { vm.opConsumed(); findNavController().navigate(R.id.action_publish_recap_to_proof) }
                // 422 (champ manquant) ou 409 : le détail par champ viendra de ErrorMapper ; message générique en attendant
                is UiState.Error -> { vm.opConsumed(); snack(R.string.publish_error_incomplete) }
                else -> Unit
            }
        }
    }

    private fun render(d: PublishDraft) = with(binding) {
        val money = NumberFormat.getNumberInstance().apply { maximumFractionDigits = 2 }
        val price = d.price.toDoubleOrNull()?.let(money::format).orEmpty()
        val deposit = d.deposit.toDoubleOrNull()?.let(money::format).orEmpty()

        tvTitle.text = d.title
        tvPrice.text = getString(R.string.publish_recap_price, price)
        listOf(iv1, iv2, iv3).forEachIndexed { i, iv ->
            val p = d.photos.getOrNull(i)
            iv.visibility = if (p != null) View.VISIBLE else View.INVISIBLE
            iv.load(p?.localUri ?: MediaUrls.absolute(p?.remoteUrl))
        }
        tvPhotos.text = getString(R.string.publish_recap_photos, d.photos.size)

        val typeLabel = when (d.type) {
            ListingType.ROOM -> R.string.search_type_room
            ListingType.STUDIO -> R.string.search_type_studio
            ListingType.APARTMENT -> R.string.search_type_apartment
            ListingType.SHARED_ROOM -> R.string.search_type_shared_room
            null -> R.string.publish_status_draft
        }
        tvLineType.text = getString(
            R.string.publish_recap_type_line, getString(typeLabel), d.surface.ifBlank { "–" }, d.bedrooms.ifBlank { "–" },
            getString(if (d.furnished) R.string.publish_furnished_yes else R.string.publish_furnished_no)
        )
        tvLineMoney.text = getString(
            R.string.publish_recap_money_line,
            getString(if (d.chargesIncluded) R.string.publish_charges_included else R.string.publish_charges_excluded), deposit
        )
        tvLineAvailable.text = d.availableFrom?.let {
            getString(R.string.publish_recap_available, it.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.LONG)))
        }.orEmpty()

        val names = linkedMapOf(
            Amenity.WIFI to R.string.search_amenity_wifi, Amenity.HOT_WATER to R.string.search_amenity_hot_water,
            Amenity.KITCHEN to R.string.search_amenity_kitchen, Amenity.WASHER to R.string.search_amenity_washer,
            Amenity.DESK to R.string.search_amenity_desk, Amenity.AIR_CONDITIONING to R.string.search_amenity_air_conditioning
        )
        val lines = names.filterKeys { it in d.amenities }.values.map { getString(it) }.toMutableList()
        if (Amenity.AIR_CONDITIONING !in d.amenities) lines += getString(R.string.publish_recap_no_ac) // comme la maquette
        tvLineAmenities.text = lines.joinToString(" · ")

        val distance = d.distanceKm?.let { getString(R.string.publish_recap_distance, NumberFormat.getNumberInstance().apply { maximumFractionDigits = 1 }.format(it)) }
        tvAddress.text = listOfNotNull(getString(R.string.publish_recap_address, d.addressText, d.city), distance).joinToString(" · ")
        tvDescription.text = d.description
    }

    override fun onDestroyView() { _binding = null; super.onDestroyView() }
}