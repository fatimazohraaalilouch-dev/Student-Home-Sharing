package ma.shs.api.messaging;

import java.sql.Array;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import ma.shs.api.common.ApiException;
import ma.shs.api.listing.ListingCardDto;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Échanges locataire-propriétaire, avec contrôle d'accès au niveau du service. */
@Service
public class MessagingService {

    private static final int MAX_PAGE_SIZE = 100;
    private static final int PROVISIONAL_COMPATIBILITY = 80;

    private static final String CONVERSATION_SELECT =
            "SELECT c.id AS conversation_id, COALESCE(c.last_message_at, c.created_at) AS last_message_at, "
                    + "l.id AS listing_id, l.title, l.type, l.price_monthly, l.city, l.status, "
                    + "l.rating_avg, l.review_count, "
                    + "(SELECT p.url FROM listing_photo p WHERE p.listing_id = l.id "
                    + "ORDER BY p.is_cover DESC, p.position LIMIT 1) AS cover_url, "
                    + "(SELECT op.status FROM owner_proof op WHERE op.listing_id = l.id "
                    + "ORDER BY op.submitted_at DESC LIMIT 1) AS proof_status, "
                    + "(SELECT ts.level FROM trust_score ts WHERE ts.listing_id = l.id "
                    + "ORDER BY ts.computed_at DESC LIMIT 1) AS risk_level, "
                    + "(SELECT count(*) FROM message m WHERE m.conversation_id = c.id "
                    + "AND m.sender_id = CASE WHEN c.tenant_id = :userId THEN c.owner_id ELSE c.tenant_id END "
                    + "AND m.read_at IS NULL) AS unread_count "
                    + "FROM conversation c JOIN listing l ON l.id = c.listing_id ";

    private static final RowMapper<ConversationDto> CONVERSATION_MAPPER = (rs, row) -> new ConversationDto(
            rs.getObject("conversation_id", UUID.class),
            new ListingCardDto(
                    rs.getObject("listing_id", UUID.class),
                    rs.getString("title"),
                    rs.getString("type"),
                    rs.getBigDecimal("price_monthly"),
                    rs.getString("city"),
                    null,
                    rs.getString("cover_url"),
                    rs.getString("status"),
                    rs.getString("proof_status"),
                    rs.getString("risk_level"),
                    PROVISIONAL_COMPATIBILITY,
                    0,
                    rs.getBigDecimal("rating_avg"),
                    rs.getInt("review_count"),
                    null,
                    null),
            rs.getObject("last_message_at", OffsetDateTime.class),
            rs.getInt("unread_count"),
            null);

    private static final RowMapper<MessageDto> MESSAGE_MAPPER = (rs, row) -> new MessageDto(
            rs.getObject("id", UUID.class),
            rs.getObject("sender_id", UUID.class),
            rs.getString("content"),
            rs.getObject("sent_at", OffsetDateTime.class),
            rs.getObject("read_at", OffsetDateTime.class),
            readRiskFlags(rs));

    private final NamedParameterJdbcTemplate jdbc;

