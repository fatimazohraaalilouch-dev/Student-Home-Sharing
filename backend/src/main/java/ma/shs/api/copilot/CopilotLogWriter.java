package ma.shs.api.copilot;

import java.util.Map;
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
    public void write(CopilotLogService.Tool tool, CopilotLogService.Status status) {
        jdbc.update("INSERT INTO copilot_log (tool_name, status) "
                        + "VALUES (:toolName, :status)",
                Map.of(
                        "toolName", tool.databaseValue(),
                        "status", status.name()));
    }
}