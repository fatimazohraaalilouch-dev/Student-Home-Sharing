package ma.shs.app.ui.owner.publish

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.view.View
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.fragment.app.Fragment
import androidx.hilt.navigation.fragment.hiltNavGraphViewModels
import androidx.navigation.fragment.findNavController
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.RecyclerView
import dagger.hilt.android.AndroidEntryPoint
import ma.shs.app.R
import ma.shs.app.databinding.FragmentPublishPhotosBinding
import ma.shs.app.ui.common.collectWhenStarted
import ma.shs.app.ui.system.PermissionResult
import java.io.File

/** Publication 5/5 : photos (caméra, galerie), suppression, réordonnancement par appui long. */
@AndroidEntryPoint
class PublishPhotosFragment : Fragment(R.layout.fragment_publish_photos) {

    private val vm: PublishViewModel by hiltNavGraphViewModels(R.id.nav_owner_publish)
    private var _binding: FragmentPublishPhotosBinding? = null
    private val binding get() = _binding!!
    private var cameraUri: Uri? = null

    private val adapter = PublishPhotoAdapter(onRemove = { vm.removePhoto(it.id) }, onAdd = { pickFromGallery() })

    private val galleryPicker = registerForActivityResult(
        ActivityResultContracts.PickMultipleVisualMedia(PublishDraft.MAX_PHOTOS)
    ) { vm.addPhotos(it) }

    private val takePicture = registerForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        if (ok) cameraUri?.let { vm.addPhotos(listOf(it)) }
    }

    private val cameraPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) launchCamera() else snack(R.string.publish_camera_denied)
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        _binding = FragmentPublishPhotosBinding.bind(view)
        binding.header.render(5, R.string.publish_step_photos)
        binding.header.btnBack.setOnClickListener { findNavController().navigateUp() }
        binding.footer.btnNext.setText(R.string.publish_next_recap)

        binding.rvPhotos.layoutManager = GridLayoutManager(requireContext(), 2)
        binding.rvPhotos.adapter = adapter
        attachDragAndDrop()

        binding.btnGallery.setOnClickListener { pickFromGallery() }
        binding.btnCamera.setOnClickListener {
            val granted = ContextCompat.checkSelfPermission(requireContext(), Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
            if (granted) launchCamera() else findNavController().navigate(R.id.action_publish_photos_to_perm_camera)
        }
        // Réponse de l'écran « Autorisation · Caméra » (maquette) : on lance ensuite la demande système
        parentFragmentManager.setFragmentResultListener(PermissionResult.KEY, viewLifecycleOwner) { _, b ->
            val allowed = b.getString(PermissionResult.CHOICE) != PermissionResult.DENY
            if (allowed && b.getString(PermissionResult.PERMISSION) == PermissionResult.CAMERA) {
                cameraPermission.launch(Manifest.permission.CAMERA)
            }
        }

        collectWhenStarted(vm.draft) { d ->
            adapter.submit(d.photos)
            binding.tvCount.text = getString(R.string.publish_photos_count, d.photos.size, PublishDraft.MAX_PHOTOS)
        }
        collectWhenStarted(vm.messages) { snack(it) }
        collectWhenStarted(vm.uploading) { binding.footer.btnNext.isEnabled = !it && PublishRules.photos(vm.draft.value) }

        wireStep(vm, 5, binding.footer.btnNext, { PublishRules.photos(it) && !vm.uploading.value }, R.id.action_publish_photos_to_recap)
    }

    private fun pickFromGallery() {
        // Sélecteur système : aucune permission requise (écart noté : pas d'écran « Autorisation · Galerie »)
        galleryPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
    }

    private fun launchCamera() {
        val dir = File(requireContext().cacheDir, "publish").apply { mkdirs() }
        val file = File(dir, "cam_${System.currentTimeMillis()}.jpg")
        val uri = FileProvider.getUriForFile(requireContext(), "${requireContext().packageName}.publish.fileprovider", file)
        cameraUri = uri
        takePicture.launch(uri)
    }

    private fun attachDragAndDrop() {
        val callback = object : ItemTouchHelper.SimpleCallback(
            ItemTouchHelper.UP or ItemTouchHelper.DOWN or ItemTouchHelper.START or ItemTouchHelper.END, 0
        ) {
            private var moved = false
            override fun getMovementFlags(rv: RecyclerView, vh: RecyclerView.ViewHolder) =
                if (vh is PublishPhotoAdapter.PhotoHolder) super.getMovementFlags(rv, vh) else 0

            override fun onMove(rv: RecyclerView, vh: RecyclerView.ViewHolder, target: RecyclerView.ViewHolder): Boolean {
                if (target !is PublishPhotoAdapter.PhotoHolder) return false
                adapter.move(vh.bindingAdapterPosition, target.bindingAdapterPosition)
                moved = true
                return true
            }

            override fun onSwiped(vh: RecyclerView.ViewHolder, direction: Int) = Unit

            override fun clearView(rv: RecyclerView, vh: RecyclerView.ViewHolder) {
                super.clearView(rv, vh)
                if (moved) { moved = false; vm.reorder(adapter.photos.map { it.id }) } // une seule requête, au relâchement
            }
        }
        ItemTouchHelper(callback).attachToRecyclerView(binding.rvPhotos)
    }

    override fun onDestroyView() { _binding = null; super.onDestroyView() }
}