package ma.shs.app.data

import ma.shs.app.ui.profile.Amenity
import ma.shs.app.ui.profile.EstablishmentUi
import ma.shs.app.ui.profile.ListingType
import ma.shs.app.ui.profile.TenantProfileDraft
import ma.shs.app.ui.profile.snapBudget
import ma.shs.app.ui.profile.snapDistance
import retrofit2.HttpException

/** Accès au profil de recherche et aux établissements (le ViewModel ne connaît que cette interface). */
interface TenantProfileRepository {
    /** Renvoie null si le profil n'existe pas encore (404). */
    suspend fun load(): TenantProfileDraft?

    suspend fun save(draft: TenantProfileDraft)

    suspend fun searchEstablishments(query: String): List<EstablishmentUi>
}

class ApiTenantProfileRepository(private val api: TenantApi) : TenantProfileRepository {

    override suspend fun load(): TenantProfileDraft? = try {
        api.getProfile().toDraft()
    } catch (e: HttpException) {
        if (e.code() == 404) null else throw e
    }

    override suspend fun save(draft: TenantProfileDraft) {
        api.saveProfile(draft.toDto())
    }

    override suspend fun searchEstablishments(query: String): List<EstablishmentUi> =
        api.establishments(query.trim().ifEmpty { null }).map { it.toUi() }
}

/** Le brouillon doit avoir un établissement : sinon c'est une erreur de programmation, pas de réseau. */
internal fun TenantProfileDraft.toDto(): TenantProfileDto = TenantProfileDto(
    establishmentId = requireNotNull(establishment) { "établissement manquant" }.id,
    budgetMin = null,
    budgetMax = budgetMax.toDouble(),
    maxDistanceKm = maxDistanceKm.toDouble(),
    preferredTypes = preferredTypes.map { it.code },
    requiredAmenities = requiredAmenities.map { it.code },
    importanceBudget = importanceBudget,
    importanceDistance = importanceDistance,
    importanceAmenities = importanceAmenities,
    importanceRating = importanceRating
)

/** Le nom de l'établissement n'est pas dans TenantProfile : il est complété par la recherche (voir TenantProfileViewModel). */
internal fun TenantProfileDto.toDraft(): TenantProfileDraft {
    val defaults = TenantProfileDraft()
    return TenantProfileDraft(
        establishment = EstablishmentUi(establishmentId, "", ""),
        budgetMax = snapBudget(budgetMax),
        maxDistanceKm = snapDistance(maxDistanceKm),
        preferredTypes = preferredTypes.mapNotNull { code -> ListingType.values().firstOrNull { it.code == code } }.toSet(),
        requiredAmenities = requiredAmenities.mapNotNull { code -> Amenity.values().firstOrNull { it.code == code } }.toSet(),
        importanceBudget = importanceBudget ?: defaults.importanceBudget,
        importanceDistance = importanceDistance ?: defaults.importanceDistance,
        importanceAmenities = importanceAmenities ?: defaults.importanceAmenities,
        importanceRating = importanceRating ?: defaults.importanceRating
    )
}

internal fun EstablishmentDto.toUi(): EstablishmentUi = EstablishmentUi(
    id = id,
    name = name,
    description = listOfNotNull(city, universityName).filter { it.isNotBlank() }.joinToString(" · ")
)
