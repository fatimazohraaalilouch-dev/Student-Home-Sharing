package ma.shs.app.ui.owner.publish

import android.os.Bundle
import android.view.MotionEvent
import android.view.View
import androidx.core.widget.doAfterTextChanged
import androidx.fragment.app.Fragment
import androidx.hilt.navigation.fragment.hiltNavGraphViewModels
import androidx.navigation.fragment.findNavController
import dagger.hilt.android.AndroidEntryPoint
import ma.shs.app.R
import ma.shs.app.databinding.FragmentPublishLocationBinding
import org.osmdroid.config.Configuration
import org.osmdroid.events.MapListener
import org.osmdroid.events.ScrollEvent
import org.osmdroid.events.ZoomEvent
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.GeoPoint

/** Publication 4/5 : adresse, ville, position du repère (OpenStreetMap, comme la maquette). */
@AndroidEntryPoint
class PublishLocationFragment : Fragment(R.layout.fragment_publish_location) {

    private val vm: PublishViewModel by hiltNavGraphViewModels(R.id.nav_owner_publish)
    private var _binding: FragmentPublishLocationBinding? = null
    private val binding get() = _binding!!

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        _binding = FragmentPublishLocationBinding.bind(view)
        binding.header.render(4, R.string.publish_step_location)
        binding.header.btnBack.setOnClickListener { findNavController().navigateUp() }
        binding.footer.btnNext.setText(R.string.publish_next_photos)

        val d = vm.draft.value
        binding.etAddress.setText(d.addressText)
        binding.etCity.setText(d.city)
        binding.etAddress.doAfterTextChanged { t -> vm.update { it.copy(addressText = t.toString()) } }
        binding.etCity.doAfterTextChanged { t -> vm.update { it.copy(city = t.toString()) } }

        Configuration.getInstance().userAgentValue = requireContext().packageName
        binding.map.apply {
            setTileSource(TileSourceFactory.MAPNIK)
            setMultiTouchControls(true)
            zoomController.setVisibility(org.osmdroid.views.CustomZoomButtonsController.Visibility.NEVER)
            controller.setZoom(17.0)
            controller.setCenter(GeoPoint(d.latitude ?: DEFAULT_LAT, d.longitude ?: DEFAULT_LNG))
            addMapListener(object : MapListener {
                override fun onScroll(event: ScrollEvent?): Boolean { publishCenter(); return false }
                override fun onZoom(event: ZoomEvent?): Boolean = false
            })
            // La carte est dans un ScrollView : on garde les gestes pour la carte
            setOnTouchListener { v, e ->
                v.parent.requestDisallowInterceptTouchEvent(e.actionMasked != MotionEvent.ACTION_UP && e.actionMasked != MotionEvent.ACTION_CANCEL)
                false
            }
        }
        binding.btnZoomIn.setOnClickListener { binding.map.controller.zoomIn() }
        binding.btnZoomOut.setOnClickListener { binding.map.controller.zoomOut() }
        publishCenter() // position par défaut valide dès l'ouverture

        wireStep(vm, 4, binding.footer.btnNext, PublishRules::location, R.id.action_publish_location_to_photos)
    }

    private fun publishCenter() {
        val c = binding.map.mapCenter
        vm.update { it.copy(latitude = c.latitude, longitude = c.longitude) }
    }

    override fun onResume() { super.onResume(); _binding?.map?.onResume() }
    override fun onPause() { _binding?.map?.onPause(); super.onPause() }
    override fun onDestroyView() { _binding?.map?.onDetach(); _binding = null; super.onDestroyView() }

    private companion object {
        // Centre de départ : Al Hoceïma (maquette). TODO : centrer sur l'établissement du profil si disponible
        const val DEFAULT_LAT = 35.2446
        const val DEFAULT_LNG = -3.9320
    }
}