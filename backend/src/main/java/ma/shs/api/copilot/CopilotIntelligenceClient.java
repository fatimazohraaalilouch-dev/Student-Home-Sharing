package ma.shs.api.copilot;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.MapperFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.validation.Validator;
import java.io.IOException;
import java.net.SocketTimeoutException;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Objects;
import ma.shs.api.copilot.CopilotProtocol.Request;
import ma.shs.api.copilot.CopilotProtocol.Response;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.ResourceAccessException;

@Component
public class CopilotIntelligenceClient {

    static final int DEFAULT_MAX_PAYLOAD_BYTES = 512 * 1024;
    static final int MIN_CONFIGURED_PAYLOAD_BYTES = 1;
    static final int MAX_CONFIGURED_PAYLOAD_BYTES = 16 * 1024 * 1024;
    private static final String RUN_PATH = "/internal/v1/copilot/run";

    private final RestClient http;
    private final ObjectMapper strictMapper;
    private final String serviceToken;
    private final Validator validator;
    private final int maxPayloadBytes;

    @Autowired
    public CopilotIntelligenceClient(
            RestClient.Builder builder,
            @Value("${shs.intelligence-url}") String baseUrl,
            @Value("${shs.intelligence-service-token:}") String serviceToken,
            ObjectMapper objectMapper,
            Validator validator,
            @Value("${shs.intelligence-copilot.connect-timeout:5s}") Duration connectTimeout,
            @Value("${shs.intelligence-copilot.read-timeout:25s}") Duration readTimeout,
            @Value("${shs.intelligence-copilot.max-payload-bytes:524288}") int maxPayloadBytes) {
        this(buildHttpClient(builder, baseUrl, connectTimeout, readTimeout), serviceToken,
                objectMapper, validator, maxPayloadBytes);
    }

    CopilotIntelligenceClient(RestClient http, String serviceToken, ObjectMapper objectMapper, Validator validator) {
        this(http, serviceToken, objectMapper, validator, DEFAULT_MAX_PAYLOAD_BYTES);
    }

    CopilotIntelligenceClient(
            RestClient http,
            String serviceToken,
            ObjectMapper objectMapper,
            Validator validator,
            int maxPayloadBytes) {
        if (maxPayloadBytes < MIN_CONFIGURED_PAYLOAD_BYTES || maxPayloadBytes > MAX_CONFIGURED_PAYLOAD_BYTES) {
            throw new IllegalArgumentException("Copilot payload limit must be positive and bounded");
        }
        this.http = http;
        this.serviceToken = serviceToken;
        this.strictMapper = strictMapper(objectMapper);
        this.validator = validator;
        this.maxPayloadBytes = maxPayloadBytes;
    }

    public Response run(Request request) {
        Objects.requireNonNull(request);
        if (serviceToken == null || serviceToken.isBlank()) {
            throw new IllegalStateException("Copilot service token is not configured");
        }
        if (!validator.validate(request).isEmpty()) {
            throw new IllegalArgumentException("Invalid Copilot protocol request");
        }

        byte[] requestBody;
        try {
            requestBody = strictMapper.writeValueAsBytes(request);
        } catch (JsonProcessingException exception) {
            throw new CopilotIntelligenceException(CopilotIntelligenceException.Failure.INVALID_REQUEST);
        }
        if (requestBody.length > maxPayloadBytes) {
            throw new CopilotIntelligenceException(CopilotIntelligenceException.Failure.PAYLOAD_TOO_LARGE);
        }

        String response = exchange(requestBody);
        try {
            Response parsed = strictMapper.readValue(response, Response.class);
            if (parsed == null || !validator.validate(parsed).isEmpty()) {
                throw new CopilotIntelligenceException(CopilotIntelligenceException.Failure.INVALID_RESPONSE);
            }
            if (!request.requestId().equals(parsed.requestId()) || request.turn() != parsed.turn()) {
                throw new CopilotIntelligenceException(CopilotIntelligenceException.Failure.INVALID_RESPONSE);
            }
            return parsed;
        } catch (JsonProcessingException exception) {
            throw new CopilotIntelligenceException(CopilotIntelligenceException.Failure.INVALID_RESPONSE);
        }
    }

