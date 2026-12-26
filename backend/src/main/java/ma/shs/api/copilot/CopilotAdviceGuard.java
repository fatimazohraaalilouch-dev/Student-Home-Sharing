package ma.shs.api.copilot;

import java.util.UUID;
import java.util.function.Supplier;
import ma.shs.api.common.CurrentUser;
import ma.shs.api.messaging.MessagingService;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;

@Service
public class CopilotAdviceGuard {

    private final MessagingService messagingService;
    private final CopilotConsentService consentService;

    public CopilotAdviceGuard(MessagingService messagingService, CopilotConsentService consentService) {
        this.messagingService = messagingService;
        this.consentService = consentService;
    }

    public void requireAllowed(Authentication authentication, UUID conversationId) {
        withAllowed(authentication, conversationId, () -> null);
    }

    public <T> T withAllowed(Authentication authentication, UUID conversationId, Supplier<T> action) {
        UUID userId = CurrentUser.id(authentication);
        return consentService.withGranted(userId, CopilotScope.CONVERSATION_ANALYSIS,
                () -> messagingService.requireParticipantAccess(userId, conversationId), action);
    }
}