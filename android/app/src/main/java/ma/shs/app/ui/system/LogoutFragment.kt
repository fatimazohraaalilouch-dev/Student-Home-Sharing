package ma.shs.app.ui.system

import android.os.Bundle
import android.view.View
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.navigation.fragment.findNavController
import androidx.navigation.navOptions
import dagger.hilt.android.AndroidEntryPoint
import ma.shs.app.R
import ma.shs.app.databinding.FragmentAccountLogoutBinding

@AndroidEntryPoint
class LogoutFragment : Fragment(R.layout.fragment_account_logout) {

    private val viewModel: LogoutViewModel by viewModels()
    private var _binding: FragmentAccountLogoutBinding? = null
    private val binding get() = _binding!!

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        _binding = FragmentAccountLogoutBinding.bind(view)
        binding.btnLogout.setOnClickListener {
            binding.btnLogout.isEnabled = false
            viewModel.logout {
                AccountResult.send(this, AccountResult.LOGOUT)
                if (_binding != null) {
                    findNavController().navigate(
                        R.id.authLogin,
                        null,
                        navOptions { popUpTo(R.id.nav_graph) { inclusive = false } }
                    )
                }
            }
        }
        binding.btnStay.setOnClickListener {
            AccountResult.send(this, AccountResult.STAY)
            findNavController().popBackStack()
        }
    }

    override fun onDestroyView() {
        _binding = null
        super.onDestroyView()
    }
}