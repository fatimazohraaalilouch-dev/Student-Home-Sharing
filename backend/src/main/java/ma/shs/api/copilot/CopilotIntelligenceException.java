package ma.shs.api.copilot;

import org.springframework.web.client.RestClientException;

public final class CopilotIntelligenceException extends RestClientException {

    public enum Failure {
        SERVICE_UNAUTHORIZED,
        REQUEST_REJECTED,
        NOT_IMPLEMENTED,
        REMOTE_HTTP_ERROR,
        TIMEOUT,
        UNAVAILABLE,
        INVALID_REQUEST,
        INVALID_RESPONSE,
        PAYLOAD_TOO_LARGE
    }

    private final Failure failure;

    public CopilotIntelligenceException(Failure failure) {
        super("Copilot intelligence request failed: " + failure.name());
        this.failure = failure;
    }

    public Failure failure() {
        return failure;
    }
}