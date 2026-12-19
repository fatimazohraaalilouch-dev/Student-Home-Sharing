package ma.shs.app.data.feedback

import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import retrofit2.Retrofit
import retrofit2.http.Body
import retrofit2.http.POST
import retrofit2.http.Path
import javax.inject.Inject

/** ReportReason de docs/openapi.yaml : les 5 motifs de la maquette « Signalement » correspondent un pour un. */
enum class ReportReason { DUPLICATE, SUSPICIOUS_PRICE, FAKE_PHOTOS, PAYMENT_OUTSIDE_PLATFORM, OTHER }

data class ReportRequestDto(val reason: String, val details: String?)

data class ReviewRequestDto(val rating: Int, val comment: String?)

/** Avis publié. authorName est déjà réduit à « Prénom N. » par le serveur. */
data class ReviewDto(
    val id: String?,
    val rating: Int?,
    val comment: String?,
    val authorName: String?,
    val createdAt: String?
)

interface FeedbackApi {
    /** 201 sans corps. 409 ALREADY_REPORTED, 403 (sa propre annonce), 404, 400. */
    @POST("listings/{id}/reports")
    suspend fun report(@Path("id") listingId: String, @Body body: ReportRequestDto)

    /** 201 avec l'avis. 422 INVALID_STATE (séjour non terminé ou avis déjà publié), 404, 400. */
    @POST("bookings/{id}/review")
    suspend fun review(@Path("id") bookingId: String, @Body body: ReviewRequestDto): ReviewDto
}

/** Les erreurs HTTP sont levées telles quelles : le ViewModel les traduit avec ErrorMapper. */
interface FeedbackRepository {
    suspend fun report(listingId: String, reason: ReportReason, details: String?)
    suspend fun review(bookingId: String, rating: Int, comment: String?): ReviewDto
}

class RemoteFeedbackRepository @Inject constructor(private val api: FeedbackApi) : FeedbackRepository {
    // Un champ vide n'est pas envoyé : le serveur le stocke alors comme « absent ».
    override suspend fun report(listingId: String, reason: ReportReason, details: String?) =
        api.report(listingId, ReportRequestDto(reason.name, details?.trim()?.takeIf { it.isNotEmpty() }))

    override suspend fun review(bookingId: String, rating: Int, comment: String?) =
        api.review(bookingId, ReviewRequestDto(rating, comment?.trim()?.takeIf { it.isNotEmpty() }))
}

@Module
@InstallIn(SingletonComponent::class)
abstract class FeedbackBindings {
    @Binds abstract fun repo(impl: RemoteFeedbackRepository): FeedbackRepository

    companion object {
        @Provides fun api(retrofit: Retrofit): FeedbackApi = retrofit.create(FeedbackApi::class.java)
    }
}
