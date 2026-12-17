package ma.shs.api.listing;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import ma.shs.api.common.ApiException;
import ma.shs.api.listing.IntelligenceClient.ProofVerifyRequest;
import ma.shs.api.listing.IntelligenceClient.ProofVerifyResponse;
import ma.shs.api.listing.IntelligenceClient.TrustResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.scheduling.annotation.Async;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.client.RestClientException;

/**
 * Vérification asynchrone d'un justificatif (S3-A2, docs/11) : déchiffre EN MÉMOIRE, appelle
 * /internal/proof/verify puis /internal/trust, enregistre le résultat et applique la règle de statut
 * de l'annonce ({@link ProofRules}).
 *
 * Si le service intelligence est indisponible, le justificatif reste PENDING, l'incident est
 * journalisé et la vérification est retentée (quelques essais, puis une reprise planifiée toutes les
 * minutes pendant 24 h). L'annonce n'est JAMAIS publiée sans résultat.
 *
 * Aucun nom, adresse ni texte extrait n'est écrit dans les logs : seulement l'identifiant du dépôt.
 */
@Component
public class ProofVerifier {

    private static final Logger log = LoggerFactory.getLogger(ProofVerifier.class);
    private static final Set<String> RESULTS = Set.of("VERIFIED", "TO_COMPLETE", "INCONSISTENT");
    private static final Set<String> LEVELS = Set.of("LOW", "MEDIUM", "HIGH");

    private final NamedParameterJdbcTemplate jdbc;
    private final OwnerListingService owners;
    private final ProofCrypto crypto;
    private final ProofStorage storage;
    private final IntelligenceClient intelligence;
    private final ObjectMapper json;
    private final TransactionTemplate tx;
    private final int maxAttempts;
    private final long retryDelayMs;

    public ProofVerifier(NamedParameterJdbcTemplate jdbc, OwnerListingService owners, ProofCrypto crypto,
                         ProofStorage storage, IntelligenceClient intelligence, ObjectMapper json,
                         PlatformTransactionManager txManager,
                         @Value("${shs.proof.max-attempts:3}") int maxAttempts,
                         @Value("${shs.proof.retry-delay-ms:5000}") long retryDelayMs) {
        this.jdbc = jdbc;
        this.owners = owners;
        this.crypto = crypto;
        this.storage = storage;
        this.intelligence = intelligence;
        this.json = json;
        this.tx = new TransactionTemplate(txManager);
        this.maxAttempts = maxAttempts;
        this.retryDelayMs = retryDelayMs;
    }

    private record Pending(UUID id, UUID listingId, UUID ownerId, String documentType, String fileRef,
                           String fileHash, String ownerName, String listingAddress) {
    }

    private record Verdict(ProofVerifyResponse proof, TrustResponse trust) {
    }

    /** Lancée après le COMMIT du dépôt (sinon la ligne n'existerait pas encore pour ce thread). */
    @Async
    public void verifyAsync(UUID proofId) {
        for (int attempt = 1; attempt <= maxAttempts; attempt++) {
            if (verify(proofId)) {
                return;
            }
            if (attempt < maxAttempts) {
                try {
                    Thread.sleep(retryDelayMs * attempt);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    return;
                }
            }
        }
        log.warn("Justificatif {} : toujours PENDING après {} essais, reprise planifiée", proofId, maxAttempts);
    }

    /** Reprise des justificatifs restés PENDING (service intelligence tombé, redémarrage...). */
    @Scheduled(fixedDelayString = "${shs.proof.sweep-delay-ms:60000}",
            initialDelayString = "${shs.proof.sweep-delay-ms:60000}")
    public void retryPending() {
        try {
            List<UUID> ids = jdbc.queryForList(
                    "SELECT id FROM owner_proof WHERE status = 'PENDING' "
                            + "AND submitted_at < now() - interval '2 minutes' "
                            + "AND submitted_at > now() - interval '24 hours' ORDER BY submitted_at LIMIT 5",
                    Map.of(), UUID.class);
            for (UUID id : ids) {
                verify(id);
            }
        } catch (RuntimeException e) {
            log.error("Reprise des justificatifs en attente impossible ({})", e.getClass().getSimpleName());
        }
    }

