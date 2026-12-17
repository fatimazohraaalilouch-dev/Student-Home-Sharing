package ma.shs.api.listing;

import static ma.shs.api.user.TestUsers.loggedAs;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.UUID;
import ma.shs.api.IntegrationTestBase;
import ma.shs.api.user.TestUsers;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;

/** Coordonnées des cartes d'annonce pour la carte Android (S3-B3) : arrondies, jamais exactes. */
class ListingCoordinatesIT extends IntegrationTestBase {

    @Autowired
    MockMvc mockMvc;
    @Autowired
    JdbcTemplate jdbc;

    UUID owner = null;

    @AfterEach
    void cleanUp() {
        if (owner != null) {
            jdbc.update("DELETE FROM listing WHERE owner_id = ?", owner);
        }
    }

    private void listing(UUID forOwner, String title, String pointSql) {
        jdbc.update("INSERT INTO listing (owner_id, title, type, price_monthly, city, status, location) "
                + "VALUES (?, ?, 'STUDIO', 1500, 'Al Hoceima', 'PUBLISHED', " + pointSql + ")", forOwner, title);
    }

    @Test
    void recherche_renvoieLatitudeEtLongitudeArrondiesA3Decimales() throws Exception {
        owner = TestUsers.create(jdbc);
        UUID tenant = TestUsers.create(jdbc);
        listing(owner, "Avec position", "ST_SetSRID(ST_MakePoint(-3.861684, 35.172465), 4326)::geography");

        mockMvc.perform(get("/listings/search").with(loggedAs(tenant)).param("bbox", "-4.2,34.9,-3.6,35.4")
                        .param("size", "50"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[?(@.title=='Avec position')].latitude").value(hasItem(35.172)))
                .andExpect(jsonPath("$.items[?(@.title=='Avec position')].longitude").value(hasItem(-3.862)));
    }

    @Test
    void annonceSansPosition_coordonneesNulles() throws Exception {
        owner = TestUsers.create(jdbc);
        UUID tenant = TestUsers.create(jdbc);
        listing(owner, "Sans position", "NULL");

        mockMvc.perform(get("/listings/search").with(loggedAs(tenant)).param("size", "50"))
                .andExpect(status().isOk())
                // l'annonce est bien dans la page (d'autres tests laissent des annonces : on la cible par son titre)
                .andExpect(jsonPath("$.items[?(@.title=='Sans position')]").isNotEmpty())
                .andExpect(jsonPath("$.items[?(@.title=='Sans position')].latitude").value(hasItem(nullValue())))
                .andExpect(jsonPath("$.items[?(@.title=='Sans position')].longitude").value(hasItem(nullValue())));
    }

    @Test
    void favoris_renvoientLesCoordonneesAussi() throws Exception {
        owner = TestUsers.create(jdbc);
        UUID tenant = TestUsers.create(jdbc);
        listing(owner, "Favori", "ST_SetSRID(ST_MakePoint(-3.861684, 35.172465), 4326)::geography");
        UUID id = jdbc.queryForObject("SELECT id FROM listing WHERE owner_id = ?", UUID.class, owner);
        jdbc.update("INSERT INTO favorite (user_id, listing_id) VALUES (?, ?)", tenant, id);

        mockMvc.perform(get("/favorites").with(loggedAs(tenant)))
                .andExpect(jsonPath("$[?(@.title=='Favori')].latitude").value(hasItem(35.172)))
                .andExpect(jsonPath("$[?(@.title=='Favori')].longitude").value(hasItem(-3.862)));
    }
}
