package ma.shs.api.copilot;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;

@Service
public class CopilotAdviceContextService {

    private static final int MAX_MESSAGES = 30;

    private static final RowMapper<CopilotAdviceMessage> MESSAGE_MAPPER = (rs, row) ->
            new CopilotAdviceMessage(
                    CopilotAdviceMessage.SenderRole.valueOf(rs.getString("sender_role")),
                    rs.getString("content"),
                    rs.getObject("sent_at", OffsetDateTime.class));

    private final CopilotAdviceGuard adviceGuard;
    private final NamedParameterJdbcTemplate jdbc;

    public CopilotAdviceContextService(CopilotAdviceGuard adviceGuard, NamedParameterJdbcTemplate jdbc) {
        this.adviceGuard = adviceGuard;
        this.jdbc = jdbc;
    }

    public List<CopilotAdviceMessage> load(Authentication authentication, UUID conversationId) {
        adviceGuard.requireAllowed(authentication, conversationId);
        return List.copyOf(jdbc.query(
                "SELECT sender_role, content, sent_at FROM ("
                        + "SELECT CASE WHEN m.sender_id = c.tenant_id THEN 'TENANT' ELSE 'OWNER' END AS sender_role, "
                        + "m.content, m.sent_at, m.id "
                        + "FROM conversation c JOIN message m ON m.conversation_id = c.id "
                        + "WHERE c.id = :conversationId AND (m.sender_id = c.tenant_id OR m.sender_id = c.owner_id) "
                        + "ORDER BY m.sent_at DESC, m.id DESC LIMIT " + MAX_MESSAGES
                        + ") recent_messages ORDER BY sent_at ASC, id ASC",
                Map.of("conversationId", conversationId), MESSAGE_MAPPER));
    }
}