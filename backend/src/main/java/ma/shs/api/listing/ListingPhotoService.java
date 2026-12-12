package ma.shs.api.listing;

import java.io.IOException;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import ma.shs.api.common.ApiException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

/**
 * Photos d'une annonce (S2-A2). Mêmes règles d'accès que S2-A1 : 403 sur l'annonce d'un autre,
 * 404 si inconnue, 409 INVALID_STATE pendant le contrôle. La première photo est la couverture.
 */
@Service
public class ListingPhotoService {

    static final int MAX_PHOTOS = 10;

    private final NamedParameterJdbcTemplate jdbc;
    private final OwnerListingService owners;
    private final MediaStorage storage;

    public ListingPhotoService(NamedParameterJdbcTemplate jdbc, OwnerListingService owners,
                               MediaStorage storage) {
        this.jdbc = jdbc;
        this.owners = owners;
        this.storage = storage;
    }

    /** POST /me/listings/{id}/photos. */
    @Transactional
    public PhotoDto add(UUID ownerId, UUID listingId, MultipartFile file) {
        OwnerListingService.Row row = owners.findOwned(ownerId, listingId, true);
        requireEditable(row);
        if (file == null || file.isEmpty()) {
            throw ApiException.validation("file", "fichier requis");
        }
        byte[] data;
        try {
            data = file.getBytes();
        } catch (IOException e) {
            throw ApiException.validation("file", "fichier illisible");
        }
        PhotoImage.Result image = PhotoImage.inspect(data);

        int count = count(listingId);
        if (count >= MAX_PHOTOS) {
            throw ApiException.validation("file", MAX_PHOTOS + " photos maximum par annonce");
        }

        UUID photoId = UUID.randomUUID();
        String url;
        try {
            url = storage.store(listingId, photoId, image.extension(), data);
        } catch (IOException e) {
            throw new ApiException(HttpStatus.INTERNAL_SERVER_ERROR, "SERVER_ERROR",
                    "Stockage des photos indisponible");
        }
        try {
            jdbc.update("INSERT INTO listing_photo (id, listing_id, url, position, is_cover, phash) "
                            + "VALUES (:id, :listing, :url, :pos, :cover, :phash)",
                    new MapSqlParameterSource()
                            .addValue("id", photoId).addValue("listing", listingId)
                            .addValue("url", url).addValue("pos", count)
                            .addValue("cover", count == 0).addValue("phash", image.phash()));
            touch(listingId);
        } catch (RuntimeException e) {
            storage.delete(url); // pas de fichier orphelin si la base refuse
            throw e;
        }
        return new PhotoDto(photoId, url, count, count == 0);
    }

    /** DELETE /me/listings/{id}/photos?photoId=... */
    @Transactional
    public void delete(UUID ownerId, UUID listingId, UUID photoId) {
        OwnerListingService.Row row = owners.findOwned(ownerId, listingId, true);
        requireEditable(row);
        List<String> urls = jdbc.queryForList(
                "SELECT url FROM listing_photo WHERE id = :photo AND listing_id = :listing",
                Map.of("photo", photoId, "listing", listingId), String.class);
        if (urls.isEmpty()) {
            throw ApiException.notFound("Photo introuvable");
        }
        if (row.status() == ListingStatus.PUBLISHED && count(listingId) <= 1) {
            throw invalidState("Une annonce publiée doit garder au moins une photo");
        }
        jdbc.update("DELETE FROM listing_photo WHERE id = :photo", Map.of("photo", photoId));
        applyOrder(listingId, orderedIds(listingId)); // recompacte les positions, la suivante devient couverture
        touch(listingId);
        storage.delete(urls.get(0));
    }

    /** PUT /me/listings/{id}/photos/order. */
    @Transactional
    public void reorder(UUID ownerId, UUID listingId, List<UUID> photoIds) {
        OwnerListingService.Row row = owners.findOwned(ownerId, listingId, true);
        requireEditable(row);
        List<UUID> current = orderedIds(listingId);
        if (photoIds == null || photoIds.size() != current.size()
                || new HashSet<>(photoIds).size() != photoIds.size()
                || !new HashSet<>(current).equals(new HashSet<>(photoIds))) {
            throw ApiException.validation("photoIds",
                    "doit contenir exactement les photos de l'annonce, sans doublon");
        }
        applyOrder(listingId, photoIds);
        touch(listingId);
    }

    // ---------- interne ----------

    private static void requireEditable(OwnerListingService.Row row) {
        if (!row.status().isEditableByOwner()) {
            throw invalidState("Cette annonce est en cours de contrôle : modification impossible");
        }
    }

    private int count(UUID listingId) {
        Integer n = jdbc.queryForObject("SELECT count(*) FROM listing_photo WHERE listing_id = :id",
                Map.of("id", listingId), Integer.class);
        return n == null ? 0 : n;
    }

    private List<UUID> orderedIds(UUID listingId) {
        return jdbc.query("SELECT id FROM listing_photo WHERE listing_id = :id ORDER BY position, id",
                Map.of("id", listingId), (rs, i) -> rs.getObject("id", UUID.class));
    }

    /**
     * Applique l'ordre : positions 0..n-1, couverture = la première. On retire d'abord toute
     * couverture, puis on en pose une seule : l'index unique partiel (V10) n'est jamais violé.
     */
    private void applyOrder(UUID listingId, List<UUID> ordered) {
        jdbc.update("UPDATE listing_photo SET is_cover = false WHERE listing_id = :id AND is_cover",
                Map.of("id", listingId));
        for (int i = 0; i < ordered.size(); i++) {
            jdbc.update("UPDATE listing_photo SET position = :pos, is_cover = :cover WHERE id = :id",
                    new MapSqlParameterSource().addValue("pos", i).addValue("cover", i == 0)
                            .addValue("id", ordered.get(i)));
        }
    }

    private void touch(UUID listingId) {
        jdbc.update("UPDATE listing SET updated_at = now() WHERE id = :id", Map.of("id", listingId));
    }

    private static ApiException invalidState(String message) {
        return new ApiException(HttpStatus.CONFLICT, "INVALID_STATE", message);
    }
}