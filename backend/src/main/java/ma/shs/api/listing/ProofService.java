package ma.shs.api.listing;

import java.io.IOException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import ma.shs.api.common.ApiException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.task.TaskRejectedException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.multipart.MultipartFile;

/**
 * Justificatif de propriété d'une annonce (S3-A2) : dépôt chiffré et lecture du statut.
 * Mêmes règles d'accès que S2-A1 : 403 sur l'annonce d'un autre, 404 si inconnue.
 * La vérification elle-même est asynchrone : {@link ProofVerifier}.
 */
@Service
public class ProofService {

    private static final Logger log = LoggerFactory.getLogger(ProofService.class);

    private final NamedParameterJdbcTemplate jdbc;
    private final OwnerListingService owners;
    private final ProofCrypto crypto;
    private final ProofStorage storage;
    private final ProofVerifier verifier;
    private final TransactionTemplate tx;
    private final int retentionMonths;

    public ProofService(NamedParameterJdbcTemplate jdbc, OwnerListingService owners, ProofCrypto crypto,
                        ProofStorage storage, ProofVerifier verifier, PlatformTransactionManager txManager,
                        @Value("${shs.proof.retention-months:12}") int retentionMonths) {
        this.jdbc = jdbc;
        this.owners = owners;
        this.crypto = crypto;
        this.storage = storage;
        this.verifier = verifier;
        this.tx = new TransactionTemplate(txManager);
        this.retentionMonths = retentionMonths;
    }

    private record Deposit(List<String> previousRefs, Instant submittedAt) {
    }

    /**
     * POST /me/listings/{id}/proof. Répond tout de suite avec PENDING ; le résultat arrive plus tard
     * (l'app interroge GET toutes les 3 secondes). Un nouveau dépôt REMPLACE le précédent (fichier
     * chiffré supprimé) et repart pour la durée de conservation entière (décision 45).
     */
    public ProofStatusDto deposit(UUID ownerId, UUID listingId, String documentType, MultipartFile file) {
        owners.findOwned(ownerId, listingId, false); // 403 / 404 avant tout le reste
        ProofType type = ProofType.parse(documentType);
        if (file == null || file.isEmpty()) {
            throw ApiException.validation("file", "fichier requis");
        }
        byte[] data;
        try {
            data = file.getBytes();
        } catch (IOException e) {
            throw ApiException.validation("file", "fichier illisible");
        }
        ProofFile.inspect(data);
        String hash = ProofFile.sha256Hex(data); // du fichier EN CLAIR

        UUID proofId = UUID.randomUUID();
        String fileRef;
        try {
            fileRef = storage.store(proofId, crypto.encrypt(data));
        } catch (IOException e) {
            throw new ApiException(HttpStatus.INTERNAL_SERVER_ERROR, "SERVER_ERROR",
                    "Stockage des justificatifs indisponible");
        }

        Deposit deposit;
        try {
            deposit = tx.execute(status -> recordDeposit(ownerId, listingId, proofId, type, fileRef, hash));
        } catch (RuntimeException e) {
            storage.delete(fileRef); // pas de fichier orphelin si la base refuse
            throw e;
        }
        deposit.previousRefs().forEach(storage::delete);

        try {
            verifier.verifyAsync(proofId);
        } catch (TaskRejectedException e) {
            // Le justificatif est enregistré en PENDING : la reprise planifiée le traitera.
            log.warn("File de vérification pleine : le justificatif {} sera repris plus tard", proofId);
        }
        return new ProofStatusDto("PENDING", null, deposit.submittedAt(), null);
    }

    private Deposit recordDeposit(UUID ownerId, UUID listingId, UUID proofId, ProofType type, String fileRef,
                           String hash) {
        OwnerListingService.Row row = owners.findOwned(ownerId, listingId, true);
        switch (row.status()) {
            case DRAFT -> throw new ApiException(HttpStatus.CONFLICT, "INVALID_STATE",
                    "Soumettez l'annonce avant de déposer le justificatif");
            // Le propriétaire corrige : l'annonce repasse en contrôle (docs/06).
            case ON_HOLD, SUSPENDED -> owners.changeStatus(listingId, ListingStatus.UNDER_REVIEW);
            // UNDER_REVIEW : premier dépôt. PUBLISHED : reste en ligne jusqu'au résultat.
            default -> {
            }
        }
        List<String> previous = jdbc.queryForList(
                "SELECT file_ref FROM owner_proof WHERE listing_id = :l", Map.of("l", listingId), String.class);
        jdbc.update("DELETE FROM owner_proof WHERE listing_id = :l", Map.of("l", listingId));
        Instant submittedAt = jdbc.queryForObject(
                "INSERT INTO owner_proof (id, listing_id, owner_id, document_type, file_ref, file_hash, "
                        + "retention_until) VALUES (:id, :l, :o, :type, :ref, :hash, "
                        + "now() + make_interval(months => CAST(:months AS integer))) RETURNING submitted_at",
                new MapSqlParameterSource().addValue("id", proofId).addValue("l", listingId)
                        .addValue("o", ownerId).addValue("type", type.name()).addValue("ref", fileRef)
                        .addValue("hash", hash).addValue("months", retentionMonths),
                (rs, i) -> rs.getObject("submitted_at", OffsetDateTime.class).toInstant());
        return new Deposit(previous, submittedAt);
    }

    /** GET /me/listings/{id}/proof : le dernier dépôt ; 404 s'il n'y en a aucun. */
    @Transactional(readOnly = true)
    public ProofStatusDto status(UUID ownerId, UUID listingId) {
        owners.findOwned(ownerId, listingId, false);
        List<ProofStatusDto> rows = jdbc.query(
                "SELECT status, reason, submitted_at, verified_at FROM owner_proof WHERE listing_id = :l "
                        + "ORDER BY submitted_at DESC LIMIT 1",
                Map.of("l", listingId),
                (rs, i) -> {
                    OffsetDateTime verified = rs.getObject("verified_at", OffsetDateTime.class);
                    return new ProofStatusDto(rs.getString("status"), rs.getString("reason"),
                            rs.getObject("submitted_at", OffsetDateTime.class).toInstant(),
                            verified == null ? null : verified.toInstant());
                });
        if (rows.isEmpty()) {
            throw ApiException.notFound("Aucun justificatif déposé pour cette annonce");
        }
        return rows.get(0);
    }
}
