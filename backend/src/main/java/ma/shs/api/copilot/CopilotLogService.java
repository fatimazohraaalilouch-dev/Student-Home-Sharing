package ma.shs.api.copilot;

import java.util.UUID;
import ma.shs.api.copilot.CopilotProtocol.ToolName;
import org.springframework.stereotype.Service;

@Service
public class CopilotLogService {

    private final CopilotLogWriter writer;

    public CopilotLogService(CopilotLogWriter writer) {
        this.writer = writer;
    }

    public void log(UUID userId, Tool tool, Status status) {
        try {
            writer.write(userId, tool, status);
        } catch (RuntimeException ignored) {
            // Une panne de journalisation ne doit pas affecter la réponse Copilot.
        }
    }

    static Tool fromProtocol(ToolName name) {
        return switch (name) {
            case SEARCH_LISTINGS -> Tool.SEARCH_LISTINGS;
            case GET_LISTING -> Tool.GET_LISTING;
            case GET_RELIABILITY -> Tool.GET_RELIABILITY;
            case COMPARE_LISTINGS -> Tool.COMPARE_LISTINGS;
        };
    }

    public enum Tool {
        SEARCH_LISTINGS("search_listings"),
        GET_LISTING("get_listing"),
        GET_RELIABILITY("get_reliability"),
        COMPARE_LISTINGS("compare_listings"),
        UNKNOWN("UNKNOWN");

        private final String databaseValue;

        Tool(String databaseValue) {
            this.databaseValue = databaseValue;
        }

        String databaseValue() {
            return databaseValue;
        }
    }

    public enum Status {
        SUCCESS,
        NOT_FOUND,
        REJECTED,
        ERROR
    }
}