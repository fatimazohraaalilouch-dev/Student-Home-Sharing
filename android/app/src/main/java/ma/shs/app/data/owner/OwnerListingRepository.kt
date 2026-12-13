package ma.shs.app.data.owner

import android.content.Context
import android.net.Uri
import androidx.annotation.StringRes
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import ma.shs.app.R
import ma.shs.app.ui.owner.listings.MyListingUi
import ma.shs.app.ui.owner.listings.OwnerListingStatus
import ma.shs.app.ui.owner.listings.ProofState
import ma.shs.app.ui.owner.publish.PhotoUi
import ma.shs.app.ui.owner.publish.PublishDraft
import ma.shs.app.ui.search.RiskLevel
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.RequestBody.Companion.toRequestBody
import retrofit2.Retrofit
import javax.inject.Inject

/** Photo refusée avant envoi (type ou taille, décision 35). */
class PhotoRejected(@StringRes val messageRes: Int) : Exception()

interface OwnerListingRepository {
    suspend fun myListings(): List<MyListingUi>
    suspend fun save(draft: PublishDraft, step: Int): ListingDetailDto
    suspend fun addPhoto(listingId: String, uri: Uri): PhotoUi
    suspend fun deletePhoto(listingId: String, photoId: String)
    suspend fun reorder(listingId: String, photoIds: List<String>)
    suspend fun submit(listingId: String)
}

class RemoteOwnerListingRepository @Inject constructor(
    private val api: OwnerApi,
    @ApplicationContext private val context: Context
) : OwnerListingRepository {

    override suspend fun myListings(): List<MyListingUi> = api.list().map { it.toUi() }

    override suspend fun save(draft: PublishDraft, step: Int): ListingDetailDto {
        val dto = draft.toDto(step)
        return draft.listingId?.let { api.update(it, dto) } ?: api.create(dto)
    }

    override suspend fun addPhoto(listingId: String, uri: Uri): PhotoUi {
        val resolver = context.contentResolver
        val mime = resolver.getType(uri)
        if (mime != "image/jpeg" && mime != "image/png") throw PhotoRejected(R.string.publish_photo_invalid)
        val bytes = resolver.openInputStream(uri)?.use { it.readBytes() } ?: throw PhotoRejected(R.string.publish_photo_invalid)
        if (bytes.size > MAX_BYTES) throw PhotoRejected(R.string.publish_photo_too_big)
        val ext = if (mime == "image/png") "png" else "jpg"
        val part = MultipartBody.Part.createFormData("file", "photo.$ext", bytes.toRequestBody(mime.toMediaType()))
        val dto = api.addPhoto(listingId, part)
        return PhotoUi(dto.id, uri, dto.url)
    }

    override suspend fun deletePhoto(listingId: String, photoId: String) = api.deletePhoto(listingId, photoId)
    override suspend fun reorder(listingId: String, photoIds: List<String>) = api.order(listingId, PhotoOrderDto(photoIds))
    override suspend fun submit(listingId: String) { api.submit(listingId) }

    private fun MyListingDto.toUi() = MyListingUi(
        id = id,
        title = title.orEmpty(),
        priceMonthly = priceMonthly ?: 0.0,
        city = city.orEmpty(),
        coverUrl = MediaUrls.absolute(coverUrl),
        status = OwnerListingStatus.from(status),
        proof = ProofState.from(proofStatus),
        risk = riskLevel?.let { runCatching { RiskLevel.valueOf(it) }.getOrNull() }
    )

    private fun PublishDraft.toDto(step: Int) = when (step) {
        1 -> ListingDraftDto(title = title.trim(), description = description.trim(), type = type?.code, draftStep = 2)
        2 -> ListingDraftDto(
            priceMonthly = price.toDoubleOrNull(), chargesIncluded = chargesIncluded,
            depositAmount = deposit.toDoubleOrNull(), availableFrom = availableFrom?.toString(), draftStep = 3
        )
        3 -> ListingDraftDto(
            surfaceM2 = surface.toDoubleOrNull(), bedrooms = bedrooms.toIntOrNull(), furnished = furnished,
            amenities = amenities.map { it.code }, draftStep = 4
        )
        4 -> ListingDraftDto(
            addressText = addressText.trim(), city = city.trim(), latitude = latitude, longitude = longitude, draftStep = 5
        )
        else -> ListingDraftDto(draftStep = 6)
    }

    private companion object { const val MAX_BYTES = 5 * 1024 * 1024 }
}

@Module
@InstallIn(SingletonComponent::class)
abstract class OwnerBindings {
    @Binds abstract fun repo(impl: RemoteOwnerListingRepository): OwnerListingRepository

    companion object {
        @Provides fun api(retrofit: Retrofit): OwnerApi = retrofit.create(OwnerApi::class.java)
    }
}
