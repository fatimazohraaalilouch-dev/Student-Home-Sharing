package ma.shs.app.data.tenant

import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import ma.shs.app.ui.profile.EstablishmentUi
import ma.shs.app.ui.profile.TenantProfileDraft
import retrofit2.Retrofit
import javax.inject.Inject

interface TenantProfileRepository {
    suspend fun establishments(): List<EstablishmentUi>
    suspend fun save(draft: TenantProfileDraft, language: String)

    /** Position de l'établissement du profil, pour centrer la carte ; nulle si le profil n'est pas encore rempli. */
    suspend fun campusPoint(): CampusPoint? = null
}

/** Établissement du profil : nom et position. */
data class CampusPoint(val name: String, val latitude: Double, val longitude: Double)

class RemoteTenantProfileRepository @Inject constructor(private val api: TenantApi) : TenantProfileRepository {

    override suspend fun establishments() = api.establishments().map {
        EstablishmentUi(it.id, it.name, listOfNotNull(it.universityName, it.city).joinToString(" · "))
    }

    override suspend fun campusPoint(): CampusPoint? {
        val profile = api.profile()
        val e = api.establishments().firstOrNull { it.id == profile.establishmentId } ?: return null
        return CampusPoint(e.name, e.latitude, e.longitude)
    }

    override suspend fun save(draft: TenantProfileDraft, language: String) {
        val establishment = checkNotNull(draft.establishment) { "établissement obligatoire" }
        api.updateMe(UserUpdateDto(language))
        api.saveProfile(
            TenantProfileDto(
                establishmentId = establishment.id,
                budgetMin = null, // décision 4 : budget min non saisi
                budgetMax = draft.budgetMax.toDouble(),
                maxDistanceKm = draft.maxDistanceKm.toDouble(),
                preferredTypes = draft.preferredTypes.map { it.code },
                requiredAmenities = draft.requiredAmenities.map { it.code },
                importanceBudget = draft.importanceBudget,
                importanceDistance = draft.importanceDistance,
                importanceAmenities = draft.importanceAmenities,
                importanceRating = draft.importanceRating
            )
        )
    }
}

@Module
@InstallIn(SingletonComponent::class)
abstract class TenantBindings {
    @Binds abstract fun repo(impl: RemoteTenantProfileRepository): TenantProfileRepository

    companion object {
        @Provides fun api(retrofit: Retrofit): TenantApi = retrofit.create(TenantApi::class.java)
    }
}