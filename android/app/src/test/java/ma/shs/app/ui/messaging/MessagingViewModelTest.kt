package ma.shs.app.ui.messaging

import androidx.lifecycle.SavedStateHandle
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import ma.shs.app.common.ApiErrorCode
import ma.shs.app.common.AppError
import ma.shs.app.common.AppErrorException
import ma.shs.app.common.UiState
import ma.shs.app.data.ActiveSpaceRequest
import ma.shs.app.data.MeApi
import ma.shs.app.data.UserDto
import ma.shs.app.data.copilot.CopilotAdviceDto
import ma.shs.app.data.copilot.CopilotConsentDto
import ma.shs.app.data.copilot.CopilotRepository
import ma.shs.app.data.copilot.CopilotScope
import ma.shs.app.data.listing.ListingCardDto
import ma.shs.app.data.messaging.ConversationDto
import ma.shs.app.data.messaging.MessageDto
import ma.shs.app.data.messaging.MessagePageDto
import ma.shs.app.data.messaging.MessagingRepository
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
class MessagingViewModelTest {
    private val repository = FakeMessagingRepository()
    private val copilotRepository = FakeCopilotRepository()
    private val meApi = FakeMeApi()

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun conversationList_exposesLoadingPuisContenuEtEtatVide() = runTest {
        val response = CompletableDeferred<List<ConversationDto>>()
        repository.conversationsBlock = { response.await() }
        val viewModel = ConversationListViewModel(repository)

        viewModel.refresh()
        assertTrue(viewModel.conversations.value is UiState.Loading)
        response.complete(listOf(conversation("conversation-1")))
        assertEquals(listOf("conversation-1"), (viewModel.conversations.value as UiState.Content).data.map { it.id })

        repository.conversationsBlock = { emptyList() }
        viewModel.refresh()
        assertTrue(viewModel.conversations.value is UiState.Empty)
    }

    @Test
    fun conversationList_exposeUneErreurRechargeable() = runTest {
        repository.conversationsBlock = { throw IOException("hors ligne") }
        val viewModel = ConversationListViewModel(repository)

        viewModel.refresh()

        val state = viewModel.conversations.value as UiState.Error
        assertEquals(ApiErrorCode.NETWORK, state.error.code)
    }

    @Test
    fun conversationChargeLesPagesSansReordonnerEtMarqueCommeLue() = runTest {
        val newest = message("newest")
        val next = message("next")
        val older = message("older")
        repository.messagesBlock = { _, cursor, _ ->
            if (cursor == null) MessagePageDto(listOf(newest, next), "cursor-older")
            else MessagePageDto(listOf(older), null)
        }
        val viewModel = conversationViewModel()

        viewModel.load()
        assertEquals(listOf("newest", "next"), messageIds(viewModel.messages.value))
        assertEquals(listOf("thread-1"), repository.markReadCalls)

        viewModel.loadOlder()
        assertEquals(listOf("newest", "next", "older"), messageIds(viewModel.messages.value))
        assertEquals(
            listOf("thread-1" to null, "thread-1" to "cursor-older"),
            repository.messageCursors
        )
    }

    @Test
    fun identifiantConnecteEstChargeDepuisLeProfilAuthentifie() = runTest {
        val viewModel = conversationViewModel()

        viewModel.load()

        assertEquals("user-connecte-fictif", viewModel.currentUserId.value)
        assertEquals(1, meApi.calls)
    }

    @Test
    fun identifiantAbsentOuVideResteInconnu() = runTest {
        listOf(null, "").forEach { userId ->
            meApi.meBlock = { UserDto(id = userId) }
            val viewModel = conversationViewModel()

            viewModel.load()

            assertNull(viewModel.currentUserId.value)
        }
    }

    @Test
    fun echecDeMeApiLaisseLidentiteInconnue() = runTest {
        meApi.meBlock = { throw IOException("profil indisponible") }
        val viewModel = conversationViewModel()

        viewModel.load()

        assertNull(viewModel.currentUserId.value)
        assertEquals(1, meApi.calls)
    }

    @Test
    fun identifiantRecuTardivementEstPublieDansLeFlux() = runTest {
        val response = CompletableDeferred<UserDto>()
        meApi.meBlock = { response.await() }
        val viewModel = conversationViewModel()

        viewModel.load()
        assertNull(viewModel.currentUserId.value)
        assertEquals(1, meApi.calls)

        response.complete(UserDto(id = "utilisateur-authentifie"))

        assertEquals("utilisateur-authentifie", viewModel.currentUserId.value)
    }

