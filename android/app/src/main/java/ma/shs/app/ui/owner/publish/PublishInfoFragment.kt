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
import ma.shs.app.databinding.FragmentPublishInfoBinding
import ma.shs.app.ui.common.collectWhenStarted
import ma.shs.app.ui.profile.ListingType

/** Publication 1/5 : titre, description, type. Types : décision 8 (« Colocation » = SHARED_ROOM). */
@AndroidEntryPoint
class PublishInfoFragment : Fragment(R.layout.fragment_publish_info) {

    private val vm: PublishViewModel by hiltNavGraphViewModels(R.id.nav_owner_publish)
    private var _binding: FragmentPublishInfoBinding? = null
    private val binding get() = _binding!!

    private val typeLabels = linkedMapOf(
        ListingType.ROOM to R.string.search_type_room,
        ListingType.STUDIO to R.string.search_type_studio,
        ListingType.APARTMENT to R.string.search_type_apartment,
        ListingType.SHARED_ROOM to R.string.search_type_shared_room
    )

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        _binding = FragmentPublishInfoBinding.bind(view)
        binding.header.render(1, R.string.publish_step_info)
        binding.header.btnBack.setOnClickListener { findNavController().navigateUp() }
        binding.footer.btnNext.setText(R.string.publish_next_price)

        val d = vm.draft.value
        binding.etTitle.setText(d.title)
        binding.etDescription.setText(d.description)
        binding.etTitle.doAfterTextChanged { t -> vm.update { it.copy(title = t.toString()) } }
        binding.etDescription.doAfterTextChanged { t -> vm.update { it.copy(description = t.toString()) } }

        // Choix unique : une puce cochée décoche les autres
        val chips = typeLabels.mapValues { (type, label) ->
            (layoutInflater.inflate(R.layout.item_chip_filter, binding.cgType, false) as Chip).also { chip ->
                chip.setText(label)
                chip.setOnClickListener { vm.update { it.copy(type = type) } }
                binding.cgType.addView(chip)
            }
        }
        collectWhenStarted(vm.draft) { draft -> chips.forEach { (type, chip) -> chip.isChecked = type == draft.type } }

        wireStep(vm, 1, binding.footer.btnNext, PublishRules::info, R.id.action_publish_info_to_price)
    }

    override fun onDestroyView() { _binding = null; super.onDestroyView() }
}