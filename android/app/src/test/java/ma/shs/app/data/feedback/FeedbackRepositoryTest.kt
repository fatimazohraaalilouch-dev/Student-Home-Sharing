package ma.shs.app.data.feedback

import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class FeedbackRepositoryTest {
    private val api = mockk<FeedbackApi>()
    private val repository = RemoteFeedbackRepository(api)

    @Test fun signalement_envoieLeNomDuMotifEtRogneLesDetails() = runTest {
        coEvery { api.report(any(), any()) } returns Unit
        repository.report("l1", ReportReason.PAYMENT_OUTSIDE_PLATFORM, "  acompte demandé  ")
        coVerify { api.report("l1", ReportRequestDto("PAYMENT_OUTSIDE_PLATFORM", "acompte demandé")) }
    }

    @Test fun signalement_detailsVides_neSontPasEnvoyes() = runTest {
        coEvery { api.report(any(), any()) } returns Unit
        repository.report("l1", ReportReason.OTHER, "   ")
        coVerify { api.report("l1", ReportRequestDto("OTHER", null)) }
    }

    @Test fun avis_commentaireVide_neEstPasEnvoye() = runTest {
        coEvery { api.review(any(), any()) } returns ReviewDto("r1", 4, null, "Salma B.", null)
        val review = repository.review("b1", 4, "")
        coVerify { api.review("b1", ReviewRequestDto(4, null)) }
        assertEquals("Salma B.", review.authorName)
    }

    @Test fun avis_commentaireRogne() = runTest {
        coEvery { api.review(any(), any()) } returns ReviewDto("r1", 5, "Super", null, null)
        repository.review("b1", 5, " Super ")
        coVerify { api.review("b1", ReviewRequestDto(5, "Super")) }
    }
}
