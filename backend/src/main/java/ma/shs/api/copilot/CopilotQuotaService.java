package ma.shs.api.copilot;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import ma.shs.api.common.ApiException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;

/** Quota Copilot partagé : appeler reserve hors transaction, juste avant chaque dispatch d'inférence. */
@Service
public class CopilotQuotaService {

    public static final int DAILY_LIMIT = 20;

    private final NamedParameterJdbcTemplate jdbc;
    private final Clock clock;

    @Autowired
    public CopilotQuotaService(NamedParameterJdbcTemplate jdbc) {
        this(jdbc, Clock.systemUTC());
    }

    CopilotQuotaService(NamedParameterJdbcTemplate jdbc, Clock clock) {
        this.jdbc = jdbc;
        this.clock = clock;
    }

    /** Lecture non consommatrice : n'insère aucune ligne si le compte n'a pas encore réservé. */
    public CopilotQuotaDto current(UUID userId) {
        QuotaWindow window = currentWindow();
        List<Integer> counts = jdbc.query(
                "SELECT request_count FROM copilot_usage "
                        + "WHERE user_id = :userId AND window_start = :windowStart",
                new MapSqlParameterSource()
                        .addValue("userId", userId)
                        .addValue("windowStart", window.windowStart()),
                (rs, row) -> rs.getInt("request_count"));
        int used = counts.isEmpty() ? 0 : counts.get(0);
        return new CopilotQuotaDto(Math.max(0, DAILY_LIMIT - used), window.windowResetAt());
    }

    /** Réservation atomique commune aux futures routes d'inférence. */
    public void reserve(UUID userId) {
        QuotaWindow window = currentWindow();
        List<Integer> counts = jdbc.query(
                "INSERT INTO copilot_usage (user_id, window_start, request_count) "
                        + "VALUES (:userId, :windowStart, 1) "
                        + "ON CONFLICT (user_id, window_start) DO UPDATE "
                        + "SET request_count = copilot_usage.request_count + 1 "
                        + "WHERE copilot_usage.request_count < 20 "
                        + "RETURNING request_count",
                new MapSqlParameterSource()
                        .addValue("userId", userId)
                        .addValue("windowStart", window.windowStart()),
                (rs, row) -> rs.getInt("request_count"));
        if (counts.isEmpty()) {
            throw ApiException.copilotRateLimit(window.retryAfterSeconds());
        }
    }

    private QuotaWindow currentWindow() {
        Instant now = clock.instant();
        LocalDate utcDate = now.atZone(ZoneOffset.UTC).toLocalDate();
        OffsetDateTime start = utcDate.atStartOfDay(ZoneOffset.UTC).toOffsetDateTime();
        OffsetDateTime reset = utcDate.plusDays(1).atStartOfDay(ZoneOffset.UTC).toOffsetDateTime();
        return new QuotaWindow(now, start, reset);
    }

    private record QuotaWindow(Instant now, OffsetDateTime windowStart, OffsetDateTime windowResetAt) {
        private int retryAfterSeconds() {
            Duration remaining = Duration.between(now, windowResetAt.toInstant());
            long seconds = remaining.getSeconds();
            if (remaining.getNano() > 0) {
                seconds++;
            }
            return Math.toIntExact(Math.max(1, seconds));
        }
    }
}