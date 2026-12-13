package ma.shs.app.ui.profile

import android.os.Bundle
import android.view.View
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.navigation.fragment.findNavController
import androidx.navigation.navOptions
import com.google.android.material.snackbar.Snackbar
import dagger.hilt.android.AndroidEntryPoint
import ma.shs.app.R
import ma.shs.app.common.UiState
import ma.shs.app.common.toText
import ma.shs.app.databinding.FragmentSpaceProfileBinding
import ma.shs.app.ui.common.collectWhenStarted

/**
 * Profil minimal des deux espaces (argument « space » : TENANT ou OWNER) avec la bascule d'espace.
 * Provisoire côté locataire : l'écran Profil complet (Modifier, Réservations, Réglages) viendra d'une autre issue.
 */
@AndroidEntryPoint
class SpaceProfileFragment : Fragment(R.layout.fragment_space_profile) {

    private val vm: SpaceViewModel by viewModels()
    private var _binding: FragmentSpaceProfileBinding? = null
    private val binding get() = _binding!!
    private val isOwner get() = arguments?.getString("space") == Space.OWNER

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        _binding = FragmentSpaceProfileBinding.bind(view)

        binding.tvRole.setText(if (isOwner) R.string.owner_profile_role_owner else R.string.owner_profile_role_tenant)
        binding.tvPrivacy.isVisible = isOwner

        binding.rowListings.root.isVisible = isOwner
        binding.rowListings.tvRowTitle.setText(R.string.owner_profile_listings)
        binding.rowListings.tvRowSub.setText(R.string.owner_profile_listings_sub)
        binding.rowListings.root.setOnClickListener {
            findNavController().navigate(R.id.ownerListingsFragment, null, navOptions {
                popUpTo(R.id.ownerListingsFragment) { inclusive = false }
                launchSingleTop = true
            })
        }

        binding.rowSwitch.tvRowTitle.setText(if (isOwner) R.string.owner_profile_switch_tenant else R.string.owner_profile_switch_owner)
        binding.rowSwitch.tvRowSub.setText(R.string.owner_profile_switch_sub)
        binding.rowSwitch.ivRowIcon.setImageResource(R.drawable.ic_swap)
        binding.rowSwitch.root.setOnClickListener { vm.switchTo(if (isOwner) Space.TENANT else Space.OWNER) }

        collectWhenStarted(vm.user) { state ->
            val name = (state as? UiState.Content)?.data?.fullName
            binding.tvName.text = name.orEmpty()
        }
        collectWhenStarted(vm.busy) { busy -> binding.rowSwitch.root.isEnabled = !busy }
        collectWhenStarted(vm.result) { result ->
            when (result) {
                is SwitchResult.Done -> {
                    vm.resultConsumed()
                    val graph = if (result.space == Space.OWNER) R.id.nav_owner else R.id.nav_tenant
                    // On repart de la racine : l'autre espace ne reste pas dans la pile
                    findNavController().navigate(graph, null, navOptions { popUpTo(R.id.nav_graph) { inclusive = false } })
                }
                SwitchResult.NeedsTenantProfile -> {
                    vm.resultConsumed()
                    findNavController().navigate(R.id.nav_tenant_profile)
                }
                is SwitchResult.Failed -> {
                    vm.resultConsumed()
                    Snackbar.make(requireView(), result.error.toText(requireContext()), Snackbar.LENGTH_LONG).show()
                }
                null -> Unit
            }
        }
    }

    override fun onDestroyView() { _binding = null; super.onDestroyView() }
}