    static ObjectMapper strictMapper(ObjectMapper source) {
        ObjectMapper mapper = source.copy();
        mapper.enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES);
        mapper.enable(DeserializationFeature.FAIL_ON_MISSING_CREATOR_PROPERTIES);
        mapper.enable(DeserializationFeature.FAIL_ON_NULL_CREATOR_PROPERTIES);
        mapper.enable(DeserializationFeature.FAIL_ON_NULL_FOR_PRIMITIVES);
        mapper.enable(DeserializationFeature.FAIL_ON_NUMBERS_FOR_ENUMS);
        mapper.disable(DeserializationFeature.ACCEPT_FLOAT_AS_INT);
        mapper.disable(MapperFeature.ALLOW_COERCION_OF_SCALARS);
        return mapper;
    }

    private String exchange(byte[] requestBody) {
        try {
            String response = http.post().uri(RUN_PATH)
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + serviceToken)
                    .contentType(MediaType.APPLICATION_JSON)
                    .accept(MediaType.APPLICATION_JSON)
                    .body(requestBody)
                    .exchange((request, remoteResponse) -> {
                        int status = remoteResponse.getStatusCode().value();
                        if (status != 200) {
                            throw failureForStatus(status);
                        }
                        MediaType contentType = remoteResponse.getHeaders().getContentType();
                        if (contentType == null || !MediaType.APPLICATION_JSON.isCompatibleWith(contentType)) {
                            throw new CopilotIntelligenceException(
                                    CopilotIntelligenceException.Failure.INVALID_RESPONSE);
                        }
                        long contentLength = remoteResponse.getHeaders().getContentLength();
                        if (contentLength > maxPayloadBytes) {
                            throw new CopilotIntelligenceException(
                                    CopilotIntelligenceException.Failure.PAYLOAD_TOO_LARGE);
                        }
                        try {
                            byte[] bytes = remoteResponse.getBody().readNBytes(maxPayloadBytes + 1);
                            if (bytes.length > maxPayloadBytes) {
                                throw new CopilotIntelligenceException(
                                        CopilotIntelligenceException.Failure.PAYLOAD_TOO_LARGE);
                            }
                            return new String(bytes, StandardCharsets.UTF_8);
                        } catch (IOException exception) {
                            throw new CopilotIntelligenceException(isTimeout(exception)
                                    ? CopilotIntelligenceException.Failure.TIMEOUT
                                    : CopilotIntelligenceException.Failure.UNAVAILABLE);
                        }
                    });
            if (response == null || response.isBlank()) {
                throw new CopilotIntelligenceException(CopilotIntelligenceException.Failure.INVALID_RESPONSE);
            }
            return response;
        } catch (ResourceAccessException exception) {
            throw new CopilotIntelligenceException(isTimeout(exception)
                    ? CopilotIntelligenceException.Failure.TIMEOUT
                    : CopilotIntelligenceException.Failure.UNAVAILABLE);
        }
    }

    private static CopilotIntelligenceException failureForStatus(int status) {
        CopilotIntelligenceException.Failure failure = switch (status) {
            case 401 -> CopilotIntelligenceException.Failure.SERVICE_UNAUTHORIZED;
            case 422 -> CopilotIntelligenceException.Failure.REQUEST_REJECTED;
            case 501 -> CopilotIntelligenceException.Failure.NOT_IMPLEMENTED;
            case 413 -> CopilotIntelligenceException.Failure.PAYLOAD_TOO_LARGE;
            default -> CopilotIntelligenceException.Failure.REMOTE_HTTP_ERROR;
        };
        return new CopilotIntelligenceException(failure);
    }

    private static boolean isTimeout(Throwable exception) {
        for (Throwable cause = exception; cause != null; cause = cause.getCause()) {
            if (cause instanceof SocketTimeoutException || cause instanceof HttpTimeoutException) {
                return true;
            }
        }
        return false;
    }

    private static RestClient buildHttpClient(
            RestClient.Builder builder, String baseUrl, Duration connectTimeout, Duration readTimeout) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(timeoutMillis(connectTimeout));
        factory.setReadTimeout(timeoutMillis(readTimeout));
        return builder.clone().baseUrl(baseUrl).requestFactory(factory).build();
    }

    private static int timeoutMillis(Duration timeout) {
        if (timeout == null || timeout.isNegative() || timeout.isZero()) {
            throw new IllegalArgumentException("Copilot HTTP timeout must be positive");
        }
        long millis = timeout.toMillis();
        if (millis < 1 || millis > Integer.MAX_VALUE) {
            throw new IllegalArgumentException("Copilot HTTP timeout is out of range");
        }
        return (int) millis;
    }
}