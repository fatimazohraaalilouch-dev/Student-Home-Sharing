package ma.shs.api.copilot;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Supplier;
import ma.shs.api.common.ApiException;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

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

    @Transactional(propagation = Propagation.NEVER)
    public <T> T withGranted(UUID userId, CopilotScope scope, Supplier<T> action) {
        return withGranted(userId, scope, () -> {}, action);
    }

    @Transactional(propagation = Propagation.NEVER)
    public <T> T withGranted(
            UUID userId, CopilotScope scope, Runnable authorizationCheck, Supplier<T> action) {
        Objects.requireNonNull(userId);
        Objects.requireNonNull(scope);
        Objects.requireNonNull(authorizationCheck);
        Objects.requireNonNull(action);
        return withConsentLock(userId, scope, () -> {
            authorizationCheck.run();
            requireGranted(userId, scope);
            return action.get();
        });
    }

    @Transactional(propagation = Propagation.NEVER)
    public CopilotConsentDto grant(UUID userId, CopilotScope scope) {
        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("userId", userId)
                .addValue("scope", scope.name())
                .addValue("grantedAt", OffsetDateTime.now(ZoneOffset.UTC));
        return withConsentLock(userId, scope, () -> jdbc.queryForObject(
                    "INSERT INTO copilot_consent (user_id, conversation_id, scope, granted_at, revoked_at) "
                            + "VALUES (:userId, NULL, :scope, :grantedAt, NULL) "
                            + "ON CONFLICT (user_id, scope) "
                            + "WHERE conversation_id IS NULL AND revoked_at IS NULL "
                            + "DO UPDATE SET granted_at = copilot_consent.granted_at "
                            + "RETURNING scope, granted_at, revoked_at",
                    params, CONSENT_MAPPER));
    }

    @Transactional(propagation = Propagation.NEVER)
    public void revoke(UUID userId, CopilotScope scope) {
        withConsentLock(userId, scope, () -> {
            jdbc.update(
                    "UPDATE copilot_consent SET revoked_at = :revokedAt "
                            + "WHERE user_id = :userId AND conversation_id IS NULL "
                            + "AND scope = :scope AND revoked_at IS NULL",
                    new MapSqlParameterSource()
                            .addValue("userId", userId)
                            .addValue("scope", scope.name())
                            .addValue("revokedAt", OffsetDateTime.now(ZoneOffset.UTC)));
            return null;
        });
    }

    static int lockClassId(CopilotScope scope) {
        return CopilotConsentService.class.getName().hashCode() ^ scope.name().hashCode();
    }

    static int lockObjectId(UUID userId) {
        long folded = userId.getMostSignificantBits() ^ Long.rotateLeft(userId.getLeastSignificantBits(), 23);
        return (int) (folded ^ (folded >>> 32));
    }

    private <T> T withConsentLock(UUID userId, CopilotScope scope, Supplier<T> action) {
        int classId = lockClassId(scope);
        int objectId = lockObjectId(userId);
        return jdbc.getJdbcTemplate().execute((ConnectionCallback<T>) connection -> {
            if (!connection.getAutoCommit()) {
                throw new SQLException("Consent lock requires an auto-commit connection");
            }
            try (PreparedStatement lock = connection.prepareStatement("SELECT pg_advisory_lock(?, ?)")) {
                lock.setInt(1, classId);
                lock.setInt(2, objectId);
                try (ResultSet result = lock.executeQuery()) {
                    if (!result.next()) {
                        throw new SQLException("Consent lock was not acquired");
                    }
                }
            }
            try {
                return action.get();
            } finally {
                try (PreparedStatement unlock = connection.prepareStatement("SELECT pg_advisory_unlock(?, ?)")) {
                    unlock.setInt(1, classId);
                    unlock.setInt(2, objectId);
                    try (ResultSet result = unlock.executeQuery()) {
                        if (!result.next() || !result.getBoolean(1)) {
                            throw new SQLException("Consent lock was not released");
                        }
                    }
                }
            }
        });
    }
}