package ma.shs.app.ui

import android.os.Bundle
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.isVisible
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.navigation.NavController
import androidx.navigation.NavDestination
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.fragment.NavHostFragment
import androidx.navigation.navOptions
import com.google.android.material.bottomnavigation.BottomNavigationView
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
        setupTenantBar()

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                sessionManager.sessionExpired.collect { showSessionExpired() }
            }
        }
    }

    /**
     * setupWithNavController ne convient pas ici : il revient au départ du graphe racine (Splash),
     * qui n'est plus dans la pile. Les onglets reviennent donc à Explorer.
     */
    private fun setupTenantBar() {
        val host = supportFragmentManager.findFragmentById(R.id.nav_host) as NavHostFragment
        val nav = host.navController
        val bar = findViewById<BottomNavigationView>(R.id.bottom_nav)

        bar.setOnItemSelectedListener { item ->
            nav.navigate(
                item.itemId,
                null,
                navOptions {
                    popUpTo(R.id.exploreFragment) { saveState = true }
                    launchSingleTop = true
                    restoreState = true
                }
            )
            true
        }
        // Re-toucher Explorer depuis Résultats ramène à l'accueil
        bar.setOnItemReselectedListener { item ->
            if (item.itemId == R.id.exploreFragment) nav.popBackStack(R.id.exploreFragment, false)
        }

        nav.addOnDestinationChangedListener { _, destination, _ ->
            bar.isVisible = destination.id in TAB_SCREENS && nav.isInTenantSpace()
            // Coche l'onglet courant sans relancer une navigation (retour arrière compris)
            tabOf(destination, bar)?.isChecked = true
        }

        // Retour depuis un onglet autre qu'Explorer : on revient d'abord à Explorer, jamais directement hors de l'app
        val backToExplore = object : OnBackPressedCallback(false) {
            override fun handleOnBackPressed() {
                if (!nav.popBackStack(R.id.exploreFragment, false)) {
                    // Explorer n'est plus dans la pile : on le recrée
                    nav.navigate(R.id.exploreFragment, null, navOptions { popUpTo(R.id.nav_graph) { inclusive = false } })
                }
            }
        }
        onBackPressedDispatcher.addCallback(this, backToExplore)
        nav.addOnDestinationChangedListener { _, destination, _ ->
            backToExplore.isEnabled = bar.isVisible && destination.id in OTHER_TABS
        }
    }

    /** Messages est partagé avec l'espace propriétaire : la barre locataire n'y apparaît pas. */
    private fun NavController.isInTenantSpace(): Boolean =
        runCatching { getBackStackEntry(R.id.exploreFragment) }.isSuccess

    private fun tabOf(destination: NavDestination, bar: BottomNavigationView) =
        if (destination.id in EXPLORE_FLOW) {
            bar.menu.findItem(R.id.exploreFragment)
        } else {
            destination.hierarchy.firstNotNullOfOrNull { bar.menu.findItem(it.id) }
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

    private companion object {
        /** Écrans qui affichent la barre : la racine de chaque onglet. */
        val EXPLORE_FLOW = setOf(R.id.filtersDialog, R.id.searchLoadingFragment, R.id.resultsFragment, R.id.noResultsFragment)

        /** Racines des onglets autres qu'Explorer : un Retour y ramène à Explorer. */
        val OTHER_TABS = setOf(
            R.id.favoritesFragment,
            R.id.copilotPlaceholder,
            R.id.messagingPlaceholder,
            R.id.profileHomeFragment
        )

        val TAB_SCREENS = EXPLORE_FLOW + setOf(
            R.id.exploreFragment,
            R.id.favoritesFragment,
            R.id.copilotPlaceholder,
            R.id.messagingPlaceholder,
            R.id.profileHomeFragment
        )
    }
}
