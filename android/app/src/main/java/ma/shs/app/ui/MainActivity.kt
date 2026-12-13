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

    /** Barre affichée : menu_tenant (5 onglets) ou menu_owner (4 onglets), selon l'espace actif. */
    private var ownerBar = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        setupBottomBar()

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                sessionManager.sessionExpired.collect { showSessionExpired() }
            }
        }
    }

    /**
     * setupWithNavController ne convient pas ici : il revient au départ du graphe racine (Splash),
     * qui n'est plus dans la pile. Chaque espace revient donc à son propre accueil
     * (Explorer côté locataire, Mes annonces côté propriétaire).
     */
    private fun setupBottomBar() {
        val host = supportFragmentManager.findFragmentById(R.id.nav_host) as NavHostFragment
        val nav = host.navController
        val bar = findViewById<BottomNavigationView>(R.id.bottom_nav)

        bar.setOnItemSelectedListener { item ->
            val home = homeOf()
            nav.navigate(
                item.itemId,
                null,
                navOptions {
                    popUpTo(home) { saveState = true }
                    launchSingleTop = true
                    restoreState = true
                }
            )
            true
        }
        // Re-toucher l'onglet d'accueil ramène à l'accueil
        bar.setOnItemReselectedListener { item ->
            if (item.itemId == homeOf()) nav.popBackStack(homeOf(), false)
        }

        nav.addOnDestinationChangedListener { _, destination, _ ->
            // L'espace se déduit de l'écran : les onglets propres à un espace fixent la barre ;
            // Messages, partagé, garde la barre courante.
            when {
                destination.id in OWNER_TABS -> setBar(bar, owner = true)
                destination.id in TENANT_ONLY_SCREENS -> setBar(bar, owner = false)
            }
            bar.isVisible = when {
                destination.id in OWNER_TABS -> true
                destination.id == R.id.messagingPlaceholder -> ownerBar || nav.isInTenantSpace()
                else -> destination.id in TENANT_SCREENS && nav.isInTenantSpace()
            }
            // Coche l'onglet courant sans relancer une navigation (retour arrière compris)
            tabOf(destination, bar)?.isChecked = true
        }

        // Retour depuis un onglet autre que l'accueil : on revient d'abord à l'accueil, jamais directement hors de l'app
        val backToHome = object : OnBackPressedCallback(false) {
            override fun handleOnBackPressed() {
                val home = homeOf()
                if (!nav.popBackStack(home, false)) {
                    // L'accueil n'est plus dans la pile : on le recrée
                    nav.navigate(home, null, navOptions { popUpTo(R.id.nav_graph) { inclusive = false } })
                }
            }
        }
        onBackPressedDispatcher.addCallback(this, backToHome)
        nav.addOnDestinationChangedListener { _, destination, _ ->
            val others = if (ownerBar) OWNER_OTHER_TABS else TENANT_OTHER_TABS
            backToHome.isEnabled = bar.isVisible && destination.id in others
        }
    }

    private fun homeOf() = if (ownerBar) R.id.ownerListingsFragment else R.id.exploreFragment

    private fun setBar(bar: BottomNavigationView, owner: Boolean) {
        if (owner == ownerBar && bar.menu.size() > 0) return
        ownerBar = owner
        bar.menu.clear()
        bar.inflateMenu(if (owner) R.menu.menu_owner else R.menu.menu_tenant)
    }

    /** Messages est partagé avec l'espace propriétaire : la barre locataire n'y apparaît que dans l'espace locataire. */
    private fun NavController.isInTenantSpace(): Boolean =
        runCatching { getBackStackEntry(R.id.exploreFragment) }.isSuccess

    private fun tabOf(destination: NavDestination, bar: BottomNavigationView) =
        if (!ownerBar && destination.id in EXPLORE_FLOW) {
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
        /** Écrans qui affichent la barre locataire : la racine de chaque onglet. */
        val EXPLORE_FLOW = setOf(R.id.filtersDialog, R.id.searchLoadingFragment, R.id.resultsFragment, R.id.noResultsFragment)

        /** Racines des onglets locataire autres qu'Explorer : un Retour y ramène à Explorer. */
        val TENANT_OTHER_TABS = setOf(
            R.id.favoritesFragment,
            R.id.copilotPlaceholder,
            R.id.messagingPlaceholder,
            R.id.profileHomeFragment
        )

        /** Onglets de l'espace propriétaire ; Messages (partagé) est traité à part. */
        val OWNER_TABS = setOf(R.id.ownerListingsFragment, R.id.ownerRequestsPlaceholder, R.id.ownerProfileFragment)
        val OWNER_OTHER_TABS = setOf(R.id.ownerRequestsPlaceholder, R.id.messagingPlaceholder, R.id.ownerProfileFragment)

        /** Écrans qui n'existent que dans l'espace locataire (fixent la barre locataire). */
        val TENANT_ONLY_SCREENS = EXPLORE_FLOW + setOf(R.id.exploreFragment, R.id.favoritesFragment, R.id.copilotPlaceholder, R.id.profileHomeFragment)

        val TENANT_SCREENS = TENANT_ONLY_SCREENS + setOf(R.id.messagingPlaceholder)
    }
}
