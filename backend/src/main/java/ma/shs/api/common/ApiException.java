package ma.shs.api.common;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.http.HttpStatus;

/**
 * Exception métier unique de l'API. Elle est transformée en JSON
 * {"code","message","details"} par {@link GlobalExceptionHandler}.
 * Le code est une String : les codes autorisés sont ceux de
 * components/schemas/Error (docs/openapi.yaml).
 */
public class ApiException extends RuntimeException {

    private final HttpStatus status;
    private final String code;
    private final Map<String, Object> details;

    public ApiException(HttpStatus status, String code, String message) {
        this(status, code, message, Map.of());
    }

    public ApiException(HttpStatus status, String code, String message, Map<String, Object> details) {
        super(message);
        this.status = status;
        this.code = code;
        this.details = details == null
                ? Map.of()
                : Collections.unmodifiableMap(new LinkedHashMap<>(details));
    }

    public HttpStatus status() {
        return status;
    }

    public String code() {
        return code;
    }

    public Map<String, Object> details() {
        return details;
    }

    public static ApiException notFound(String message) {
        return new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", message);
    }

    public static ApiException forbidden(String message) {
        return new ApiException(HttpStatus.FORBIDDEN, "FORBIDDEN", message);
    }

    public static ApiException consentRequired() {
        return new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "CONSENT_REQUIRED",
                "Consentement Copilot requis");
    }

    public static ApiException copilotRateLimit(int retryAfterSeconds) {
        if (retryAfterSeconds < 1) {
            throw new IllegalArgumentException("retryAfterSeconds must be positive");
        }
        return new ApiException(HttpStatus.TOO_MANY_REQUESTS, "COPILOT_RATE_LIMIT",
                "Quota quotidien Copilot atteint", Map.of("retryAfterSeconds", retryAfterSeconds));
    }

    /** 400 VALIDATION_ERROR avec un détail pour un champ : details = {field: message}. */
    public static ApiException validation(String field, String message) {
        return new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR",
                "Données invalides", Map.of(field, message));
    }
}