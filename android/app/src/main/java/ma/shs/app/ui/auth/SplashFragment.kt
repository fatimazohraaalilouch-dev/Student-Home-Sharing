package ma.shs.app.ui.auth

import android.os.Bundle
import android.view.View
import androidx.core.os.bundleOf
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.navigation.fragment.findNavController
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import ma.shs.app.R

/** Splash : logo quelques instants, puis Découverte, accueil ou Connexion selon la session. */
@AndroidEntryPoint
class SplashFragment : Fragment(R.layout.fragment_splash) {

    private val viewModel: SplashViewModel by viewModels()

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                delay(DISPLAY_MS)
                route(viewModel.resolveDestination())
            }
        }
    }

    private fun route(destination: SplashDestination) {
        val nav = findNavController()
        if (nav.currentDestination?.id != R.id.authSplash) return
        when (destination) {
            SplashDestination.ONBOARDING -> nav.navigate(R.id.action_splash_to_onboarding)
            SplashDestination.TENANT_HOME -> nav.navigate(R.id.action_splash_to_home)
            SplashDestination.OWNER_HOME -> nav.navigate(R.id.action_splash_to_owner)
            SplashDestination.LOGIN_EXPIRED -> nav.navigate(
                R.id.action_splash_to_login,
                bundleOf(LoginFragment.ARG_SESSION_EXPIRED to true)
            )
        }
    }

    private companion object {
        const val DISPLAY_MS = 1_500L
    }
}