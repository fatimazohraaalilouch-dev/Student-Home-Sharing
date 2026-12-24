package ma.shs.api.copilot;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import ma.shs.api.common.ApiException;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;

@Service
public class CopilotConsentService {

    private static final RowMapper<CopilotConsentDto> CONSENT_MAPPER = (rs, row) ->
            new CopilotConsentDto(
                    CopilotScope.valueOf(rs.getString("scope")),
                    rs.getObject("granted_at", OffsetDateTime.class),
                    rs.getObject("revoked_at", OffsetDateTime.class));

    private final NamedParameterJdbcTemplate jdbc;

    public CopilotConsentService(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public List<CopilotConsentDto> active(UUID userId) {
        return jdbc.query(
                "SELECT scope, granted_at, revoked_at FROM copilot_consent "
                        + "WHERE user_id = :userId AND conversation_id IS NULL AND revoked_at IS NULL "
                        + "ORDER BY scope",
                Map.of("userId", userId), CONSENT_MAPPER);
    }

    public void requireGranted(UUID userId, CopilotScope scope) {
        Boolean granted = jdbc.queryForObject(
                "SELECT EXISTS (SELECT 1 FROM copilot_consent "
                        + "WHERE user_id = :userId AND conversation_id IS NULL "
                        + "AND scope = :scope AND revoked_at IS NULL)",
                Map.of("userId", userId, "scope", scope.name()), Boolean.class);
        if (!Boolean.TRUE.equals(granted)) {
            throw ApiException.consentRequired();
        }
    }

    public CopilotConsentDto grant(UUID userId, CopilotScope scope) {
        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("userId", userId)
                .addValue("scope", scope.name())
                .addValue("grantedAt", OffsetDateTime.now(ZoneOffset.UTC));
        return jdbc.queryForObject(
                "INSERT INTO copilot_consent (user_id, conversation_id, scope, granted_at, revoked_at) "
                        + "VALUES (:userId, NULL, :scope, :grantedAt, NULL) "
                        + "ON CONFLICT (user_id, scope) "
                        + "WHERE conversation_id IS NULL AND revoked_at IS NULL "
                        + "DO UPDATE SET granted_at = copilot_consent.granted_at "
                        + "RETURNING scope, granted_at, revoked_at",
                params, CONSENT_MAPPER);
    }

    public void revoke(UUID userId, CopilotScope scope) {
        jdbc.update(
                "UPDATE copilot_consent SET revoked_at = :revokedAt "
                        + "WHERE user_id = :userId AND conversation_id IS NULL "
                        + "AND scope = :scope AND revoked_at IS NULL",
                new MapSqlParameterSource()
                        .addValue("userId", userId)
                        .addValue("scope", scope.name())
                        .addValue("revokedAt", OffsetDateTime.now(ZoneOffset.UTC)));
    }
}