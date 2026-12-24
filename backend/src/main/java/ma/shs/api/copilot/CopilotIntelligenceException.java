package ma.shs.api.copilot;

import org.springframework.web.client.RestClientException;

public final class CopilotIntelligenceException extends RestClientException {

    public enum Failure {
        SERVICE_UNAUTHORIZED,
        REQUEST_REJECTED,
        UNKNOWN_TOOL,
        PROVIDER_AUTHENTICATION,
        PROVIDER_RATE_LIMIT,
        PROVIDER_HTTP_ERROR,
        PROVIDER_INVALID_RESPONSE,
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