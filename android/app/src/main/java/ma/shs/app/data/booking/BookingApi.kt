package ma.shs.app.data.booking

import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import retrofit2.Retrofit
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.POST
import retrofit2.http.Path
import retrofit2.http.Query
import javax.inject.Inject

/** BookingStatus de docs/openapi.yaml. */
enum class BookingStatus { REQUESTED, ACCEPTED, REFUSED, CANCELLED, COMPLETED }

/** « active » = En cours, « history » = Historique (paramètre scope de GET /me/bookings). */
enum class BookingScope(val value: String) { ACTIVE("active"), HISTORY("history") }

/** Partie de ListingCard utile aux écrans de réservation. */
data class BookingListingDto(
    val id: String,
    val title: String?,
    val city: String?,
    val coverUrl: String?,
    val priceMonthly: Double?
)

/** Dates au format ISO yyyy-MM-dd, montants en MAD. */
data class BookingDto(
    val id: String,
    val reference: String,
    val listing: BookingListingDto?,
    val startDate: String,
    val endDate: String,
    val message: String?,
    val status: BookingStatus,
    val monthlyPrice: Double?,
    val serviceFee: Double?,
    val totalEstimated: Double?,
    val canReview: Boolean?,
    val createdAt: String?
)

data class BookingRequestDto(val startDate: String, val endDate: String, val message: String?)

interface BookingApi {
    // En-tête de l'écran Demande : GET /listings/{id} (le détail côté lot B n'est pas encore branché sur Android)
    @GET("listings/{id}")
    suspend fun listing(@Path("id") listingId: String): BookingListingDto
    // Locataire
    @POST("listings/{id}/bookings")
    suspend fun request(@Path("id") listingId: String, @Body body: BookingRequestDto): BookingDto

    @GET("me/bookings")
    suspend fun mine(@Query("scope") scope: String): List<BookingDto>

    @GET("bookings/{id}")
    suspend fun detail(@Path("id") id: String): BookingDto

    @POST("bookings/{id}/cancel")
    suspend fun cancel(@Path("id") id: String): BookingDto

    // Propriétaire
    @GET("me/booking-requests")
    suspend fun ownerRequests(): List<BookingDto>

    @POST("bookings/{id}/accept")
    suspend fun accept(@Path("id") id: String): BookingDto

    @POST("bookings/{id}/refuse")
    suspend fun refuse(@Path("id") id: String): BookingDto
}

/** Les erreurs (409 BOOKING_DATES_CONFLICT, BOOKING_INVALID_STATE…) sont levées telles quelles : le ViewModel les traduit avec ErrorMapper. */
interface BookingRepository {
    suspend fun request(listingId: String, startDate: String, endDate: String, message: String?): BookingDto
    suspend fun mine(scope: BookingScope): List<BookingDto>
    suspend fun detail(id: String): BookingDto
    suspend fun cancel(id: String): BookingDto
    suspend fun ownerRequests(): List<BookingDto>
    suspend fun accept(id: String): BookingDto
    suspend fun refuse(id: String): BookingDto
    suspend fun listing(id: String): BookingListingDto
}

class RemoteBookingRepository @Inject constructor(private val api: BookingApi) : BookingRepository {
    override suspend fun request(listingId: String, startDate: String, endDate: String, message: String?) =
        api.request(listingId, BookingRequestDto(startDate, endDate, message?.takeIf { it.isNotBlank() }))

    override suspend fun mine(scope: BookingScope) = api.mine(scope.value)
    override suspend fun detail(id: String) = api.detail(id)
    override suspend fun cancel(id: String) = api.cancel(id)
    override suspend fun ownerRequests() = api.ownerRequests()
    override suspend fun accept(id: String) = api.accept(id)
    override suspend fun refuse(id: String) = api.refuse(id)
    override suspend fun listing(id: String) = api.listing(id)
}

@Module
@InstallIn(SingletonComponent::class)
abstract class BookingBindings {
    @Binds abstract fun repo(impl: RemoteBookingRepository): BookingRepository

    companion object {
        @Provides fun api(retrofit: Retrofit): BookingApi = retrofit.create(BookingApi::class.java)
    }
}