    @Test
    fun conversationVideEtErreurDeLectureSontExposees() = runTest {
        repository.messagesBlock = { _, _, _ -> MessagePageDto(emptyList(), null) }
        repository.markReadBlock = { throw IOException("hors ligne") }
        val viewModel = conversationViewModel()

        viewModel.load()

        assertTrue(viewModel.messages.value is UiState.Empty)
        assertEquals(ApiErrorCode.NETWORK, viewModel.readError.value?.code)
    }

    @Test
    fun erreurDeChargementDuFilPermetUneNouvelleTentative() = runTest {
        repository.messagesBlock = { _, _, _ -> throw IOException("hors ligne") }
        val viewModel = conversationViewModel()

        viewModel.load()
        assertEquals(ApiErrorCode.NETWORK, (viewModel.messages.value as UiState.Error).error.code)

        repository.messagesBlock = { _, _, _ -> MessagePageDto(listOf(message("recovered")), null) }
        viewModel.load()
        assertEquals(listOf("recovered"), messageIds(viewModel.messages.value))
    }

    @Test
    fun envoiExpliciteAjouteLeMessageEtIgnoreLesClicsRepetes() = runTest {
        val deferred = CompletableDeferred<MessageDto>()
        repository.sendBlock = { _, _ -> deferred.await() }
        val viewModel = conversationViewModel()
        viewModel.load()

        viewModel.send("Message fictif")
        viewModel.send("Message fictif")
        assertEquals(1, repository.sendCalls)
        assertTrue(viewModel.isSending.value)

        deferred.complete(message("sent", "Message fictif"))
        assertEquals(1, repository.sendCalls)
        assertEquals("sent", messageIds(viewModel.messages.value).first())
        assertTrue(viewModel.sendState.value is UiState.Content)
        assertFalse(viewModel.isSending.value)
    }

    @Test
    fun messageVideNestPasEnvoye() = runTest {
        val viewModel = conversationViewModel()

        viewModel.send("  \n")

        assertEquals(0, repository.sendCalls)
    }

    @Test
    fun ouvertureEtRestaurationNeDeclenchentPasDeConseil() = runTest {
        val viewModel = conversationViewModel()

        viewModel.load()
        viewModel.restoreDraft()

        assertEquals(0, copilotRepository.adviceCalls)
        assertEquals(0, copilotRepository.consentsCalls)
    }

    @Test
    fun autoSuggestionsSeulNePermetPasLeConseilManuel() = runTest {
        copilotRepository.activeScopes += CopilotScope.AUTO_SUGGESTIONS
        val viewModel = conversationViewModel()

        viewModel.requestAdvice()

        val error = (viewModel.advice.value as UiState.Error).error
        assertEquals(ApiErrorCode.CONSENT_REQUIRED, error.code)
        assertEquals(422, error.httpStatus)
        assertTrue(viewModel.consentDialogRequest.value)
        assertEquals(0, copilotRepository.adviceCalls)
    }

    @Test
    fun consentementRevoqueParLeServeurOuvreLeDialogueEtNeConservePasLaReponse() = runTest {
        copilotRepository.activeScopes += CopilotScope.CONVERSATION_ANALYSIS
        copilotRepository.adviceBlock = {
            throw AppErrorException(AppError(ApiErrorCode.CONSENT_REQUIRED, httpStatus = 422))
        }
        val viewModel = conversationViewModel()

        viewModel.requestAdvice()

        assertEquals(ApiErrorCode.CONSENT_REQUIRED, (viewModel.advice.value as UiState.Error).error.code)
        assertTrue(viewModel.consentDialogRequest.value)
        assertEquals(1, copilotRepository.adviceCalls)
    }

    @Test
    fun conseilManuelEstDisponibleAvecConsentementAnalyse() = runTest {
        copilotRepository.activeScopes += CopilotScope.CONVERSATION_ANALYSIS
        val viewModel = conversationViewModel()

        viewModel.requestAdvice()

        val result = (viewModel.advice.value as UiState.Content).data
        assertEquals("Résumé fictif", result.summary)
        assertEquals(listOf("Vérifier le bail"), result.attentionPoints)
        assertEquals("LOW", result.certainty)
        assertEquals(listOf("Option fictive"), result.options)
        assertEquals("Avis indicatif", result.disclaimer)
        assertEquals(1, copilotRepository.adviceCalls)
    }