    public MessagingService(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** POST /listings/{id}/conversations : ouvre ou retrouve la conversation unique. */
    @Transactional
    public ConversationDto open(UUID tenantId, UUID listingId) {
        List<ListingOwner> listings = jdbc.query(
                "SELECT owner_id FROM listing WHERE id = :id AND status = 'PUBLISHED' FOR SHARE",
                Map.of("id", listingId),
                (rs, row) -> new ListingOwner(rs.getObject("owner_id", UUID.class)));
        if (listings.isEmpty()) {
            throw ApiException.notFound("Annonce introuvable");
        }
        UUID ownerId = listings.get(0).ownerId();
        if (ownerId.equals(tenantId)) {
            throw ApiException.forbidden("Vous ne pouvez pas contacter le propriétaire de votre propre annonce");
        }

        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("listingId", listingId)
                .addValue("tenantId", tenantId)
                .addValue("ownerId", ownerId);
        List<UUID> created = jdbc.query(
                "INSERT INTO conversation (listing_id, tenant_id, owner_id) "
                        + "VALUES (:listingId, :tenantId, :ownerId) "
                        + "ON CONFLICT (listing_id, tenant_id) DO NOTHING RETURNING id",
                params,
                (rs, row) -> rs.getObject("id", UUID.class));
        UUID conversationId = created.isEmpty()
                ? jdbc.queryForObject("SELECT id FROM conversation WHERE listing_id = :listingId "
                        + "AND tenant_id = :tenantId", params, UUID.class)
                : created.get(0);
        return getConversation(tenantId, conversationId);
    }

    /** GET /conversations : ne renvoie que les fils auxquels l'utilisateur participe. */
    public List<ConversationDto> list(UUID userId) {
        return jdbc.query(CONVERSATION_SELECT
                        + "WHERE c.tenant_id = :userId OR c.owner_id = :userId "
                        + "ORDER BY COALESCE(c.last_message_at, c.created_at) DESC, c.id DESC",
                Map.of("userId", userId), CONVERSATION_MAPPER);
    }

    public void requireParticipantAccess(UUID userId, UUID conversationId) {
        requireParticipant(userId, conversationId);
    }

    /** GET /conversations/{id}/messages : page stable, du plus récent au plus ancien. */
    public MessagePageDto messages(UUID userId, UUID conversationId, String cursor, int requestedSize) {
        ConversationParticipants participants = requireParticipant(userId, conversationId);
        int pageSize = normalizePageSize(requestedSize);
        Cursor decoded = decodeCursor(cursor);

        StringBuilder sql = new StringBuilder(
                "SELECT m.id, m.sender_id, m.content, m.sent_at, m.read_at, m.risk_flags "
                        + "FROM message m WHERE m.conversation_id = :conversationId ");
        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("conversationId", participants.id())
                .addValue("limit", pageSize + 1);
        if (decoded != null) {
            params.addValue("cursorSentAt", decoded.sentAt());
            if (decoded.messageId() == null) {
                sql.append("AND m.sent_at < :cursorSentAt ");
            } else {
                params.addValue("cursorId", decoded.messageId());
                sql.append("AND (m.sent_at < :cursorSentAt "
                        + "OR (m.sent_at = :cursorSentAt AND m.id < :cursorId)) ");
            }
        }
        sql.append("ORDER BY m.sent_at DESC, m.id DESC LIMIT :limit");

        List<MessageDto> rows = jdbc.query(sql.toString(), params, MESSAGE_MAPPER);
        boolean hasNext = rows.size() > pageSize;
        List<MessageDto> items = hasNext ? List.copyOf(rows.subList(0, pageSize)) : List.copyOf(rows);
        String nextCursor = hasNext ? encodeCursor(items.get(items.size() - 1)) : null;
        return new MessagePageDto(items, nextCursor);
    }

    /** POST /conversations/{id}/messages : l'expéditeur vient toujours de l'authentification. */
    @Transactional
    public MessageDto send(UUID userId, UUID conversationId, SendMessageRequest request) {
        ConversationParticipants participants = requireParticipant(userId, conversationId);
        // Signaux calculés par des règles explicites (jamais par un LLM). Le contenu n'est jamais journalisé.
        String[] flags = MessageRiskAnalyzer.analyze(request.content(), riskContext(participants, userId))
                .stream().map(Enum::name).toArray(String[]::new);
        UUID messageId = jdbc.queryForObject(
                "INSERT INTO message (conversation_id, sender_id, content, risk_flags) "
                        + "VALUES (:conversationId, :senderId, :content, :riskFlags::text[]) RETURNING id",
                new MapSqlParameterSource()
                        .addValue("conversationId", conversationId)
                        .addValue("senderId", userId)
                        .addValue("content", request.content())
                        .addValue("riskFlags", toPgArray(flags)),
                UUID.class);

        jdbc.update("UPDATE conversation SET last_message_at = GREATEST("
                        + "COALESCE(last_message_at, (SELECT sent_at FROM message WHERE id = :messageId)), "
                        + "(SELECT sent_at FROM message WHERE id = :messageId)) WHERE id = :conversationId",
                Map.of("messageId", messageId, "conversationId", conversationId));
        return jdbc.queryForObject("SELECT id, sender_id, content, sent_at, read_at, risk_flags "
                        + "FROM message WHERE id = :id",
                Map.of("id", messageId), MESSAGE_MAPPER);
    }

    /** POST /conversations/{id}/read : ne touche qu'aux messages reçus de l'autre participant. */
    @Transactional
    public void markRead(UUID userId, UUID conversationId) {
        ConversationParticipants participants = requireParticipant(userId, conversationId);
        UUID otherParticipant = participants.tenantId().equals(userId)
                ? participants.ownerId()
                : participants.tenantId();
        jdbc.update("UPDATE message SET read_at = now() WHERE conversation_id = :conversationId "
                        + "AND sender_id = :otherParticipant AND read_at IS NULL",
                Map.of("conversationId", conversationId, "otherParticipant", otherParticipant));
    }

    private ConversationDto getConversation(UUID userId, UUID conversationId) {
        requireParticipant(userId, conversationId);
        List<ConversationDto> rows = jdbc.query(CONVERSATION_SELECT
                        + "WHERE c.id = :conversationId",
                Map.of("userId", userId, "conversationId", conversationId), CONVERSATION_MAPPER);
        if (rows.isEmpty()) {
            throw ApiException.notFound("Conversation introuvable");
        }
        return rows.get(0);
    }

    /** Ce que les règles ont besoin de savoir : prix de l'annonce et réservation acceptée du locataire. */
    private MessageRiskAnalyzer.ListingContext riskContext(ConversationParticipants participants, UUID senderId) {
        return jdbc.queryForObject(
                "SELECT l.price_monthly, "
                        + "EXISTS (SELECT 1 FROM booking b WHERE b.listing_id = l.id AND b.tenant_id = c.tenant_id "
                        + "AND b.status IN ('ACCEPTED', 'COMPLETED')) AS has_booking "
                        + "FROM conversation c JOIN listing l ON l.id = c.listing_id WHERE c.id = :id",
                Map.of("id", participants.id()),
                (rs, row) -> new MessageRiskAnalyzer.ListingContext(
                        rs.getBigDecimal("price_monthly"),
                        rs.getBoolean("has_booking"),
                        participants.ownerId().equals(senderId)));
    }

    /** Littéral PostgreSQL text[] : les valeurs sont des constantes de l'énumération (sans caractère spécial). */
    private static String toPgArray(String[] values) {
        return "{" + String.join(",", values) + "}";
    }

    private ConversationParticipants requireParticipant(UUID userId, UUID conversationId) {
        List<ConversationParticipants> rows = jdbc.query(
                "SELECT id, tenant_id, owner_id FROM conversation WHERE id = :id",
                Map.of("id", conversationId),
                (rs, row) -> new ConversationParticipants(
                        rs.getObject("id", UUID.class),
                        rs.getObject("tenant_id", UUID.class),
                        rs.getObject("owner_id", UUID.class)));
        if (rows.isEmpty()) {
            throw ApiException.notFound("Conversation introuvable");
        }
        ConversationParticipants participants = rows.get(0);
        if (!participants.tenantId().equals(userId) && !participants.ownerId().equals(userId)) {
            throw ApiException.forbidden("Vous ne participez pas à cette conversation");
        }
        return participants;
    }

    private static int normalizePageSize(int requestedSize) {
        if (requestedSize < 1) {
            throw ApiException.validation("size", "La taille doit être supérieure à zéro");
        }
        return Math.min(requestedSize, MAX_PAGE_SIZE);
    }

    private static Cursor decodeCursor(String value) {
        if (value == null) {
            return null;
        }
        if (value.isBlank()) {
            throw ApiException.validation("cursor", "Curseur invalide");
        }
        try {
            String decoded = new String(Base64.getUrlDecoder().decode(value), java.nio.charset.StandardCharsets.UTF_8);
            int separator = decoded.lastIndexOf('|');
            if (separator >= 0) {
                return new Cursor(
                        OffsetDateTime.parse(decoded.substring(0, separator)),
                        UUID.fromString(decoded.substring(separator + 1)));
            }
            // Compatibilité avec les curseurs sent_at de l'ancien guide de l'issue.
            return new Cursor(OffsetDateTime.parse(value), null);
        } catch (RuntimeException e) {
            try {
                return new Cursor(OffsetDateTime.parse(value), null);
            } catch (RuntimeException ignored) {
                throw ApiException.validation("cursor", "Curseur invalide");
            }
        }
    }

    private static String encodeCursor(MessageDto message) {
        String value = message.sentAt() + "|" + message.id();
        return Base64.getUrlEncoder().withoutPadding()
                .encodeToString(value.getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }

    private static List<String> readRiskFlags(ResultSet rs) throws SQLException {
        Array sqlArray = rs.getArray("risk_flags");
        if (sqlArray == null) {
            return List.of();
        }
        try {
            Object[] values = (Object[]) sqlArray.getArray();
            List<String> flags = new ArrayList<>(values.length);
            for (Object value : values) {
                flags.add(String.valueOf(value));
            }
            return List.copyOf(flags);
        } finally {
            sqlArray.free();
        }
    }

    private record ListingOwner(UUID ownerId) {
    }

    private record ConversationParticipants(UUID id, UUID tenantId, UUID ownerId) {
    }

    private record Cursor(OffsetDateTime sentAt, UUID messageId) {
    }
}