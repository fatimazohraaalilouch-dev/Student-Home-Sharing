package ma.shs.api.copilot;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.json.JsonMapper;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import jakarta.validation.Validation;
import ma.shs.api.copilot.CopilotProtocol.FinalResponse;
import ma.shs.api.copilot.CopilotProtocol.Operation;
import ma.shs.api.copilot.CopilotProtocol.Request;
import ma.shs.api.copilot.CopilotProtocol.Response;
import ma.shs.api.copilot.CopilotProtocol.ToolCallResponse;
import org.junit.jupiter.api.Test;

class CopilotProtocolTest {

    private final ObjectMapper mapper = CopilotIntelligenceClient.strictMapper(JsonMapper.builder().build());
    private final jakarta.validation.Validator validator = Validation.buildDefaultValidatorFactory().getValidator();

    @Test
    void litLaRequetePartageeEtRespecteLesChampsDeLEnveloppe() throws IOException {
        Request request = mapper.readValue(fixture("request.json"), Request.class);

        assertEquals(UUID.fromString("11111111-1111-4111-8111-111111111111"), request.requestId());
        assertEquals(Operation.CHAT, request.operation());
        assertEquals(1, request.turn());
        assertEquals(0, request.input().size());
        assertEquals(0, request.toolResults().size());
    }

    @Test
    void litLesDeuxVariantesDeReponseEtLeNomDoutilDocumente() throws IOException {
        Response toolCall = mapper.readValue(fixture("tool-call-response.json"), Response.class);
        Response finalResponse = mapper.readValue(fixture("final-response.json"), Response.class);

        ToolCallResponse call = assertInstanceOf(ToolCallResponse.class, toolCall);
        assertEquals(CopilotProtocol.ToolName.SEARCH_LISTINGS, call.toolCall().name());
        assertEquals(FinalResponse.class, finalResponse.getClass());
        assertEquals("tool_call", mapper.readTree(mapper.writeValueAsString(toolCall)).get("type").asText());
    }

    @Test
    void refuseLesProprietesInconnuesEtLesNomsDoutilNonDocumentes() throws IOException {
        String requestWithExtra = fixture("request.json").replace("\"turn\": 1,", "\"turn\": 1,\n  \"unexpected\": true,");
        String responseWithUnknownTool = fixture("tool-call-response.json")
                .replace("search_listings", "unknown_tool");

        assertThrows(JsonProcessingException.class, () -> mapper.readValue(requestWithExtra, Request.class));
        assertThrows(JsonProcessingException.class, () -> mapper.readValue(responseWithUnknownTool, Response.class));
    }

    @Test
    void lesMemeCasInvalidesPartagesSontRefusesCommeParPydantic() throws IOException {
        JsonNode cases = mapper.readTree(fixture("validation-cases.json"));
        assertEquals(22, cases.size());

        for (JsonNode testCase : cases) {
            String model = testCase.get("model").asText();
            JsonNode payload = testCase.get("payload");
            String name = testCase.get("name").asText();
            boolean accepted;
            try {
                if ("request".equals(model)) {
                    Request request = mapper.treeToValue(payload, Request.class);
                    accepted = validator.validate(request).isEmpty();
                } else {
                    Response response = mapper.treeToValue(payload, Response.class);
                    accepted = validator.validate(response).isEmpty();
                }
            } catch (JsonProcessingException exception) {
                accepted = false;
            }
            assertFalse(accepted, name);
        }
    }

    @Test
    void valideLesBornesDeTourSansFixerDeSchemasMetier() {
        var validator = Validation.buildDefaultValidatorFactory().getValidator();
        Request request = new Request(UUID.randomUUID(), Operation.CHAT, 4, java.util.Map.of(), java.util.List.of());

        assertFalse(validator.validate(request).isEmpty());
    }

    private String fixture(String name) throws IOException {
        try (var stream = getClass().getResourceAsStream("/copilot-v1/" + name)) {
            if (stream == null) {
                throw new IOException("Missing Copilot protocol fixture");
            }
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}