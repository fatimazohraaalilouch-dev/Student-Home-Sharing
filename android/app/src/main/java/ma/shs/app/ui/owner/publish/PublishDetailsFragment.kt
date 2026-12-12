package ma.shs.app.ui.owner.publish

import android.os.Bundle
import android.view.View
import androidx.core.widget.doAfterTextChanged
import androidx.fragment.app.Fragment
import androidx.hilt.navigation.fragment.hiltNavGraphViewModels
import androidx.navigation.fragment.findNavController
import com.google.android.material.chip.Chip
import dagger.hilt.android.AndroidEntryPoint
import ma.shs.app.R
import ma.shs.app.databinding.FragmentPublishDetailsBinding
import ma.shs.app.ui.common.collectWhenStarted
import ma.shs.app.ui.profile.Amenity

/** Publication 3/5 : surface, chambres, meublé, équipements (6 codes, décision 9). */
@AndroidEntryPoint
class PublishDetailsFragment : Fragment(R.layout.fragment_publish_details) {

    private val vm: PublishViewModel by hiltNavGraphViewModels(R.id.nav_owner_publish)
    private var _binding: FragmentPublishDetailsBinding? = null
    private val binding get() = _binding!!

    private val amenityLabels = linkedMapOf(
        Amenity.WIFI to R.string.search_amenity_wifi,
        Amenity.HOT_WATER to R.string.search_amenity_hot_water,
        Amenity.KITCHEN to R.string.search_amenity_kitchen,
        Amenity.WASHER to R.string.search_amenity_washer,
        Amenity.DESK to R.string.search_amenity_desk,
        Amenity.AIR_CONDITIONING to R.string.search_amenity_air_conditioning
    )

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        _binding = FragmentPublishDetailsBinding.bind(view)
        binding.header.render(3, R.string.publish_step_details)
        binding.header.btnBack.setOnClickListener { findNavController().navigateUp() }
        binding.footer.btnNext.setText(R.string.publish_next_location)

        val d = vm.draft.value
        binding.etSurface.setText(d.surface)
        binding.etBedrooms.setText(d.bedrooms)
        binding.switchFurnished.isChecked = d.furnished
        binding.etSurface.doAfterTextChanged { t -> vm.update { it.copy(surface = t.toString()) } }
        binding.etBedrooms.doAfterTextChanged { t -> vm.update { it.copy(bedrooms = t.toString()) } }
        binding.switchFurnished.setOnCheckedChangeListener { _, on -> vm.update { it.copy(furnished = on) } }

        amenityLabels.forEach { (amenity, label) ->
            val chip = layoutInflater.inflate(R.layout.item_chip_filter, binding.cgAmenities, false) as Chip
            chip.setText(label)
            chip.isChecked = amenity in d.amenities
            chip.setOnCheckedChangeListener { _, _ ->
                vm.update { cur -> cur.copy(amenities = if (amenity in cur.amenities) cur.amenities - amenity else cur.amenities + amenity) }
            }
            binding.cgAmenities.addView(chip)
        }
        // Surface et chambres : facultatives à la soumission (décision 40), donc « Continuer » toujours actif
        wireStep(vm, 3, binding.footer.btnNext, { true }, R.id.action_publish_details_to_location)
    }

    override fun onDestroyView() { _binding = null; super.onDestroyView() }
}