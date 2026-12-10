package ma.shs.app.ui.auth

import android.os.Bundle
import android.view.View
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

/** Splash (S1-09) : logo quelques instants, puis Découverte ou accueil selon la session. */
@AndroidEntryPoint
class SplashFragment : Fragment(R.layout.fragment_splash) {

    private val viewModel: SplashViewModel by viewModels()

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                delay(DISPLAY_MS)
                route()
            }
        }
    }

    private fun route() {
        val nav = findNavController()
        if (nav.currentDestination?.id != R.id.authSplash) return
        nav.navigate(
            if (viewModel.hasSession()) R.id.action_splash_to_home
            else R.id.action_splash_to_onboarding
        )
    }

    private companion object {
        const val DISPLAY_MS = 1_500L
    }
}