    @Test
    fun limiteDeDebitEstExposeeSansMasquerLeCode429() = runTest {
        copilotRepository.activeScopes += CopilotScope.CONVERSATION_ANALYSIS
        copilotRepository.adviceBlock = {
            throw AppErrorException(
                AppError(ApiErrorCode.COPILOT_RATE_LIMIT, details = mapOf("retryAfterSeconds" to 12L), httpStatus = 429)
            )
        }
        val viewModel = conversationViewModel()

        viewModel.requestAdvice()

        val error = (viewModel.advice.value as UiState.Error).error
        assertEquals(ApiErrorCode.COPILOT_RATE_LIMIT, error.code)
        assertEquals(429, error.httpStatus)
        assertEquals(12L, error.retryAfterSeconds)
    }

    @Test
    fun ouvertureConsentementsNeEnregistreRienSansSelection() = runTest {
        val viewModel = conversationViewModel()

        viewModel.manageConsents()
        viewModel.consumeConsentDialogRequest()

        assertTrue(viewModel.consentDialogRequest.value.not())
        assertTrue(copilotRepository.grantedScopes.isEmpty())
        assertTrue(copilotRepository.activeScopes.isEmpty())
    }

    @Test
    fun octroiEtRevokeDesDeuxScopesRestentIndependants() = runTest {
        val viewModel = conversationViewModel()

        viewModel.grantSelectedConsents(setOf(CopilotScope.AUTO_SUGGESTIONS))
        assertEquals(setOf(CopilotScope.AUTO_SUGGESTIONS), viewModel.activeConsents.value)
        viewModel.grantSelectedConsents(setOf(CopilotScope.CONVERSATION_ANALYSIS))
        viewModel.revokeConsent(CopilotScope.AUTO_SUGGESTIONS)

        assertEquals(setOf(CopilotScope.CONVERSATION_ANALYSIS), viewModel.activeConsents.value)
        assertEquals(listOf(CopilotScope.AUTO_SUGGESTIONS, CopilotScope.CONVERSATION_ANALYSIS), copilotRepository.grantedScopes)
        assertEquals(listOf(CopilotScope.AUTO_SUGGESTIONS), copilotRepository.revokedScopes)
    }

    @Test
    fun revoquerAnalyseBloqueLesProchainsConseilsSansRevoquerAutoSuggestions() = runTest {
        copilotRepository.activeScopes += CopilotScope.CONVERSATION_ANALYSIS
        copilotRepository.activeScopes += CopilotScope.AUTO_SUGGESTIONS
        val viewModel = conversationViewModel()
        viewModel.requestAdvice()

        viewModel.revokeConsent(CopilotScope.CONVERSATION_ANALYSIS)
        viewModel.requestAdvice()

        assertEquals(setOf(CopilotScope.AUTO_SUGGESTIONS), viewModel.activeConsents.value)
        assertEquals(1, copilotRepository.adviceCalls)
        assertEquals(ApiErrorCode.CONSENT_REQUIRED, (viewModel.advice.value as UiState.Error).error.code)
    }

    @Test
    fun utiliserPuisModifierUneSuggestionNeDeclenchePasEnvoiEtLeBrouillonEstRestaure() = runTest {
        copilotRepository.activeScopes += CopilotScope.CONVERSATION_ANALYSIS
        val viewModel = conversationViewModel()
        viewModel.requestAdvice()

        assertEquals("Réponse fictive modifiable", viewModel.useSuggestedReply())
        assertEquals("Réponse fictive modifiable", repository.drafts["thread-1"])
        viewModel.saveDraftFromEditor("Réponse modifiée par l’utilisateur")
        advanceTimeBy(ConversationViewModel.DRAFT_SAVE_DEBOUNCE_MS)
        runCurrent()

        assertEquals("Réponse modifiée par l’utilisateur", repository.drafts["thread-1"])
        assertEquals(0, repository.sendCalls)

        val recreatedViewModel = conversationViewModel()
        recreatedViewModel.restoreDraft()
        assertEquals(
            "Réponse modifiée par l’utilisateur",
            (recreatedViewModel.restoredDraft.value as UiState.Content).data
        )
    }

    @Test
    fun sauvegarderSuggestionConfirmeSeulementApresEcritureLocale() = runTest {
        copilotRepository.activeScopes += CopilotScope.CONVERSATION_ANALYSIS
        val viewModel = conversationViewModel()
        viewModel.requestAdvice()

        viewModel.saveSuggestedReplyAsDraft()

        assertEquals("Réponse fictive modifiable", repository.drafts["thread-1"])
        assertTrue(viewModel.draftSaved.value)
        assertEquals(0, repository.sendCalls)
    }

    private fun conversationViewModel() = ConversationViewModel(
        SavedStateHandle(mapOf(ConversationViewModel.ARG_CONVERSATION_ID to "thread-1")),
        repository,
        copilotRepository,
        meApi
    )

