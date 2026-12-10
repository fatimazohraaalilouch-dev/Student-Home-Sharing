package ma.shs.app.ui

import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.navigation.fragment.NavHostFragment
import androidx.navigation.navOptions
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.launch
import ma.shs.app.R
import ma.shs.app.data.SessionManager
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : AppCompatActivity() {

    @Inject lateinit var sessionManager: SessionManager

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                sessionManager.sessionExpired.collect { showSessionExpired() }
            }
        }
    }

    private fun showSessionExpired() {
        val host = supportFragmentManager.findFragmentById(R.id.nav_host) as? NavHostFragment ?: return
        val nav = host.navController
        val current = nav.currentDestination?.id
        // Splash : c'est lui qui route. Déjà sur Connexion ou sur Session expirée : rien à faire.
        if (current == R.id.authSplash || current == R.id.authLogin || current == R.id.stateSessionExpired) return
        nav.navigate(
            R.id.stateSessionExpired,
            null,
            navOptions { popUpTo(R.id.nav_graph) { inclusive = false } }
        )
    }
}