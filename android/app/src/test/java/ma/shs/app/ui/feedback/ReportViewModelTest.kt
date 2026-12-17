package ma.shs.app.ui.feedback

import androidx.lifecycle.SavedStateHandle
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import ma.shs.app.common.ApiErrorCode
import ma.shs.app.common.UiState
import ma.shs.app.data.feedback.FeedbackRepository
import ma.shs.app.data.feedback.ReportReason
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import retrofit2.HttpException
import retrofit2.Response

@OptIn(ExperimentalCoroutinesApi::class)
class ReportViewModelTest {
    private val repository = mockk<FeedbackRepository>()

    @Before fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())
    @After fun tearDown() = Dispatchers.resetMain()

    private fun viewModel() = ReportViewModel(SavedStateHandle(mapOf("listingId" to "l1")), repository)

    private fun httpError(status: Int, code: String) = HttpException(
        Response.error<Any>(status, """{"code":"$code","message":"x"}""".toResponseBody("application/json".toMediaType()))
    )

    @Test fun lesCinqMotifsDeLaMaquetteSontLesCinqValeursDuContrat() {
        assertEquals(
            listOf("DUPLICATE", "SUSPICIOUS_PRICE", "FAKE_PHOTOS", "PAYMENT_OUTSIDE_PLATFORM", "OTHER"),
            ReportReason.values().map { it.name }
        )
    }

    @Test fun sansMotif_rienNEstEnvoye() {
        val vm = viewModel()
        vm.submit()
        assertNull(vm.result.value)
        coVerify(exactly = 0) { repository.report(any(), any(), any()) }
    }

    @Test fun avecMotifEtDetails_envoieLeSignalementPuisDonneLeMotif() {
        coEvery { repository.report("l1", ReportReason.PAYMENT_OUTSIDE_PLATFORM, "acompte demandé") } returns Unit
        val vm = viewModel()
        vm.select(ReportReason.PAYMENT_OUTSIDE_PLATFORM)
        vm.setDetails("acompte demandé")
        vm.submit()
        val result = vm.result.value
        assertTrue(result is UiState.Content)
        assertEquals(ReportReason.PAYMENT_OUTSIDE_PLATFORM, (result as UiState.Content).data)
        coVerify(exactly = 1) { repository.report("l1", ReportReason.PAYMENT_OUTSIDE_PLATFORM, "acompte demandé") }
    }

    @Test fun detailsFacultatifs_unMotifSuffit() {
        coEvery { repository.report("l1", ReportReason.FAKE_PHOTOS, "") } returns Unit
        val vm = viewModel()
        vm.select(ReportReason.FAKE_PHOTOS)
        vm.submit()
        assertTrue(vm.result.value is UiState.Content)
    }

    @Test fun detailsTropLongs_sontCoupesALaLimiteDuContrat() {
        coEvery { repository.report(any(), any(), any()) } returns Unit
        val vm = viewModel()
        vm.select(ReportReason.OTHER)
        vm.setDetails("x".repeat(1500))
        vm.submit()
        coVerify { repository.report("l1", ReportReason.OTHER, "x".repeat(ReportViewModel.MAX_DETAILS)) }
    }

    @Test fun dejaSignale409_donneAlreadyReported() {
        coEvery { repository.report(any(), any(), any()) } throws httpError(409, "ALREADY_REPORTED")
        val vm = viewModel()
        vm.select(ReportReason.DUPLICATE)
        vm.submit()
        val result = vm.result.value
        assertTrue(result is UiState.Error)
        assertEquals(ApiErrorCode.ALREADY_REPORTED, (result as UiState.Error).error.code)
    }

    @Test fun saPropreAnnonce403_donneForbidden() {
        coEvery { repository.report(any(), any(), any()) } throws httpError(403, "FORBIDDEN")
        val vm = viewModel()
        vm.select(ReportReason.DUPLICATE)
        vm.submit()
        assertEquals(ApiErrorCode.FORBIDDEN, (vm.result.value as UiState.Error).error.code)
    }

    @Test fun changerDeMotifApresUneErreur_effaceLErreur() {
        coEvery { repository.report(any(), any(), any()) } throws httpError(409, "ALREADY_REPORTED")
        val vm = viewModel()
        vm.select(ReportReason.DUPLICATE)
        vm.submit()
        vm.select(ReportReason.OTHER)
        assertNull(vm.result.value)
    }

    @Test fun deuxFoisSubmit_unSeulEnvoiQuandLePremierAReussi() {
        coEvery { repository.report(any(), any(), any()) } returns Unit
        val vm = viewModel()
        vm.select(ReportReason.OTHER)
        vm.submit()
        vm.submit()
        coVerify(exactly = 1) { repository.report(any(), any(), any()) }
    }
}
