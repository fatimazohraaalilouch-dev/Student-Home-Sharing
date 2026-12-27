package ma.shs.api.copilot;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.net.ServerSocket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import ma.shs.api.IntegrationTestBase;
import ma.shs.api.auth.JwtService;
import ma.shs.api.copilot.CopilotIntelligenceException.Failure;
import ma.shs.api.copilot.CopilotProtocol.Operation;
import ma.shs.api.copilot.CopilotProtocol.Request;
import ma.shs.api.user.TestUsers;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class CopilotPythonIntegrationIT extends IntegrationTestBase {

    private static final String SERVICE_TOKEN = "integration-service-token-factice";
    private static final String DISCLAIMER =
            "Réponse générée par IA : Copilot peut se tromper. Vérifiez les informations avant de vous engager.";
    private static final PythonService PYTHON = PythonService.start();

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("shs.intelligence-url", PYTHON::baseUrl);
        registry.add("shs.intelligence-service-token", () -> SERVICE_TOKEN);
    }

    @Autowired
    TestRestTemplate http;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    JwtService jwtService;

    @Autowired
    ObjectMapper objectMapper;

    @Autowired
    CopilotIntelligenceClient intelligenceClient;

    private UUID userId;
    private UUID listingId;

    @BeforeEach
    void prepareFakesAndFixtures() throws Exception {
        jdbc.update("DELETE FROM copilot_log");
        pythonRequest("POST", "/__test/reset", null);
        userId = TestUsers.create(jdbc);
        listingId = UUID.randomUUID();
        jdbc.update("INSERT INTO listing (id, owner_id, title, description, type, price_monthly, "
                        + "charges_included, deposit_amount, city, surface_m2, bedrooms, furnished, available_from, "
                        + "status, published_at, location) VALUES (?, ?, ?, ?, 'STUDIO', 1800, true, 1800, 'Rabat', "
                        + "24.5, 1, true, '2027-01-15', 'PUBLISHED', now(), "
                        + "ST_SetSRID(ST_MakePoint(-6.8, 34.0), 4326)::geography)",
                listingId, userId, "Annonce integration fictive", "Description fictive exclue de Groq");
    }

    @AfterEach
    void cleanFixturesAndAssertNoRealProviderTransport() throws Exception {
        jdbc.update("DELETE FROM copilot_log");
        if (userId != null) {
            jdbc.update("DELETE FROM listing WHERE id = ?", listingId);
            jdbc.update("DELETE FROM app_user WHERE id = ?", userId);
        }
        JsonNode state = pythonState();
        assertEquals(0, state.path("realTransportAttempts").asInt(),
                "Aucun appel HTTP réel vers Groq ne doit être tenté pendant le test");
    }

    @AfterAll
    static void stopPythonService() {
        PYTHON.close();
    }

    @Test
    void reponseFinaleTraverseControllerSpringFastApiEtTransportFournisseurSimule() throws Exception {
        ResponseEntity<JsonNode> response = postChat("fake-integration:final");

        assertTrue(response.getStatusCode().is2xxSuccessful());
        assertEquals("Réponse finale fictive", response.getBody().path("text").asText());
        assertTrue(response.getBody().hasNonNull("certainty"));
        assertEquals(DISCLAIMER, response.getBody().path("disclaimer").asText());
        assertEquals(1, pythonState().path("calls").size());
    }

    @Test
    void cycleOutilPasseParDispatcherPuisRetourneToolResultsAuTourSuivant() throws Exception {
        ResponseEntity<JsonNode> response = postChat("fake-integration:cycle:" + listingId);

        assertTrue(response.getStatusCode().is2xxSuccessful());
        assertEquals("Cycle fictif termine", response.getBody().path("text").asText());
        JsonNode calls = pythonState().path("calls");
        assertEquals(2, calls.size());
        assertTrue(calls.get(0).path("toolResults").isEmpty());
        assertEquals(1, calls.get(1).path("toolResults").size());
        assertTrue(calls.get(1).path("toolResults").get(0).path("result").has("title"));
        assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM copilot_log "
                + "WHERE tool_name = 'get_listing' AND status = 'SUCCESS'", Integer.class));
    }

    @Test
    void outilInconnuEstJournaliseSansNomBrutEtSansDispatch() throws Exception {
        ResponseEntity<JsonNode> response = postChat("fake-integration:unknown");

        assertEquals(500, response.getStatusCode().value());
        assertEquals("SERVER_ERROR", response.getBody().path("code").asText());
        assertTrue(response.getBody().has("message"));
        assertTrue(response.getBody().has("details"));
        assertFalse(response.getBody().toString().contains("unapproved_private_tool"));
        assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM copilot_log "
                + "WHERE tool_name = 'UNKNOWN' AND status = 'REJECTED'", Integer.class));
        assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM copilot_log", Integer.class));
        assertEquals(1, pythonState().path("calls").size());
    }

    @Test
    void outilInconnuAuTroisiemeTourEstJournaliseSansTroisiemeDispatch() throws Exception {
        ResponseEntity<JsonNode> response = postChat("fake-integration:unknown-third:" + listingId);

        assertEquals(500, response.getStatusCode().value());
        assertEquals("SERVER_ERROR", response.getBody().path("code").asText());
        assertFalse(response.getBody().toString().contains("unapproved_private_tool"));
        JsonNode calls = pythonState().path("calls");
        assertEquals(3, calls.size());
        assertEquals("auto", calls.get(0).path("toolChoice").asText());
        assertEquals("auto", calls.get(1).path("toolChoice").asText());
        assertEquals("none", calls.get(2).path("toolChoice").asText());
        assertEquals(2, jdbc.queryForObject("SELECT count(*) FROM copilot_log "
                + "WHERE tool_name = 'get_listing' AND status = 'SUCCESS'", Integer.class));
        assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM copilot_log "
                + "WHERE tool_name = 'UNKNOWN' AND status = 'REJECTED'", Integer.class));
        assertEquals(3, jdbc.queryForObject("SELECT count(*) FROM copilot_log", Integer.class));
    }

    @Test
    void lesQuatreCategoriesFournisseurRestentDistinctesJusquaSpring() {
        Map<String, Failure> cases = Map.of(
                "authentication", Failure.PROVIDER_AUTHENTICATION,
                "rate_limit", Failure.PROVIDER_RATE_LIMIT,
                "provider_http_error", Failure.PROVIDER_HTTP_ERROR,
                "invalid_response", Failure.PROVIDER_INVALID_RESPONSE);

        cases.forEach((category, expectedFailure) -> {
            Request request = new Request(UUID.randomUUID(), Operation.CHAT, 1,
                    Map.of("message", "fake-integration:error:" + category), List.of());
            CopilotIntelligenceException exception = org.junit.jupiter.api.Assertions.assertThrows(
                    CopilotIntelligenceException.class, () -> intelligenceClient.run(request));
            assertEquals(expectedFailure, exception.failure());
            assertFalse(exception.getMessage().contains("private provider detail"));
        });
    }

    @Test
    void erreurFournisseurResteUneApiErrorPubliqueGenerique() throws Exception {
        for (String category : List.of("authentication", "rate_limit", "provider_http_error", "invalid_response")) {
            ResponseEntity<JsonNode> response = postChat("fake-integration:error:" + category);

            assertEquals(503, response.getStatusCode().value());
            assertEquals("COPILOT_UNAVAILABLE", response.getBody().path("code").asText());
            assertTrue(response.getBody().has("message"));
            assertTrue(response.getBody().has("details"));
            assertFalse(response.getBody().toString().contains(category));
            assertFalse(response.getBody().toString().contains("private provider detail"));
            assertFalse(response.getBody().has("text"));
        }
    }

    private ResponseEntity<JsonNode> postChat(String message) throws Exception {
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(jwtService.createAccessToken(userId.toString(), "USER"));
        headers.setContentType(MediaType.APPLICATION_JSON);
        String request = objectMapper.writeValueAsString(Map.of("message", message));
        return http.postForEntity("/copilot/chat", new HttpEntity<>(request, headers), JsonNode.class);
    }

    private JsonNode pythonState() throws Exception {
        return objectMapper.readTree(pythonRequest("GET", "/__test/state", null));
    }

    private static String pythonRequest(String method, String path, String body) throws Exception {
        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create(PYTHON.baseUrl() + path))
                .timeout(Duration.ofSeconds(5));
        if (body == null) {
            request.method(method, HttpRequest.BodyPublishers.noBody());
        } else {
            request.header("Content-Type", "application/json")
                    .method(method, HttpRequest.BodyPublishers.ofString(body));
        }
        return HttpClient.newHttpClient().send(request.build(), HttpResponse.BodyHandlers.ofString()).body();
    }

    private static final class PythonService implements AutoCloseable {

        private final Process process;
        private final String baseUrl;

        private PythonService(Process process, int port) {
            this.process = process;
            this.baseUrl = "http://127.0.0.1:" + port;
        }

        static PythonService start() {
            try {
                Path root = Path.of(System.getProperty("user.dir")).toAbsolutePath();
                if (!Files.isDirectory(root.resolve("intelligence"))) {
                    root = root.getParent();
                }
                Path intelligence = root.resolve("intelligence");
                Path venvPython = intelligence.resolve(".venv").resolve("Scripts").resolve("python.exe");
                String python = Files.isRegularFile(venvPython) ? venvPython.toString() : "python";
                int port;
                try (ServerSocket socket = new ServerSocket(0)) {
                    port = socket.getLocalPort();
                }
                ProcessBuilder builder = new ProcessBuilder(
                        python, "tests/copilot_integration_server.py", "--port", Integer.toString(port));
                builder.directory(intelligence.toFile());
                builder.redirectErrorStream(true);
                builder.redirectOutput(ProcessBuilder.Redirect.DISCARD);
                builder.environment().put("SHS_INTELLIGENCE_SERVICE_TOKEN", SERVICE_TOKEN);
                builder.environment().put("SHS_LLM_API_KEY", "integration-test-only-key");
                builder.environment().put("SHS_LLM_MODEL", "openai/gpt-oss-20b");
                Process process = builder.start();
                PythonService service = new PythonService(process, port);
                service.awaitReady();
                return service;
            } catch (Exception exception) {
                throw new IllegalStateException("Could not start the fake-provider FastAPI integration service",
                        exception);
            }
        }

        String baseUrl() {
            return baseUrl;
        }

        private void awaitReady() throws Exception {
            HttpClient client = HttpClient.newHttpClient();
            URI health = URI.create(baseUrl + "/health");
            long deadline = System.nanoTime() + Duration.ofSeconds(30).toNanos();
            while (System.nanoTime() < deadline) {
                if (!process.isAlive()) {
                    throw new IllegalStateException("Fake-provider FastAPI process exited during startup");
                }
                try {
                    HttpResponse<String> response = client.send(
                            HttpRequest.newBuilder(health).timeout(Duration.ofSeconds(1)).GET().build(),
                            HttpResponse.BodyHandlers.ofString());
                    if (response.statusCode() == 200) {
                        return;
                    }
                } catch (IOException ignored) {
                    Thread.sleep(100);
                }
            }
            close();
            throw new IllegalStateException("Fake-provider FastAPI health check timed out");
        }

        @Override
        public void close() {
            process.destroy();
            try {
                if (!process.waitFor(5, java.util.concurrent.TimeUnit.SECONDS)) {
                    process.destroyForcibly();
                }
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
                process.destroyForcibly();
            }
        }
    }
}