    /**
     * Une vérification complète. Renvoie true si c'est terminé (résultat enregistré, ou rien à faire
     * parce que le dépôt a été remplacé), false s'il faut réessayer.
     */
    boolean verify(UUID proofId) {
        List<Pending> rows = load(proofId);
        if (rows.isEmpty()) {
            return true; // remplacé par un nouveau dépôt, supprimé, ou déjà traité
        }
        Pending p = rows.get(0);

        byte[] plain;
        try {
            plain = crypto.decrypt(storage.read(p.fileRef()));
        } catch (IOException | RuntimeException e) {
            log.error("Justificatif {} : fichier chiffré illisible ({})", proofId, e.getClass().getSimpleName());
            return false;
        }

        Verdict verdict = ask(p, plain);
        if (verdict == null) {
            return false;
        }
        try {
            tx.executeWithoutResult(status -> apply(p, verdict));
        } catch (ApiException e) {
            log.info("Justificatif {} : annonce introuvable ou transition refusée ({})", proofId, e.code());
        } catch (RuntimeException e) {
            // Pas de message complet : une erreur SQL peut citer des valeurs de la ligne.
            log.error("Justificatif {} : résultat non enregistré ({})", proofId, e.getClass().getSimpleName());
            return false;
        }
        return true;
    }

    /** Les deux appels au service intelligence ; null si indisponible ou réponse inattendue. */
    private Verdict ask(Pending p, byte[] plain) {
        try {
            ProofVerifyResponse proof = intelligence.verifyProof(new ProofVerifyRequest(
                    p.documentType(), p.fileHash(), Base64.getEncoder().encodeToString(plain),
                    p.ownerName(), p.listingAddress()));
            TrustResponse trust = intelligence.trust(p.listingId());
            if (proof == null || !RESULTS.contains(proof.status())
                    || trust == null || !LEVELS.contains(trust.level())) {
                log.warn("Justificatif {} : réponse inattendue du service intelligence, il reste PENDING", p.id());
                return null;
            }
            return new Verdict(proof, trust);
        } catch (RestClientException e) {
            log.warn("Justificatif {} : service intelligence indisponible ({}), il reste PENDING",
                    p.id(), e.getClass().getSimpleName());
            return null;
        }
    }

    private void apply(Pending p, Verdict v) {
        // Verrou de l'annonce d'abord, comme au dépôt : les deux transactions prennent leurs verrous
        // dans le même ordre, donc pas d'interblocage.
        OwnerListingService.Row row = owners.findOwned(p.ownerId(), p.listingId(), true);
        ProofVerifyResponse proof = v.proof();
        int updated = jdbc.update(
                "UPDATE owner_proof SET status = :status, reason = :reason, extracted_name = :name, "
                        + "extracted_address = :address, consistency_score = :score, "
                        + "verified_at = CASE WHEN :verified THEN now() ELSE NULL END "
                        + "WHERE id = :id AND status = 'PENDING'",
                new MapSqlParameterSource().addValue("status", proof.status())
                        .addValue("reason", proof.reason()).addValue("name", proof.extractedName())
                        .addValue("address", proof.extractedAddress()).addValue("score", proof.consistencyScore())
                        .addValue("verified", "VERIFIED".equals(proof.status())).addValue("id", p.id()));
        if (updated == 0) {
            return; // un nouveau dépôt a remplacé celui-ci pendant l'appel au service
        }
        jdbc.update("INSERT INTO trust_score (listing_id, risk_score, level, reasons) "
                        + "VALUES (:l, :score, :level, CAST(:reasons AS jsonb))",
                new MapSqlParameterSource().addValue("l", p.listingId())
                        .addValue("score", Math.max(0, Math.min(100, v.trust().riskScore())))
                        .addValue("level", v.trust().level()).addValue("reasons", reasonsJson(v.trust())));

        ListingStatus next = ProofRules.nextListingStatus(row.status(), proof.status(), v.trust().level());
        if (next != null) {
            owners.changeStatus(p.listingId(), next);
        }
    }

    private String reasonsJson(TrustResponse trust) {
        try {
            return json.writeValueAsString(trust.reasons() == null ? List.of() : trust.reasons());
        } catch (JsonProcessingException e) {
            return "[]";
        }
    }

    private List<Pending> load(UUID proofId) {
        return jdbc.query(
                "SELECT op.id, op.listing_id, op.owner_id, op.document_type, op.file_ref, op.file_hash, "
                        + "u.full_name, l.address_text, l.city FROM owner_proof op "
                        + "JOIN listing l ON l.id = op.listing_id JOIN app_user u ON u.id = op.owner_id "
                        + "WHERE op.id = :id AND op.status = 'PENDING'",
                Map.of("id", proofId),
                (rs, i) -> new Pending(rs.getObject("id", UUID.class), rs.getObject("listing_id", UUID.class),
                        rs.getObject("owner_id", UUID.class), rs.getString("document_type"),
                        rs.getString("file_ref"), rs.getString("file_hash"), rs.getString("full_name"),
                        address(rs.getString("address_text"), rs.getString("city"))));
    }

    private static String address(String text, String city) {
        boolean noText = text == null || text.isBlank();
        boolean noCity = city == null || city.isBlank();
        if (noText) {
            return noCity ? "" : city.trim();
        }
        return noCity ? text.trim() : text.trim() + ", " + city.trim();
    }
}
