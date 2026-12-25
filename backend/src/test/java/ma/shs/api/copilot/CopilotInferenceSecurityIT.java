package ma.shs.api.copilot;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;
import ma.shs.api.IntegrationTestBase;
import ma.shs.api.user.TestUsers;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.MockMvc;

class CopilotInferenceSecurityIT extends IntegrationTestBase {

    @Autowired
    MockMvc mockMvc;

    @Autowired
    JdbcTemplate jdbc;

    private UUID userId;

    @BeforeEach
    void createFictionalUser() {
        userId = TestUsers.create(jdbc);
    }

    @AfterEach
    void deleteFictionalUser() {
        if (userId != null) {
            jdbc.update("DELETE FROM app_user WHERE id = ?", userId);
        }
    }

    @ParameterizedTest
    @MethodSource("inferencePaths")
    void futureInferenceEndpointsRequireAuthentication(String path) throws Exception {
        mockMvc.perform(post(path))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"))
                .andExpect(jsonPath("$.message").isNotEmpty())
                .andExpect(jsonPath("$.details").exists());
    }

    @ParameterizedTest
    @MethodSource("inferencePaths")
    void futureInferenceEndpointsRequireRoleUser(String path) throws Exception {
        mockMvc.perform(post(path).with(authentication(authenticationWithRole("ROLE_OTHER"))))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"))
                .andExpect(jsonPath("$.message").isNotEmpty())
                .andExpect(jsonPath("$.details").isMap());
    }

    @ParameterizedTest
    @MethodSource("inferencePaths")
    void roleUserPassesSecurityAndReachesRouteValidation(String path) throws Exception {
        int responseStatus = mockMvc.perform(post(path).with(authentication(authenticationWithRole("ROLE_USER"))))
                .andReturn().getResponse().getStatus();

        assertEquals(path.endsWith("/advice") ? 404 : 400, responseStatus);
    }

    @Test
    void existingConsentAndQuotaEndpointsKeepAuthenticationOnlyAccess() throws Exception {
        var otherRole = authentication(authenticationWithRole("ROLE_OTHER"));

        mockMvc.perform(get("/copilot/consents").with(otherRole))
                .andExpect(status().isOk());
        mockMvc.perform(get("/copilot/quota").with(otherRole))
                .andExpect(status().isOk());
        mockMvc.perform(put("/copilot/consents/CONVERSATION_ANALYSIS").with(otherRole))
                .andExpect(status().isOk());
        mockMvc.perform(delete("/copilot/consents/CONVERSATION_ANALYSIS").with(otherRole))
                .andExpect(status().isNoContent());
    }

    @Test
    void nonCopilotEndpointKeepsItsAccessAndApiErrorBehavior() throws Exception {
        mockMvc.perform(get("/me").with(authentication(authenticationWithRole("ROLE_OTHER"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(userId.toString()));

        mockMvc.perform(put("/me/active-space")
                        .with(authentication(authenticationWithRole("ROLE_USER")))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"space\":\"OWNER\"}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"))
                .andExpect(jsonPath("$.message").value("Espace non activé pour ce compte"))
                .andExpect(jsonPath("$.details").isMap());
    }

    private UsernamePasswordAuthenticationToken authenticationWithRole(String role) {
        return new UsernamePasswordAuthenticationToken(userId.toString(), null,
                List.of(new SimpleGrantedAuthority(role)));
    }

    private static Stream<String> inferencePaths() {
        return Stream.of("/copilot/chat", "/copilot/conversations/9f2d5a10-0d31-4c7b-8b10-987f8a6c0001/advice",
                "/copilot/compare", "/copilot/reliability");
    }
}