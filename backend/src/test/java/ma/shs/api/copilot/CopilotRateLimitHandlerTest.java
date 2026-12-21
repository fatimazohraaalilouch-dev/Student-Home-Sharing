package ma.shs.api.copilot;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import ma.shs.api.common.ApiError;
import ma.shs.api.common.ApiException;
import ma.shs.api.common.GlobalExceptionHandler;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

class CopilotRateLimitHandlerTest {

    private final GlobalExceptionHandler handler = new GlobalExceptionHandler();

    @Test
    void erreurQuotaAjouteLeRetryAfterIdentiqueAuDetailNumerique() {
        ResponseEntity<ApiError> response = handler.handleApi(ApiException.copilotRateLimit(123));

        assertEquals(HttpStatus.TOO_MANY_REQUESTS, response.getStatusCode());
        assertEquals("COPILOT_RATE_LIMIT", response.getBody().code());
        assertEquals(123, response.getBody().details().get("retryAfterSeconds"));
        assertEquals("123", response.getHeaders().getFirst(HttpHeaders.RETRY_AFTER));
    }

    @Test
    void autresErreursConserventLeurReponseSansHeaderRetryAfter() {
        ResponseEntity<ApiError> response = handler.handleApi(ApiException.validation("scope", "invalide"));

        assertEquals(HttpStatus.BAD_REQUEST, response.getStatusCode());
        assertFalse(response.getHeaders().containsKey(HttpHeaders.RETRY_AFTER));
    }
}