    private fun messageIds(state: UiState<List<MessageDto>>): List<String> =
        (state as UiState.Content).data.map { it.id }

    private fun message(id: String, content: String = id) = MessageDto(
        id = id,
        senderId = "user-fictif",
        content = content,
        sentAt = "2026-01-02T10:15:30Z",
        readAt = null,
        riskFlags = emptyList()
    )

    private fun conversation(id: String) = ConversationDto(
        id = id,
        listing = ListingCardDto(
            id = "listing-fictif",
            title = "Studio fictif",
            type = "STUDIO",
            priceMonthly = 3000.0,
            city = "Rabat",
            distanceKm = null,
            coverUrl = null,
            status = "PUBLISHED",
            proofStatus = null,
            riskLevel = null,
            compatibilityPercent = null,
            rank = null,
            ratingAvg = null,
            reviewCount = null
        ),
        lastMessageAt = "2026-01-02T10:15:30Z",
        unreadCount = 2,
        typicalReplyHours = 4
    )
}

private class FakeMeApi : MeApi {
    var calls = 0
    var meBlock: suspend () -> UserDto = { UserDto(id = "user-connecte-fictif") }

    override suspend fun me(): UserDto {
        calls++
        return meBlock()
    }

    override suspend fun changeActiveSpace(body: ActiveSpaceRequest): UserDto = error("Unexpected call")

    override suspend fun enableOwnerSpace() = error("Unexpected call")
}

private class FakeMessagingRepository : MessagingRepository {
    var conversationsBlock: suspend () -> List<ConversationDto> = { emptyList() }
    var messagesBlock: suspend (String, String?, Int) -> MessagePageDto = { _, _, _ -> MessagePageDto(emptyList(), null) }
    var sendBlock: suspend (String, String) -> MessageDto = { _, content ->
        MessageDto("sent", "user-fictif", content, "2026-01-02T10:15:30Z", null, emptyList())
    }
    var markReadBlock: suspend (String) -> Unit = {}
    var sendCalls = 0
    val drafts = mutableMapOf<String, String>()
    val messageCursors = mutableListOf<Pair<String, String?>>()
    val markReadCalls = mutableListOf<String>()

    override suspend fun openConversation(listingId: String): ConversationDto = error("Unexpected call")

    override suspend fun conversations() = conversationsBlock()

    override suspend fun messages(conversationId: String, cursor: String?, size: Int): MessagePageDto {
        messageCursors += conversationId to cursor
        return messagesBlock(conversationId, cursor, size)
    }

    override suspend fun sendMessage(conversationId: String, content: String): MessageDto {
        sendCalls++
        return sendBlock(conversationId, content)
    }

    override suspend fun markRead(conversationId: String) {
        markReadCalls += conversationId
        markReadBlock(conversationId)
    }

    override suspend fun saveDraft(conversationId: String, content: String) {
        if (content.isBlank()) drafts.remove(conversationId) else drafts[conversationId] = content
    }

    override suspend fun draft(conversationId: String): String? = drafts[conversationId]

    override suspend fun deleteDraft(conversationId: String) {
        drafts.remove(conversationId)
    }
}

private class FakeCopilotRepository : CopilotRepository {
    val activeScopes = mutableSetOf<CopilotScope>()
    val grantedScopes = mutableListOf<CopilotScope>()
    val revokedScopes = mutableListOf<CopilotScope>()
    var consentsCalls = 0
    var adviceCalls = 0
    var adviceBlock: suspend () -> CopilotAdviceDto = { advice() }

    override suspend fun advice(conversationId: String): CopilotAdviceDto {
        adviceCalls++
        return adviceBlock()
    }

    override suspend fun consents(): List<CopilotConsentDto> {
        consentsCalls++
        return activeScopes.map { consent(it) }
    }

    override suspend fun grant(scope: CopilotScope): CopilotConsentDto {
        grantedScopes += scope
        activeScopes += scope
        return consent(scope)
    }

    override suspend fun revoke(scope: CopilotScope) {
        revokedScopes += scope
        activeScopes -= scope
    }

    private fun consent(scope: CopilotScope) = CopilotConsentDto(scope, "2026-01-02T10:15:30Z", null)

    private fun advice() = CopilotAdviceDto(
        summary = "Résumé fictif",
        attentionPoints = listOf("Vérifier le bail"),
        certainty = "LOW",
        suggestedReply = "Réponse fictive modifiable",
        options = listOf("Option fictive"),
        disclaimer = "Avis indicatif"
    )
}