package ma.shs.app.ui.search

import android.Manifest
import android.annotation.SuppressLint
import android.content.pm.PackageManager
import android.os.Bundle
import android.view.View
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.core.os.bundleOf
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.hilt.navigation.fragment.hiltNavGraphViewModels
import androidx.navigation.fragment.findNavController
import coil.load
import com.google.android.material.snackbar.Snackbar
import dagger.hilt.android.AndroidEntryPoint
import ma.shs.app.R
import ma.shs.app.common.UiState
import ma.shs.app.databinding.FragmentMapBinding
import ma.shs.app.ui.common.applyStatusBarInset
import ma.shs.app.ui.common.collectWhenStarted
import ma.shs.app.ui.listing.ListingDetailViewModel
import ma.shs.app.ui.system.PermissionResult
import org.osmdroid.config.Configuration
import org.osmdroid.events.MapListener
import org.osmdroid.events.ScrollEvent
import org.osmdroid.events.ZoomEvent
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.overlay.CopyrightOverlay
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.mylocation.GpsMyLocationProvider
import org.osmdroid.views.overlay.mylocation.MyLocationNewOverlay
import java.text.NumberFormat

/**
 * Carte : tuiles OpenStreetMap avec leur attribution, une pastille de prix par annonce de l'emprise visible,
 * aperçu de l'annonce sélectionnée. La position de l'utilisateur n'est demandée que s'il touche le bouton
 * « Ma position » ; un refus laisse la carte utilisable.
 */
@AndroidEntryPoint
class MapFragment : Fragment(R.layout.fragment_map) {

    private val search: SearchViewModel by hiltNavGraphViewModels(R.id.nav_tenant)
    private val viewModel: MapViewModel by viewModels()
    private var _binding: FragmentMapBinding? = null
    private val binding get() = _binding!!

    private var myLocation: MyLocationNewOverlay? = null
    private var centered = false

    private val locationPermission =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { granted ->
            if (granted.values.any { it }) showMyLocation()
            else Snackbar.make(binding.root, R.string.map_location_denied, Snackbar.LENGTH_SHORT).show()
        }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        _binding = FragmentMapBinding.bind(view)
        binding.root.applyStatusBarInset()

        setUpMap()
        setUpChips()
        binding.cardPreview.setOnClickListener {
            val id = (viewModel.state.value as? UiState.Content)?.data?.selectedId ?: return@setOnClickListener
            findNavController().navigate(
                R.id.action_map_to_detail,
                bundleOf(ListingDetailViewModel.ARG_LISTING_ID to id)
            )
        }
        binding.btnMyLocation.setOnClickListener { onMyLocationClicked() }
        // Réponse de l'écran d'explication « Autorisation · Localisation » : on lance ensuite la demande système
        parentFragmentManager.setFragmentResultListener(PermissionResult.KEY, viewLifecycleOwner) { _, b ->
            if (b.getString(PermissionResult.PERMISSION) != PermissionResult.LOCATION) return@setFragmentResultListener
            if (b.getString(PermissionResult.CHOICE) == PermissionResult.DENY) {
                Snackbar.make(binding.root, R.string.map_location_denied, Snackbar.LENGTH_SHORT).show()
            } else {
                locationPermission.launch(
                    arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
                )
            }
        }

