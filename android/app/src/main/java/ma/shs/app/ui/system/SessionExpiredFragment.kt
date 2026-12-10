package ma.shs.app.ui.system

import android.os.Bundle
import android.view.View
import androidx.core.os.bundleOf
import androidx.fragment.app.Fragment
import androidx.navigation.fragment.findNavController
import androidx.navigation.navOptions
import ma.shs.app.R
import ma.shs.app.databinding.FragmentStateSessionExpiredBinding
import ma.shs.app.ui.auth.LoginFragment

class SessionExpiredFragment : Fragment(R.layout.fragment_state_session_expired) {

    private var _binding: FragmentStateSessionExpiredBinding? = null
    private val binding get() = _binding!!

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        _binding = FragmentStateSessionExpiredBinding.bind(view)
        binding.btnLogin.setOnClickListener {
            StateResult.send(this, StateResult.LOGIN)
            findNavController().navigate(
                R.id.authLogin,
                bundleOf(LoginFragment.ARG_SESSION_EXPIRED to true),
                navOptions { popUpTo(R.id.stateSessionExpired) { inclusive = true } }
            )
        }
        binding.btnExplore.setOnClickListener {
            // TODO(S2-B3) : naviguer vers l'accueil Explorer quand il existera
            StateResult.send(this, StateResult.EXPLORE)
        }
    }

    override fun onDestroyView() {
        _binding = null
        super.onDestroyView()
    }
}