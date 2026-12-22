package ma.shs.api.copilot;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoMoreInteractions;

import java.util.List;
import java.util.UUID;
import ma.shs.api.common.ApiException;
import ma.shs.api.messaging.MessagingService;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;

class CopilotAdviceGuardTest {

    @Test
    void participantEstAutoriseSeulementApresControleDuConsentementEtSansLireLesMessages() {
        MessagingService messagingService = mock(MessagingService.class);
        CopilotConsentService consentService = mock(CopilotConsentService.class);
        CopilotAdviceGuard guard = new CopilotAdviceGuard(messagingService, consentService);
        UUID userId = UUID.randomUUID();
        UUID conversationId = UUID.randomUUID();
        Authentication authentication = authentication(userId);

        guard.requireAllowed(authentication, conversationId);

        InOrder order = inOrder(messagingService, consentService);
        order.verify(messagingService).requireParticipantAccess(userId, conversationId);
        order.verify(consentService).requireGranted(userId, CopilotScope.CONVERSATION_ANALYSIS);
        verifyNoMoreInteractions(messagingService, consentService);
    }

    @Test
    void consentementAbsentInterromptLeFluxApresLeControleDeParticipation() {
        MessagingService messagingService = mock(MessagingService.class);
        CopilotConsentService consentService = mock(CopilotConsentService.class);
        CopilotAdviceGuard guard = new CopilotAdviceGuard(messagingService, consentService);
        UUID userId = UUID.randomUUID();
        UUID conversationId = UUID.randomUUID();
        doThrow(ApiException.consentRequired())
                .when(consentService).requireGranted(userId, CopilotScope.CONVERSATION_ANALYSIS);

        ApiException exception = assertThrows(ApiException.class,
                () -> guard.requireAllowed(authentication(userId), conversationId));

        org.junit.jupiter.api.Assertions.assertEquals(HttpStatus.UNPROCESSABLE_ENTITY, exception.status());
        org.junit.jupiter.api.Assertions.assertEquals("CONSENT_REQUIRED", exception.code());
        InOrder order = inOrder(messagingService, consentService);
        order.verify(messagingService).requireParticipantAccess(userId, conversationId);
        order.verify(consentService).requireGranted(userId, CopilotScope.CONVERSATION_ANALYSIS);
        verifyNoMoreInteractions(messagingService, consentService);
    }

    private Authentication authentication(UUID userId) {
        return new UsernamePasswordAuthenticationToken(userId.toString(), null, List.of());
    }
}