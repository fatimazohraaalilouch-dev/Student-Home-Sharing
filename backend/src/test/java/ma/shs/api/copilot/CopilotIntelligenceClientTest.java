package ma.shs.api.copilot;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.springframework.http.HttpMethod.POST;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withException;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import java.io.IOException;
import java.net.ConnectException;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import ma.shs.api.copilot.CopilotIntelligenceException.Failure;
import ma.shs.api.copilot.CopilotProtocol.FinalResponse;
import ma.shs.api.copilot.CopilotProtocol.Operation;
import ma.shs.api.copilot.CopilotProtocol.Request;
import ma.shs.api.copilot.CopilotProtocol.Response;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

class CopilotIntelligenceClientTest {

    private static final Validator VALIDATOR = Validation.buildDefaultValidatorFactory().getValidator();

    private MockRestServiceServer server;
    private CopilotIntelligenceClient client;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder().baseUrl("http://intelligence:8000");
        server = MockRestServiceServer.bindTo(builder).build();
        client = new CopilotIntelligenceClient(builder.build(), "service-secret", new ObjectMapper(), VALIDATOR);
    }

    @Test
    void envoieLaRequeteV1AvecLeJetonDeServiceEtLitLaReponseStrictement() throws IOException {
        Request request = new ObjectMapper().readValue(fixture("request.json"), Request.class);
        server.expect(requestTo("http://intelligence:8000/internal/v1/copilot/run"))
                .andExpect(method(POST))
                .andExpect(header("Authorization", "Bearer service-secret"))
                .andExpect(jsonPath("$.operation").value("CHAT"))
                .andExpect(jsonPath("$.turn").value(1))
                .andExpect(jsonPath("$.requestId").value(request.requestId().toString()))
                .andRespond(withSuccess(fixture("final-response.json"), MediaType.APPLICATION_JSON));

        Response response = client.run(request);

        assertInstanceOf(FinalResponse.class, response);
        assertEquals(1, response.turn());
        server.verify();
    }

    @Test
    void refuseLesReponsesSansCorrelationCorrespondante() throws IOException {
        server.expect(requestTo("http://intelligence:8000/internal/v1/copilot/run"))
                .andRespond(withSuccess(fixture("final-response.json"), MediaType.APPLICATION_JSON));

        var exception = assertThrows(RestClientException.class,
                () -> client.run(new Request(UUID.randomUUID(), Operation.CHAT, 1, Map.of(), List.of())));

        assertEquals(Failure.INVALID_RESPONSE, ((CopilotIntelligenceException) exception).failure());
        server.verify();
    }

    @Test
    void refuseUnRequestIdDeReponseIncorrectSansExposerLeCorps() throws IOException {
        String invalidResponse = fixture("final-response.json")
                .replace("11111111-1111-4111-8111-111111111111", "33333333-3333-4333-8333-333333333333");
        server.expect(requestTo("http://intelligence:8000/internal/v1/copilot/run"))
                .andRespond(withSuccess(invalidResponse, MediaType.APPLICATION_JSON));

        CopilotIntelligenceException exception = assertThrows(CopilotIntelligenceException.class,
                () -> client.run(requestFromFixture()));

        assertEquals(Failure.INVALID_RESPONSE, exception.failure());
        assertNull(exception.getCause());
        server.verify();
    }

    @Test
    void refuseUnTourDeReponseDifferentDeLaRequete() throws IOException {
        String responseForFirstTurn = fixture("final-response.json");
        server.expect(requestTo("http://intelligence:8000/internal/v1/copilot/run"))
                .andRespond(withSuccess(responseForFirstTurn, MediaType.APPLICATION_JSON));
        Request secondTurn = new Request(requestFromFixture().requestId(), Operation.CHAT, 2, Map.of(), List.of());

        CopilotIntelligenceException exception = assertThrows(CopilotIntelligenceException.class,
                () -> client.run(secondTurn));

        assertEquals(Failure.INVALID_RESPONSE, exception.failure());
        assertNull(exception.getCause());
        server.verify();
    }

    @Test
    void refuseUnContentTypeDeReponseIncorrectSansExposerLeCorps() throws IOException {
        server.expect(requestTo("http://intelligence:8000/internal/v1/copilot/run"))
                .andRespond(withSuccess("private prompt sentinel", MediaType.TEXT_PLAIN));

        CopilotIntelligenceException exception = assertThrows(CopilotIntelligenceException.class,
                () -> client.run(requestFromFixture()));

        assertEquals(Failure.INVALID_RESPONSE, exception.failure());
        assertNull(exception.getCause());
        org.junit.jupiter.api.Assertions.assertFalse(exception.getMessage().contains("private prompt sentinel"));
        server.verify();
    }

    @Test
    void refuseUnJsonDeReponseMalFormeSansExposerLeCorps() throws IOException {
        server.expect(requestTo("http://intelligence:8000/internal/v1/copilot/run"))
                .andRespond(withSuccess("{private prompt sentinel", MediaType.APPLICATION_JSON));

        CopilotIntelligenceException exception = assertThrows(CopilotIntelligenceException.class,
                () -> client.run(requestFromFixture()));

        assertEquals(Failure.INVALID_RESPONSE, exception.failure());
        assertNull(exception.getCause());
        org.junit.jupiter.api.Assertions.assertFalse(exception.getMessage().contains("private prompt sentinel"));
        server.verify();
    }

    @Test
    void neDispatchPasUneRequeteDontLeNumeroDeTourEstInvalide() {
        assertThrows(IllegalArgumentException.class,
                () -> client.run(new Request(UUID.randomUUID(), Operation.CHAT, 4, Map.of(), List.of())));
        server.verify();
    }

    @Test
    void refuseLesProprietesInconnuesSansLesInclureDansLeMessageDerreur() throws IOException {
        String invalidResponse = fixture("final-response.json").replace("\"result\": {}", "\"result\": {},\n  \"sentinel\": \"private\"");
        server.expect(requestTo("http://intelligence:8000/internal/v1/copilot/run"))
                .andRespond(withSuccess(invalidResponse, MediaType.APPLICATION_JSON));
        Request request = new ObjectMapper().readValue(fixture("request.json"), Request.class);

        var exception = assertThrows(RestClientException.class, () -> client.run(request));

        assertEquals(Failure.INVALID_RESPONSE, ((CopilotIntelligenceException) exception).failure());
        org.junit.jupiter.api.Assertions.assertFalse(exception.getMessage().contains("private"));
        server.verify();
    }

    @Test
    void refuseLesReponsesDontLeTourSortDeLaPlage() throws IOException {
        String invalidResponse = fixture("final-response.json").replace("\"turn\": 1", "\"turn\": 0");
        server.expect(requestTo("http://intelligence:8000/internal/v1/copilot/run"))
                .andRespond(withSuccess(invalidResponse, MediaType.APPLICATION_JSON));
        Request request = new ObjectMapper().readValue(fixture("request.json"), Request.class);

        var exception = assertThrows(RestClientException.class, () -> client.run(request));

        assertEquals(Failure.INVALID_RESPONSE, ((CopilotIntelligenceException) exception).failure());
        server.verify();
    }

    @Test
    void mappeLe401SansExposerLeCorpsErreur() throws IOException {
        assertHttpFailure(HttpStatus.UNAUTHORIZED, Failure.SERVICE_UNAUTHORIZED);
    }

    @Test
    void mappeLe422SansExposerLeCorpsErreur() throws IOException {
        assertHttpFailure(HttpStatus.UNPROCESSABLE_ENTITY, Failure.REQUEST_REJECTED);
    }

    @Test
    void reconnaitUniquementLeSignalOutilInconnuFixeSurUn422() throws IOException {
        server.expect(requestTo("http://intelligence:8000/internal/v1/copilot/run"))
                .andRespond(withStatus(HttpStatus.UNPROCESSABLE_ENTITY)
                        .contentType(MediaType.APPLICATION_JSON)
                        .body("{\"code\":\"UNKNOWN_TOOL\"}"));

        CopilotIntelligenceException exception = assertThrows(CopilotIntelligenceException.class,
                () -> client.run(requestFromFixture()));

        assertEquals(Failure.UNKNOWN_TOOL, exception.failure());
        assertNull(exception.getCause());
        server.verify();
    }

    @Test
    void leSignalPythonInconnuTraverseLeClientEtJournaliseUnknownRejected() throws IOException {
        server.expect(requestTo("http://intelligence:8000/internal/v1/copilot/run"))
                .andRespond(withStatus(HttpStatus.UNPROCESSABLE_ENTITY)
                        .contentType(MediaType.APPLICATION_JSON)
                        .body("{\"code\":\"UNKNOWN_TOOL\"}"));
        CopilotQuotaService quotaService = mock(CopilotQuotaService.class);
        CopilotLogService logService = mock(CopilotLogService.class);
        CopilotOrchestrator orchestrator = new CopilotOrchestrator(
                quotaService, client, logService, mock(CopilotConsentService.class));
        UUID userId = UUID.randomUUID();

        CopilotIntelligenceException exception = assertThrows(CopilotIntelligenceException.class,
                () -> orchestrator.run(userId, null, requestFromFixture(), toolCall -> {
                    throw new AssertionError("Unknown tool signal must not dispatch a business tool");
                }));

        assertEquals(Failure.UNKNOWN_TOOL, exception.failure());
        verify(quotaService).reserve(userId);
        verify(logService).log(CopilotLogService.Tool.UNKNOWN, CopilotLogService.Status.REJECTED);
        server.verify();
    }

    @Test
    void preserveLesCategoriesInternesDesErreursFournisseurSansLeursDetails() throws IOException {
        Map<String, Failure> signals = Map.of(
                "PROVIDER_AUTHENTICATION", Failure.PROVIDER_AUTHENTICATION,
                "PROVIDER_RATE_LIMIT", Failure.PROVIDER_RATE_LIMIT,
                "PROVIDER_HTTP_ERROR", Failure.PROVIDER_HTTP_ERROR,
                "PROVIDER_INVALID_RESPONSE", Failure.PROVIDER_INVALID_RESPONSE);

        for (String code : signals.keySet()) {
            server.expect(requestTo("http://intelligence:8000/internal/v1/copilot/run"))
                    .andRespond(withStatus(HttpStatus.BAD_GATEWAY)
                            .contentType(MediaType.APPLICATION_JSON)
                            .body("{\"code\":\"" + code + "\"}"));
        }

        for (Map.Entry<String, Failure> signal : signals.entrySet()) {
            CopilotIntelligenceException exception = assertThrows(CopilotIntelligenceException.class,
                    () -> client.run(requestFromFixture()));

            assertEquals(signal.getValue(), exception.failure());
            assertNull(exception.getCause());
            org.junit.jupiter.api.Assertions.assertFalse(exception.getMessage().contains("private provider detail"));
        }
        server.verify();
    }

    @Test
    void neReconnaîtPasLesCodesInternesFournisseurSiLeStatutOuLeCorpsNeCorrespondPas() throws IOException {
        server.expect(requestTo("http://intelligence:8000/internal/v1/copilot/run"))
                .andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE)
                        .contentType(MediaType.APPLICATION_JSON)
                        .body("{\"code\":\"PROVIDER_RATE_LIMIT\"}"));
        server.expect(requestTo("http://intelligence:8000/internal/v1/copilot/run"))
                .andRespond(withStatus(HttpStatus.BAD_GATEWAY)
                        .contentType(MediaType.APPLICATION_JSON)
                        .body("{\"code\":\"PROVIDER_RATE_LIMIT\",\"detail\":\"private\"}"));
        server.expect(requestTo("http://intelligence:8000/internal/v1/copilot/run"))
                .andRespond(withStatus(HttpStatus.BAD_GATEWAY)
                        .contentType(MediaType.TEXT_PLAIN)
                        .body("{\"code\":\"PROVIDER_RATE_LIMIT\"}"));

        CopilotIntelligenceException wrongStatus = assertThrows(CopilotIntelligenceException.class,
                () -> client.run(requestFromFixture()));
        assertEquals(Failure.REMOTE_HTTP_ERROR, wrongStatus.failure());

        CopilotIntelligenceException wrongBody = assertThrows(CopilotIntelligenceException.class,
                () -> client.run(requestFromFixture()));
        assertEquals(Failure.REMOTE_HTTP_ERROR, wrongBody.failure());
        org.junit.jupiter.api.Assertions.assertFalse(wrongBody.getMessage().contains("private"));

        CopilotIntelligenceException wrongContentType = assertThrows(CopilotIntelligenceException.class,
                () -> client.run(requestFromFixture()));
        assertEquals(Failure.REMOTE_HTTP_ERROR, wrongContentType.failure());
        server.verify();
    }

    @Test
    void neReconnaitPasUn422DontLeCorpsContientUnAutreCodeOuUnNomBrut() throws IOException {
        server.expect(requestTo("http://intelligence:8000/internal/v1/copilot/run"))
                .andRespond(withStatus(HttpStatus.UNPROCESSABLE_ENTITY)
                        .contentType(MediaType.APPLICATION_JSON)
                        .body("{\"code\":\"UNKNOWN_TOOL\",\"name\":\"secret_tool_name\"}"));

        CopilotIntelligenceException exception = assertThrows(CopilotIntelligenceException.class,
                () -> client.run(requestFromFixture()));

        assertEquals(Failure.REQUEST_REJECTED, exception.failure());
        org.junit.jupiter.api.Assertions.assertFalse(exception.getMessage().contains("secret_tool_name"));
        assertNull(exception.getCause());
        server.verify();
    }

    @Test
    void neReconnaitPasLeSignalFixeSurUnStatutAutreQue422() throws IOException {
        server.expect(requestTo("http://intelligence:8000/internal/v1/copilot/run"))
                .andRespond(withStatus(HttpStatus.BAD_GATEWAY)
                        .contentType(MediaType.APPLICATION_JSON)
                        .body("{\"code\":\"UNKNOWN_TOOL\"}"));

        CopilotIntelligenceException exception = assertThrows(CopilotIntelligenceException.class,
                () -> client.run(requestFromFixture()));

        assertEquals(Failure.REMOTE_HTTP_ERROR, exception.failure());
        assertNull(exception.getCause());
        server.verify();
    }

    @Test
    void mappeLe501SansExposerLeCorpsErreur() throws IOException {
        assertHttpFailure(HttpStatus.NOT_IMPLEMENTED, Failure.NOT_IMPLEMENTED);
    }

    @Test
    void mappeLe413CommeDepassementDeTailleSansExposerLeCorpsErreur() throws IOException {
        assertHttpFailure(HttpStatus.PAYLOAD_TOO_LARGE, Failure.PAYLOAD_TOO_LARGE);
    }

    @Test
    void mappeLesAutresErreursHttpSansExposerLeCorpsErreur() throws IOException {
        assertHttpFailure(HttpStatus.INTERNAL_SERVER_ERROR, Failure.REMOTE_HTTP_ERROR);
    }

    @Test
    void neRetentePasAutomatiquementUneErreurHttp() throws IOException {
        server.expect(requestTo("http://intelligence:8000/internal/v1/copilot/run"))
                .andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE)
                        .contentType(MediaType.APPLICATION_JSON)
                        .body("{\"detail\":\"private prompt sentinel\"}"));

        CopilotIntelligenceException exception = assertThrows(CopilotIntelligenceException.class,
                () -> client.run(requestFromFixture()));

        assertEquals(Failure.REMOTE_HTTP_ERROR, exception.failure());
        assertNull(exception.getCause());
        server.verify();
    }

    @Test
    void mappeUnTimeoutSansConserverLeMessageDuTransport() throws IOException {
        server.expect(requestTo("http://intelligence:8000/internal/v1/copilot/run"))
                .andRespond(withException(new SocketTimeoutException("private prompt")));

        CopilotIntelligenceException exception = assertThrows(CopilotIntelligenceException.class,
                () -> client.run(requestFromFixture()));

        assertEquals(Failure.TIMEOUT, exception.failure());
        assertNull(exception.getCause());
        org.junit.jupiter.api.Assertions.assertFalse(exception.getMessage().contains("private prompt"));
        server.verify();
    }

    @Test
    void mappeUneErreurDeConnexionSansConserverLeMessageDuTransport() throws IOException {
        server.expect(requestTo("http://intelligence:8000/internal/v1/copilot/run"))
                .andRespond(withException(new ConnectException("private host")));

        CopilotIntelligenceException exception = assertThrows(CopilotIntelligenceException.class,
                () -> client.run(requestFromFixture()));

        assertEquals(Failure.UNAVAILABLE, exception.failure());
        assertNull(exception.getCause());
        org.junit.jupiter.api.Assertions.assertFalse(exception.getMessage().contains("private host"));
        server.verify();
    }

    @Test
    void refuseLesRequetesAuDessusDeLaLimiteAvantLeDispatch() {
        Request oversizedRequest = new Request(
                UUID.randomUUID(), Operation.CHAT, 1,
                Map.of("content", "x".repeat(CopilotIntelligenceClient.DEFAULT_MAX_PAYLOAD_BYTES)), List.of());

        CopilotIntelligenceException exception = assertThrows(CopilotIntelligenceException.class,
                () -> client.run(oversizedRequest));

        assertEquals(Failure.PAYLOAD_TOO_LARGE, exception.failure());
        server.verify();
    }

    @Test
    void valideLesBornesDocumenteesDeConfigurationDeLaTaille() {
        assertDoesNotThrow(() -> clientWithPayloadLimit(CopilotIntelligenceClient.MIN_CONFIGURED_PAYLOAD_BYTES));
        assertDoesNotThrow(() -> clientWithPayloadLimit(CopilotIntelligenceClient.MAX_CONFIGURED_PAYLOAD_BYTES));
        assertThrows(IllegalArgumentException.class,
                () -> clientWithPayloadLimit(0));
        assertThrows(IllegalArgumentException.class,
                () -> clientWithPayloadLimit(CopilotIntelligenceClient.MAX_CONFIGURED_PAYLOAD_BYTES + 1));
    }

    @Test
    void refuseLesReponsesAuDessusDeLaLimiteSansLesParser() throws IOException {
        String oversizedResponse = "{\"requestId\":\"11111111-1111-4111-8111-111111111111\",\"turn\":1,"
                + "\"type\":\"final\",\"result\":{\"padding\":\""
                + "x".repeat(CopilotIntelligenceClient.DEFAULT_MAX_PAYLOAD_BYTES) + "\"}}";
        server.expect(requestTo("http://intelligence:8000/internal/v1/copilot/run"))
                .andRespond(withSuccess(oversizedResponse, MediaType.APPLICATION_JSON));

        CopilotIntelligenceException exception = assertThrows(CopilotIntelligenceException.class,
                () -> client.run(requestFromFixture()));

        assertEquals(Failure.PAYLOAD_TOO_LARGE, exception.failure());
        server.verify();
    }

    @Test
    void refuseDeFaireUnAppelSiLeSecretDeServiceEstAbsent() {
        CopilotIntelligenceClient unconfigured = new CopilotIntelligenceClient(
                RestClient.builder().baseUrl("http://intelligence:8000").build(), "", new ObjectMapper(), VALIDATOR);

        assertThrows(IllegalStateException.class,
                () -> unconfigured.run(new Request(UUID.randomUUID(), Operation.CHAT, 1, Map.of(), List.of())));
        server.verify();
    }

    private String fixture(String name) throws IOException {
        try (var stream = getClass().getResourceAsStream("/copilot-v1/" + name)) {
            if (stream == null) {
                throw new IOException("Missing Copilot protocol fixture");
            }
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private void assertHttpFailure(HttpStatus status, Failure expectedFailure) throws IOException {
        server.expect(requestTo("http://intelligence:8000/internal/v1/copilot/run"))
                .andRespond(withStatus(status).contentType(MediaType.APPLICATION_JSON)
                        .body("{\"detail\":\"private prompt sentinel\"}"));

        CopilotIntelligenceException exception = assertThrows(CopilotIntelligenceException.class,
                () -> client.run(requestFromFixture()));

        assertEquals(expectedFailure, exception.failure());
        org.junit.jupiter.api.Assertions.assertFalse(exception.getMessage().contains("private prompt sentinel"));
        org.junit.jupiter.api.Assertions.assertFalse(exception.getMessage().contains("service-secret"));
        assertNull(exception.getCause());
        server.verify();
    }

    private Request requestFromFixture() throws IOException {
        return new ObjectMapper().readValue(fixture("request.json"), Request.class);
    }

    private CopilotIntelligenceClient clientWithPayloadLimit(int maxPayloadBytes) {
        return new CopilotIntelligenceClient(
                RestClient.builder().build(), "service-secret", new ObjectMapper(), VALIDATOR, maxPayloadBytes);
    }
}