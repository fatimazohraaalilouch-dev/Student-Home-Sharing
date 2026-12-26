package ma.shs.api.copilot;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;
import ma.shs.api.common.ApiException;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;

class CopilotAdviceContextServiceTest {

    @Test
    void consentementRefuseAvantTouteRequeteDeContenu() {
        CopilotAdviceGuard adviceGuard = mock(CopilotAdviceGuard.class);
        NamedParameterJdbcTemplate jdbc = mock(NamedParameterJdbcTemplate.class);
        CopilotAdviceContextService contextService = new CopilotAdviceContextService(adviceGuard, jdbc);
        Authentication authentication = authentication();
        UUID conversationId = UUID.randomUUID();
        doThrow(ApiException.consentRequired())
                .when(adviceGuard).withAllowed(eq(authentication), eq(conversationId), any(Supplier.class));

        ApiException exception = assertThrows(ApiException.class,
                () -> contextService.load(authentication, conversationId));

        assertEquals(HttpStatus.UNPROCESSABLE_ENTITY, exception.status());
        assertEquals("CONSENT_REQUIRED", exception.code());
        verify(adviceGuard).withAllowed(eq(authentication), eq(conversationId), any(Supplier.class));
        verifyNoInteractions(jdbc);
    }

    @Test
    void conversationNonAutoriseeNeDeclencheAucuneLectureDeContenu() {
        CopilotAdviceGuard adviceGuard = mock(CopilotAdviceGuard.class);
        NamedParameterJdbcTemplate jdbc = mock(NamedParameterJdbcTemplate.class);
        CopilotAdviceContextService contextService = new CopilotAdviceContextService(adviceGuard, jdbc);
        Authentication authentication = authentication();
        UUID conversationId = UUID.randomUUID();
        ApiException forbidden = ApiException.forbidden("Vous ne participez pas à cette conversation");
        doThrow(forbidden).when(adviceGuard)
                .withAllowed(eq(authentication), eq(conversationId), any(Supplier.class));

        ApiException exception = assertThrows(ApiException.class,
                () -> contextService.load(authentication, conversationId));

        assertEquals(HttpStatus.FORBIDDEN, exception.status());
        verify(adviceGuard).withAllowed(eq(authentication), eq(conversationId), any(Supplier.class));
        verifyNoInteractions(jdbc);
    }

    private Authentication authentication() {
        return new UsernamePasswordAuthenticationToken(UUID.randomUUID().toString(), null, List.of());
    }
}