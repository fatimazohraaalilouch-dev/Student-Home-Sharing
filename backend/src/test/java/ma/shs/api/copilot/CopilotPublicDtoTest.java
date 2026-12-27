package ma.shs.api.copilot;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonMappingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import ma.shs.api.common.ApiError;
import ma.shs.api.common.ApiException;
import ma.shs.api.common.GlobalExceptionHandler;
import ma.shs.api.copilot.CopilotProtocol.Operation;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class CopilotPublicDtoTest {

    private static final String DISCLAIMER =
            "Réponse générée par IA : Copilot peut se tromper. Vérifiez les informations avant de vous engager.";
    private static ValidatorFactory validatorFactory;
    private static Validator beanValidator;
    private static CopilotPublicResponseValidator responseValidator;

    @BeforeAll
    static void setUpValidator() {
        validatorFactory = Validation.buildDefaultValidatorFactory();
        beanValidator = validatorFactory.getValidator();
        responseValidator = new CopilotPublicResponseValidator(beanValidator);
    }

    @AfterAll
    static void closeValidator() {
        validatorFactory.close();
    }

    @Test
    void lesOperationsNonAdviceAcceptentLaReponseCopilotReply() {
        Map<String, Object> result = replyResult();

        for (Operation operation : List.of(Operation.CHAT, Operation.COMPARE, Operation.RELIABILITY)) {
            CopilotReplyDto reply = assertInstanceOf(
                    CopilotReplyDto.class, responseValidator.validateFinalResult(operation, result));
            assertEquals("Conseil fictif", reply.text());
            assertEquals("MEDIUM", reply.certainty());
            assertEquals(DISCLAIMER, reply.disclaimer());
            assertNull(reply.listings());
        }
    }

    @Test
    void adviceAccepteLesChampsFacultatifsAbsentsOuDesTableauxDeChaines() {
        Map<String, Object> requiredOnly = adviceResult();
        CopilotAdviceDto minimal = assertInstanceOf(
                CopilotAdviceDto.class, responseValidator.validateFinalResult(Operation.ADVICE, requiredOnly));
        assertNull(minimal.attentionPoints());
        assertNull(minimal.options());

        Map<String, Object> withOptionalFields = new HashMap<>(requiredOnly);
        withOptionalFields.put("attentionPoints", List.of("Point fictif"));
        withOptionalFields.put("options", List.of("Demander des précisions"));
        CopilotAdviceDto complete = assertInstanceOf(
                CopilotAdviceDto.class, responseValidator.validateFinalResult(Operation.ADVICE, withOptionalFields));
        assertEquals(List.of("Point fictif"), complete.attentionPoints());
        assertEquals(List.of("Demander des précisions"), complete.options());
    }

    @Test
    void listingsOptionnelPreserveLesTypesEtNullabilitesOpenApi() {
        Map<String, Object> card = new HashMap<>();
        card.put("id", "f47ac10b-58cc-4372-a567-0e02b2c3d479");
        card.put("type", "ROOM");
        card.put("status", "PUBLISHED");
        card.put("distanceKm", null);
        Map<String, Object> result = new HashMap<>(replyResult());
        result.put("listings", List.of(card));

        CopilotReplyDto reply = assertInstanceOf(
                CopilotReplyDto.class, responseValidator.validateFinalResult(Operation.CHAT, result));
        assertEquals(UUID.fromString("f47ac10b-58cc-4372-a567-0e02b2c3d479"), reply.listings().getFirst().id());
        assertNull(reply.listings().getFirst().distanceKm());
        assertTrue(beanValidator.validate(reply).isEmpty());
    }

    @Test
    void proprietesObligatoiresEtCertaintySontValideesStrictement() {
        Map<String, Object> missing = new HashMap<>(replyResult());
        missing.remove("disclaimer");
        assertInvalid(Operation.CHAT, missing);

        Map<String, Object> nullRequired = new HashMap<>(adviceResult());
        nullRequired.put("suggestedReply", null);
        assertInvalid(Operation.ADVICE, nullRequired);

        Map<String, Object> invalidCertainty = new HashMap<>(replyResult());
        invalidCertainty.put("certainty", "CERTAIN");
        assertInvalid(Operation.RELIABILITY, invalidCertainty);

        Map<String, Object> highCertainty = new HashMap<>(replyResult());
        highCertainty.put("certainty", "HIGH");
        CopilotReplyDto acceptedHigh = assertInstanceOf(CopilotReplyDto.class,
                responseValidator.validateFinalResult(Operation.CHAT, highCertainty));
        assertEquals("HIGH", acceptedHigh.certainty());
    }

    @Test
    void disclaimerDoitContenirLeLibelleExactPourLesDeuxContratsPublics() {
        Map<String, Object> invalidReply = new HashMap<>(replyResult());
        invalidReply.put("disclaimer", "Avertissement fictif sans le libellé requis");
        assertInvalid(Operation.CHAT, invalidReply);

        Map<String, Object> invalidAdvice = new HashMap<>(adviceResult());
        invalidAdvice.put("disclaimer", "Avertissement fictif sans le libellé requis");
        assertInvalid(Operation.ADVICE, invalidAdvice);
    }

    @Test
    void typeIncorrectEtProprieteInconnueSontRefuses() {
        Map<String, Object> invalidText = new HashMap<>(replyResult());
        invalidText.put("text", 42);
        assertInvalid(Operation.CHAT, invalidText);

        Map<String, Object> unknownField = new HashMap<>(adviceResult());
        unknownField.put("userId", UUID.randomUUID().toString());
        assertInvalid(Operation.ADVICE, unknownField);

        Map<String, Object> invalidOptionalList = new HashMap<>(adviceResult());
        invalidOptionalList.put("options", List.of("option", 3));
        assertInvalid(Operation.ADVICE, invalidOptionalList);
    }

    @Test
    void carteRefuseLesProprietesEtValeursInconnues() {
        Map<String, Object> unknownCardField = new HashMap<>();
        unknownCardField.put("latitudeExacte", 35.0);
        Map<String, Object> result = new HashMap<>(replyResult());
        result.put("listings", List.of(unknownCardField));
        assertInvalid(Operation.CHAT, result);

        Map<String, Object> invalidCardEnum = new HashMap<>();
        invalidCardEnum.put("type", "UNKNOWN_TYPE");
        result.put("listings", List.of(invalidCardEnum));
        assertInvalid(Operation.CHAT, result);

        Map<String, Object> invalidCardNumber = new HashMap<>();
        invalidCardNumber.put("compatibilityPercent", 101);
        result.put("listings", List.of(invalidCardNumber));
        assertInvalid(Operation.CHAT, result);
    }

    @Test
    void validationRetourneUneApiErrorAvecLeCodeExistant() {
        Map<String, Object> invalid = new HashMap<>(replyResult());
        invalid.remove("certainty");
        ApiException exception = assertThrows(ApiException.class,
                () -> responseValidator.validateFinalResult(Operation.CHAT, invalid));

        var response = new GlobalExceptionHandler().handleApi(exception);
        assertEquals(400, response.getStatusCode().value());
        ApiError body = response.getBody();
        assertEquals("VALIDATION_ERROR", body.code());
        assertEquals("Données invalides", body.message());
        assertEquals(Set.of("result"), body.details().keySet());
        assertEquals("Réponse Copilot invalide", body.details().get("result"));
    }

    @Test
    void serialisationRespecteLesNomsEtOmetLesChampsFacultatifsAbsents() throws Exception {
        ObjectMapper mapper = new ObjectMapper();
        CopilotReplyDto reply = (CopilotReplyDto) responseValidator.validateFinalResult(Operation.CHAT, replyResult());
        var replyJson = mapper.readTree(mapper.writeValueAsBytes(reply));
        assertTrue(replyJson.has("text"));
        assertTrue(replyJson.has("certainty"));
        assertTrue(replyJson.has("disclaimer"));
        assertFalse(replyJson.has("listings"));

        CopilotAdviceDto advice = (CopilotAdviceDto) responseValidator.validateFinalResult(Operation.ADVICE, adviceResult());
        var adviceJson = mapper.readTree(mapper.writeValueAsBytes(advice));
        assertTrue(adviceJson.has("summary"));
        assertTrue(adviceJson.has("certainty"));
        assertTrue(adviceJson.has("suggestedReply"));
        assertTrue(adviceJson.has("disclaimer"));
        assertFalse(adviceJson.has("attentionPoints"));
        assertFalse(adviceJson.has("options"));
    }

    @Test
    void dtoRequetesValidentLesChampsRequisCardinaliteEtDistinctivite() throws Exception {
        assertTrue(beanValidator.validate(new CopilotChatRequest("message fictif")).isEmpty());
        assertFalse(beanValidator.validate(new CopilotChatRequest(null)).isEmpty());

        List<UUID> distinct = List.of(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID());
        assertTrue(beanValidator.validate(new CopilotCompareRequest(distinct)).isEmpty());
        assertFalse(beanValidator.validate(new CopilotCompareRequest(distinct.subList(0, 2))).isEmpty());
        assertFalse(beanValidator.validate(new CopilotCompareRequest(
                List.of(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID()))).isEmpty());
        assertFalse(beanValidator.validate(new CopilotCompareRequest(
                List.of(distinct.getFirst(), distinct.getFirst(), distinct.getLast()))).isEmpty());
        assertTrue(beanValidator.validate(new CopilotReliabilityRequest(UUID.randomUUID())).isEmpty());
        assertFalse(beanValidator.validate(new CopilotReliabilityRequest(null)).isEmpty());

        ObjectMapper mapper = new ObjectMapper();
        assertThrows(JsonMappingException.class, () -> mapper.readValue(
                "{\"listingIds\":[\"f47ac10b-58cc-4372-a567-0e02b2c3d479\","
                        + "\"f47ac10b-58cc-4372-a567-0e02b2c3d480\","
                        + "\"f47ac10b-58cc-4372-a567-0e02b2c3d481\"],\"extra\":true}",
                CopilotCompareRequest.class));
        assertThrows(JsonMappingException.class, () -> mapper.readValue(
                "{\"listingId\":\"f47ac10b-58cc-4372-a567-0e02b2c3d479\",\"extra\":true}",
                CopilotReliabilityRequest.class));
        assertThrows(JsonMappingException.class, () -> mapper.readValue(
                "{\"listingId\":\"not-a-uuid\"}", CopilotReliabilityRequest.class));
    }

    private static void assertInvalid(Operation operation, Map<String, Object> result) {
        ApiException exception = assertThrows(ApiException.class,
                () -> responseValidator.validateFinalResult(operation, result));
        assertEquals("VALIDATION_ERROR", exception.code());
        assertEquals(400, exception.status().value());
    }

    private static Map<String, Object> replyResult() {
        return Map.of("text", "Conseil fictif", "certainty", "MEDIUM", "disclaimer", DISCLAIMER);
    }

    private static Map<String, Object> adviceResult() {
        return Map.of("summary", "Résumé fictif", "certainty", "LOW", "suggestedReply", "Brouillon fictif",
                "disclaimer", DISCLAIMER);
    }
}