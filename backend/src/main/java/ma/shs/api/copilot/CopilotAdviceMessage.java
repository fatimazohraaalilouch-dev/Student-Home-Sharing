package ma.shs.api.copilot;

import java.time.OffsetDateTime;

public record CopilotAdviceMessage(SenderRole senderRole, String content, OffsetDateTime sentAt) {

    public enum SenderRole {
        TENANT,
        OWNER
    }
}