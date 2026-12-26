package ma.shs.api.copilot;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;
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
        when(consentService.withGranted(eq(userId), eq(CopilotScope.CONVERSATION_ANALYSIS),
                any(Runnable.class), any(Supplier.class))).thenAnswer(invocation -> {
                    invocation.getArgument(2, Runnable.class).run();
                    return invocation.getArgument(3, Supplier.class).get();
                });

        guard.requireAllowed(authentication, conversationId);

        InOrder order = inOrder(consentService, messagingService);
        order.verify(consentService).withGranted(eq(userId), eq(CopilotScope.CONVERSATION_ANALYSIS),
                any(Runnable.class), any(Supplier.class));
        order.verify(messagingService).requireParticipantAccess(userId, conversationId);
        verifyNoMoreInteractions(messagingService, consentService);
    }

    @Test
    void consentementAbsentInterromptLeFluxApresLeControleDeParticipation() {
        MessagingService messagingService = mock(MessagingService.class);
        CopilotConsentService consentService = mock(CopilotConsentService.class);
        CopilotAdviceGuard guard = new CopilotAdviceGuard(messagingService, consentService);
        UUID userId = UUID.randomUUID();
        UUID conversationId = UUID.randomUUID();
        doAnswer(invocation -> {
            invocation.getArgument(2, Runnable.class).run();
            throw ApiException.consentRequired();
        })
                .when(consentService).withGranted(eq(userId), eq(CopilotScope.CONVERSATION_ANALYSIS),
                        any(Runnable.class), any(Supplier.class));

        ApiException exception = assertThrows(ApiException.class,
                () -> guard.requireAllowed(authentication(userId), conversationId));

        org.junit.jupiter.api.Assertions.assertEquals(HttpStatus.UNPROCESSABLE_ENTITY, exception.status());
        org.junit.jupiter.api.Assertions.assertEquals("CONSENT_REQUIRED", exception.code());
        InOrder order = inOrder(consentService, messagingService);
        order.verify(consentService).withGranted(eq(userId), eq(CopilotScope.CONVERSATION_ANALYSIS),
                any(Runnable.class), any(Supplier.class));
        order.verify(messagingService).requireParticipantAccess(userId, conversationId);
        verifyNoMoreInteractions(messagingService, consentService);
    }

    private Authentication authentication(UUID userId) {
        return new UsernamePasswordAuthenticationToken(userId.toString(), null, List.of());
    }
}