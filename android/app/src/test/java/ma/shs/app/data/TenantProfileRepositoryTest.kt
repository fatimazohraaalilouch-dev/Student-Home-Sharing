package ma.shs.app.data

import kotlinx.coroutines.runBlocking
import ma.shs.app.ui.profile.Amenity
import ma.shs.app.ui.profile.EstablishmentUi
import ma.shs.app.ui.profile.ListingType
import ma.shs.app.ui.profile.TenantProfileDraft
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import retrofit2.HttpException
import retrofit2.Response

private fun httpError(code: Int, body: String) =
    HttpException(Response.error<Any>(code, body.toResponseBody("application/json".toMediaType())))

private class FakeApi(
    private val onGetProfile: () -> TenantProfileDto = { throw httpError(404, """{"code":"NOT_FOUND"}""") },
    private val onEstablishments: (String?) -> List<EstablishmentDto> = { emptyList() }
) : TenantApi {
    var sent: TenantProfileDto? = null
    var lastQuery: String? = "non appelé"

    override suspend fun getProfile() = onGetProfile()

    override suspend fun saveProfile(body: TenantProfileDto): TenantProfileDto {
        sent = body
        return body
    }

    override suspend fun establishments(query: String?): List<EstablishmentDto> {
        lastQuery = query
        return onEstablishments(query)
    }
}

class TenantProfileRepositoryTest {

    @Test
    fun profilInexistant_404_donneNull() = runBlocking {
        assertNull(ApiTenantProfileRepository(FakeApi()).load())
    }

    @Test(expected = HttpException::class)
    fun autreErreurHttp_estRelancee() {
        val api = FakeApi(onGetProfile = { throw httpError(500, "") })
        runBlocking { ApiTenantProfileRepository(api).load() }
    }

    @Test
    fun profilRecu_estConvertiEtRameneSurLaGrille() = runBlocking {
        val api = FakeApi(onGetProfile = {
            TenantProfileDto(
                establishmentId = "abc", budgetMax = 1750.0, maxDistanceKm = 2.7,
                preferredTypes = listOf("STUDIO", "INCONNU"), requiredAmenities = listOf("WIFI"),
                importanceBudget = 80, importanceDistance = null
            )
        })
        val d = ApiTenantProfileRepository(api).load()!!
        assertEquals("abc", d.establishment?.id)
        assertEquals(1800, d.budgetMax)
        assertEquals(2.5f, d.maxDistanceKm, 0f)
        assertEquals(setOf(ListingType.STUDIO), d.preferredTypes)
        assertEquals(setOf(Amenity.WIFI), d.requiredAmenities)
        assertEquals(80, d.importanceBudget)
        assertEquals(75, d.importanceDistance)
    }

    @Test
    fun envoi_respecteLeSchemaOpenApi() = runBlocking {
        val api = FakeApi()
        val draft = TenantProfileDraft(
            establishment = EstablishmentUi("e1", "ENSAH", ""),
            budgetMax = 1200, maxDistanceKm = 1.5f,
            preferredTypes = setOf(ListingType.SHARED_ROOM),
            requiredAmenities = setOf(Amenity.AIR_CONDITIONING, Amenity.DESK)
        )
        ApiTenantProfileRepository(api).save(draft)
        val sent = api.sent!!
        assertEquals("e1", sent.establishmentId)
        assertNull(sent.budgetMin)
        assertEquals(1200.0, sent.budgetMax, 0.0)
        assertEquals(1.5, sent.maxDistanceKm, 0.0)
        assertEquals(listOf("SHARED_ROOM"), sent.preferredTypes)
        assertTrue(sent.requiredAmenities.containsAll(listOf("AIR_CONDITIONING", "DESK")))
        assertEquals(90, sent.importanceBudget)
        assertEquals(40, sent.importanceRating)
    }

    @Test
    fun rechercheVide_neEnvoieAucunParametre_etLaDescriptionJointVilleEtUniversite() = runBlocking {
        val api = FakeApi(onEstablishments = {
            listOf(EstablishmentDto("1", "ENSAH", universityName = "Université A", city = "Al Hoceima"))
        })
        val result = ApiTenantProfileRepository(api).searchEstablishments("   ")
        assertNull(api.lastQuery)
        assertEquals(EstablishmentUi("1", "ENSAH", "Al Hoceima · Université A"), result.single())
    }
}
