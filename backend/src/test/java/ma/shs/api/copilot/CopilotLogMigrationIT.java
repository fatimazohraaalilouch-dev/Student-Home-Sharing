package ma.shs.api.copilot;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import javax.sql.DataSource;
import ma.shs.api.IntegrationTestBase;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationVersion;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

class CopilotLogMigrationIT extends IntegrationTestBase {

    @Autowired
    DataSource dataSource;

    @Autowired
    JdbcTemplate jdbc;

    @Test
    void migrationDepuisV11ConserveLesMetadonneesCompatiblesEtSupprimeLeLienCompte() {
        String schema = "copilot_log_upgrade_" + UUID.randomUUID().toString().replace("-", "");
        jdbc.execute("CREATE SCHEMA " + schema);

        try {
            flyway(schema, "11").migrate();
            UUID userId = UUID.randomUUID();
            UUID logId = UUID.randomUUID();
            Instant createdAt = Instant.parse("2026-12-01T10:15:30Z");
            jdbc.update("INSERT INTO " + schema + ".app_user "
                            + "(id, email, password_hash, full_name) VALUES (?, ?, 'hash-factice', 'Utilisateur fictif')",
                    userId, "migration-" + userId + "@example.invalid");
            jdbc.update("INSERT INTO " + schema + ".copilot_log (id, user_id, tool_name, status, created_at) "
                            + "VALUES (?, ?, 'search_listings', 'SUCCESS', ?)",
                    logId, userId, Timestamp.from(createdAt));

            flyway(schema, "12").migrate();

            List<String> columns = jdbc.queryForList(
                    "SELECT column_name FROM information_schema.columns "
                            + "WHERE table_schema = ? AND table_name = 'copilot_log' ORDER BY ordinal_position",
                    String.class, schema);
            assertEquals(List.of("id", "tool_name", "status", "created_at"), columns);
            assertEquals(logId, jdbc.queryForObject(
                    "SELECT id FROM " + schema + ".copilot_log", UUID.class));
            assertEquals("search_listings", jdbc.queryForObject(
                    "SELECT tool_name FROM " + schema + ".copilot_log", String.class));
            assertEquals("SUCCESS", jdbc.queryForObject(
                    "SELECT status FROM " + schema + ".copilot_log", String.class));
            assertEquals(createdAt, jdbc.queryForObject(
                    "SELECT created_at FROM " + schema + ".copilot_log", Timestamp.class).toInstant());
            assertEquals(0, jdbc.queryForObject(
                    "SELECT count(*) FROM pg_constraint c "
                            + "JOIN pg_class t ON t.oid = c.conrelid "
                            + "JOIN pg_namespace n ON n.oid = t.relnamespace "
                            + "WHERE n.nspname = ? AND t.relname = 'copilot_log' AND c.contype = 'f'",
                    Integer.class, schema));
        } finally {
            jdbc.execute("DROP SCHEMA " + schema + " CASCADE");
        }
    }

    private Flyway flyway(String schema, String target) {
        return Flyway.configure()
                .dataSource(dataSource)
                .locations("classpath:db/migration")
                .schemas(schema)
                .defaultSchema(schema)
                .target(MigrationVersion.fromVersion(target))
                .load();
    }
}