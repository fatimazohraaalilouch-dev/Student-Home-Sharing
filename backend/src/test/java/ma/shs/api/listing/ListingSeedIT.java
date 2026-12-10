package ma.shs.api.listing;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.sql.SQLException;
import javax.sql.DataSource;
import ma.shs.api.IntegrationTestBase;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;

/**
 * Vérifie que le jeu de démonstration {@code db/seed/R__seed_demo_listings.sql} s'exécute sur le schéma
 * réel, qu'il contient au moins 30 annonces publiées et qu'on peut le rejouer sans doublon.
 * Les données sont effacées ensuite : la base de test est partagée avec les autres tests.
 */
class ListingSeedIT extends IntegrationTestBase {

    private static final String OWNER = "00000000-0000-4000-8000-0000000000d1";

    @Autowired
    DataSource dataSource;
    @Autowired
    JdbcTemplate jdbc;

    @AfterEach
    void cleanUp() {
        jdbc.update("DELETE FROM listing WHERE owner_id = ?::uuid", OWNER);
        jdbc.update("DELETE FROM user_space WHERE user_id = ?::uuid", OWNER);
        jdbc.update("DELETE FROM app_user WHERE id = ?::uuid", OWNER);
    }

    private void runSeed() throws SQLException {
        try (var connection = dataSource.getConnection()) {
            new ResourceDatabasePopulator(new ClassPathResource("db/seed/R__seed_demo_listings.sql"))
                    .populate(connection);
        }
    }

    @Test
    void leJeuDeDemo_contientAuMoins30AnnoncesPubliees_etSeRejoueSansDoublon() throws Exception {
        runSeed();
        Integer published = jdbc.queryForObject(
                "SELECT count(*) FROM listing WHERE owner_id = ?::uuid AND status = 'PUBLISHED'", Integer.class, OWNER);
        assertTrue(published != null && published >= 30, "annonces publiées : " + published);
        Integer total = jdbc.queryForObject("SELECT count(*) FROM listing WHERE owner_id = ?::uuid", Integer.class, OWNER);

        runSeed();
        assertEquals(total, jdbc.queryForObject(
                "SELECT count(*) FROM listing WHERE owner_id = ?::uuid", Integer.class, OWNER));
    }
}
