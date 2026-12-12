package ma.shs.app.ui.owner.publish

import android.os.Bundle
import android.view.View
import androidx.core.widget.doAfterTextChanged
import androidx.fragment.app.Fragment
import androidx.hilt.navigation.fragment.hiltNavGraphViewModels
import androidx.navigation.fragment.findNavController
import com.google.android.material.datepicker.CalendarConstraints
import com.google.android.material.datepicker.DateValidatorPointForward
import com.google.android.material.datepicker.MaterialDatePicker
import dagger.hilt.android.AndroidEntryPoint
import ma.shs.app.R
import ma.shs.app.databinding.FragmentPublishPriceBinding
import ma.shs.app.ui.common.collectWhenStarted
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/** Publication 2/5 : loyer, charges, dépôt (un mois de loyer par défaut), date de disponibilité. */
@AndroidEntryPoint
class PublishPriceFragment : Fragment(R.layout.fragment_publish_price) {

    private val vm: PublishViewModel by hiltNavGraphViewModels(R.id.nav_owner_publish)
    private var _binding: FragmentPublishPriceBinding? = null
    private val binding get() = _binding!!

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        _binding = FragmentPublishPriceBinding.bind(view)
        binding.header.render(2, R.string.publish_step_price)
        binding.header.btnBack.setOnClickListener { findNavController().navigateUp() }
        binding.footer.btnNext.setText(R.string.publish_next_details)

        val d = vm.draft.value
        binding.etPrice.setText(d.price)
        binding.etDeposit.setText(d.deposit)
        binding.switchCharges.isChecked = d.chargesIncluded
        binding.etPrice.doAfterTextChanged { vm.setPrice(it.toString()) }
        binding.etDeposit.doAfterTextChanged { if (binding.etDeposit.hasFocus()) vm.setDeposit(it.toString()) }
        binding.switchCharges.setOnCheckedChangeListener { _, on -> vm.update { it.copy(chargesIncluded = on) } }
        binding.etAvailable.setOnClickListener { pickDate() }
        binding.tilAvailable.setEndIconOnClickListener { pickDate() }

        collectWhenStarted(vm.draft) { draft ->
            // Le dépôt suit le loyer tant qu'on ne l'a pas modifié
            if (!binding.etDeposit.hasFocus() && binding.etDeposit.text.toString() != draft.deposit) {
                binding.etDeposit.setText(draft.deposit)
            }
            binding.etAvailable.setText(draft.availableFrom?.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.SHORT)).orEmpty())
        }
        wireStep(vm, 2, binding.footer.btnNext, PublishRules::price, R.id.action_publish_price_to_details)
    }

    private fun pickDate() {
        val current = vm.draft.value.availableFrom ?: LocalDate.now()
        val picker = MaterialDatePicker.Builder.datePicker()
            .setTitleText(R.string.publish_label_available)
            .setSelection(current.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli())
            .setCalendarConstraints(CalendarConstraints.Builder().setValidator(DateValidatorPointForward.now()).build())
            .build()
        picker.addOnPositiveButtonClickListener { millis ->
            val date = Instant.ofEpochMilli(millis).atZone(ZoneOffset.UTC).toLocalDate()
            vm.update { it.copy(availableFrom = date) }
        }
        picker.show(childFragmentManager, "publish_date")
    }

    override fun onDestroyView() { _binding = null; super.onDestroyView() }
}