        collectWhenStarted(viewModel.state) { render(it) }
        collectWhenStarted(viewModel.campus) { campus ->
            if (campus != null && !centered) {
                centered = true
                binding.map.controller.setCenter(GeoPoint(campus.latitude, campus.longitude))
            }
            renderMarkers()
        }
        collectWhenStarted(viewModel.errors) {
            Snackbar.make(binding.root, R.string.map_load_error, Snackbar.LENGTH_SHORT).show()
        }
        collectWhenStarted(search.filters) { f ->
            binding.chipFilters.text = getString(R.string.search_chip_filters_count, f.activeCount)
            requestMarkers()
        }
    }

    private fun setUpMap() {
        val ctx = requireContext()
        // Obligatoire : sans nom d'application, le serveur de tuiles refuse les requêtes
        Configuration.getInstance().load(ctx, ctx.getSharedPreferences(OSMDROID_PREFS, 0))
        Configuration.getInstance().userAgentValue = ctx.packageName
        binding.map.apply {
            setTileSource(TileSourceFactory.MAPNIK)
            setMultiTouchControls(true)
            zoomController.setVisibility(org.osmdroid.views.CustomZoomButtonsController.Visibility.NEVER)
            controller.setZoom(DEFAULT_ZOOM)
            controller.setCenter(GeoPoint(DEFAULT_LAT, DEFAULT_LNG))
            // Attribution obligatoire des tuiles OpenStreetMap, dessinée par osmdroid d'après la source de tuiles
            overlays.add(CopyrightOverlay(ctx))
            addMapListener(object : MapListener {
                override fun onScroll(event: ScrollEvent?): Boolean {
                    requestMarkers()
                    return false
                }

                override fun onZoom(event: ZoomEvent?): Boolean {
                    requestMarkers()
                    return false
                }
            })
            // Première emprise connue seulement après la mise en page de la carte
            addOnFirstLayoutListener { _, _, _, _, _ -> requestMarkers() }
        }
    }

    private fun setUpChips() {
        binding.chipMap.isChecked = true
        binding.chipMap.isCheckable = false
        binding.chipList.isCheckable = false
        binding.chipFilters.isCheckable = false
        binding.chipList.setOnClickListener {
            val nav = findNavController()
            // On revient aux Résultats s'ils sont dans l'historique, sinon on les ouvre
            if (!nav.popBackStack(R.id.resultsFragment, false)) nav.navigate(R.id.action_map_to_results)
        }
        binding.chipFilters.setOnClickListener { findNavController().navigate(R.id.action_map_to_filters) }
    }

    /** Demande le rechargement pour l'emprise visible ; le ViewModel attend la fin du déplacement. */
    private fun requestMarkers() {
        val b = _binding ?: return
        if (!b.map.isLaidOut) return
        val box = b.map.boundingBox ?: return
        viewModel.onViewportChanged(
            MapBox(minLng = box.lonWest, minLat = box.latSouth, maxLng = box.lonEast, maxLat = box.latNorth),
            search.filters.value
        )
    }

    private fun render(state: UiState<MapContent>) {
        binding.progress.isVisible = state is UiState.Loading
        binding.tvMapEmpty.isVisible = state is UiState.Empty
        renderMarkers()
        renderPreview((state as? UiState.Content)?.data)
    }

    private fun renderMarkers() {
        val b = _binding ?: return
        val map = b.map
        map.overlays.removeAll { it is Marker }
        val content = (viewModel.state.value as? UiState.Content)?.data
        val integers = NumberFormat.getIntegerInstance()

        viewModel.campus.value?.let { campus ->
            map.overlays.add(
                Marker(map).apply {
                    position = GeoPoint(campus.latitude, campus.longitude)
                    icon = PriceMarker.create(requireContext(), campus.name, PriceMarker.Style.CAMPUS)
                    setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
                    title = campus.name
                    setOnMarkerClickListener { _, _ -> true } // repère seulement : pas d'aperçu
                }
            )
        }
        content?.items.orEmpty().forEach { item ->
            val lat = item.latitude ?: return@forEach
            val lng = item.longitude ?: return@forEach
            val selected = item.id == content?.selectedId
            map.overlays.add(
                Marker(map).apply {
                    position = GeoPoint(lat, lng)
                    icon = PriceMarker.create(
                        requireContext(),
                        getString(R.string.search_listing_price, integers.format(item.priceMonthly)),
                        if (selected) PriceMarker.Style.SELECTED else PriceMarker.Style.DEFAULT
                    )
                    setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
                    title = item.title
                    setOnMarkerClickListener { _, _ ->
                        viewModel.select(item.id)
                        true
                    }
                }
            )
        }
        map.invalidate()
    }

    private fun renderPreview(content: MapContent?) {
        val item = content?.selected
        binding.cardPreview.isVisible = item != null
        binding.tvSelection.isVisible = item != null
        if (content == null || item == null) return
        val integers = NumberFormat.getIntegerInstance()
        val decimals = NumberFormat.getNumberInstance().apply { maximumFractionDigits = 1 }

        binding.tvSelection.text = getString(
            R.string.map_selection, content.selectedPosition, content.items.size, integers.format(item.priceMonthly)
        )
        binding.tvPreviewPrice.text = getString(
            R.string.search_listing_price, integers.format(item.priceMonthly)
        ) + " " + getString(R.string.search_listing_per_month)
        binding.tvPreviewTitle.text = item.title
        binding.tvPreviewMeta.text =
            if (item.distanceKm == null) getString(R.string.map_preview_meta, item.compatibilityPercent)
            else getString(R.string.map_preview_meta_distance, item.compatibilityPercent, decimals.format(item.distanceKm))
        binding.ivPreviewCover.load(item.coverUrl) { crossfade(true) }
        binding.chipPreviewVerified.isVisible = item.verified
        binding.chipPreviewRisk.bindRisk(item.risk)
    }

    private fun onMyLocationClicked() {
        val granted = ContextCompat.checkSelfPermission(
            requireContext(), Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(
                requireContext(), Manifest.permission.ACCESS_COARSE_LOCATION
            ) == PackageManager.PERMISSION_GRANTED
        if (granted) showMyLocation() else findNavController().navigate(R.id.action_map_to_perm_location)
    }

    /** Affiche et suit la position tant que l'écran est ouvert (désactivé dans onPause, jamais en arrière-plan). */
    @SuppressLint("MissingPermission") // appelé seulement après vérification ou réponse positive du système
    private fun showMyLocation() {
        val b = _binding ?: return
        val overlay = myLocation ?: MyLocationNewOverlay(GpsMyLocationProvider(requireContext()), b.map).also {
            myLocation = it
            b.map.overlays.add(it)
        }
        overlay.enableMyLocation()
        overlay.runOnFirstFix {
            activity?.runOnUiThread {
                val here = overlay.myLocation
                if (_binding != null && here != null) _binding?.map?.controller?.animateTo(here)
            }
        }
    }

    override fun onResume() {
        super.onResume()
        _binding?.map?.onResume()
        myLocation?.enableMyLocation()
    }

    override fun onPause() {
        myLocation?.disableMyLocation()
        _binding?.map?.onPause()
        super.onPause()
    }

    override fun onDestroyView() {
        myLocation?.disableMyLocation()
        myLocation = null
        _binding?.map?.onDetach() // libère les tuiles et les écouteurs : sans cela la mémoire fuit
        _binding = null
        super.onDestroyView()
    }

    private companion object {
        const val OSMDROID_PREFS = "osmdroid"
        const val DEFAULT_ZOOM = 14.0

        // Repli quand l'établissement du profil n'est pas connu : centre d'Al Hoceïma
        const val DEFAULT_LAT = 35.2446
        const val DEFAULT_LNG = -3.9320
    }
}
