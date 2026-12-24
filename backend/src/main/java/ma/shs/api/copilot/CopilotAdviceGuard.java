package ma.shs.api.copilot;

import java.util.UUID;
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
        UUID userId = CurrentUser.id(authentication);
        messagingService.requireParticipantAccess(userId, conversationId);
        consentService.requireGranted(userId, CopilotScope.CONVERSATION_ANALYSIS);
    }
}