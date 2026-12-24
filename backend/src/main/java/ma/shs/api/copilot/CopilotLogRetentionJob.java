package ma.shs.api.copilot;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.Objects;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
public class CopilotLogRetentionJob {

    private static final Duration RETENTION = Duration.ofDays(30);

    private final NamedParameterJdbcTemplate jdbc;

    public CopilotLogRetentionJob(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Scheduled(cron = "0 0 0 * * *", zone = "UTC")
    public void purgeExpiredDaily() {
        purgeExpiredAt(Instant.now(Clock.systemUTC()));
    }

    int purgeExpiredAt(Instant now) {
        Objects.requireNonNull(now);
        OffsetDateTime threshold = OffsetDateTime.ofInstant(now.minus(RETENTION), ZoneOffset.UTC);
        return jdbc.update("DELETE FROM copilot_log WHERE created_at < :threshold", Map.of("threshold", threshold));
    }
}