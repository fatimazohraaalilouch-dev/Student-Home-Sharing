package ma.shs.app.ui.owner.publish

import android.net.Uri
import ma.shs.app.ui.profile.Amenity
import ma.shs.app.ui.profile.ListingType
import java.time.LocalDate

/** [localUri] pour l'affichage immédiat ; [remoteUrl] est relative (/media/..., décision 37). */
data class PhotoUi(val id: String, val localUri: Uri?, val remoteUrl: String?)

/** Brouillon partagé par les 6 écrans. Le serveur garde le brouillon (draftStep) ; ici, l'état de l'écran. */
data class PublishDraft(
    val listingId: String? = null,
    val title: String = "", val description: String = "", val type: ListingType? = null,
    val price: String = "", val chargesIncluded: Boolean = true,
    val deposit: String = "", val depositEdited: Boolean = false, val availableFrom: LocalDate? = null,
    val surface: String = "", val bedrooms: String = "", val furnished: Boolean = true,
    val amenities: Set<Amenity> = emptySet(),
    val addressText: String = "", val city: String = "",
    val latitude: Double? = null, val longitude: Double? = null,
    val photos: List<PhotoUi> = emptyList(),
    val distanceKm: Double? = null
) {
    companion object { const val MAX_PHOTOS = 10 }
}

/** Champs requis par étape (docs : maquette + décision 40). */
object PublishRules {
    fun info(d: PublishDraft) = d.title.isNotBlank() && d.description.isNotBlank() && d.type != null
    fun price(d: PublishDraft) = (d.price.toDoubleOrNull() ?: 0.0) > 0.0 && d.availableFrom != null
    fun location(d: PublishDraft) =
        d.addressText.isNotBlank() && d.city.isNotBlank() && d.latitude != null && d.longitude != null
    fun photos(d: PublishDraft) = d.photos.isNotEmpty()
}