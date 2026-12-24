package ma.shs.api.copilot;

import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Repository
public class CopilotLogWriter {

    private final NamedParameterJdbcTemplate jdbc;

    public CopilotLogWriter(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void write(UUID userId, CopilotLogService.Tool tool, CopilotLogService.Status status) {
        jdbc.update("INSERT INTO copilot_log (user_id, tool_name, status) "
                        + "VALUES (:userId, :toolName, :status)",
                Map.of(
                        "userId", userId,
                        "toolName", tool.databaseValue(),
                        "status", status.name()));
    }
}