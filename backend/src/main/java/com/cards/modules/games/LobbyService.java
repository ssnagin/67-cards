package com.cards.modules.games;

import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import javax.crypto.Mac;
import javax.crypto.SecretKey;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import static java.nio.charset.StandardCharsets.UTF_8;

@Service
public class LobbyService {
    private static final Duration LOBBY_TTL = Duration.ofHours(2);
    private static final int CAPACITY = 30;
    private static final int CODE_RETRIES = 32;
    private static final String SESSION_COLUMNS = "s.id, s.join_code, s.invite_id, s.status, s.expires_at";
    private static final Base64.Encoder TOKEN_ENCODER = Base64.getUrlEncoder().withoutPadding();
    private static final Base64.Decoder TOKEN_DECODER = Base64.getUrlDecoder();
    private static final RowMapper<Room> ROOM_MAPPER = (rs, row) -> new Room(
        rs.getObject("id", UUID.class), rs.getString("join_code"), rs.getObject("invite_id", UUID.class),
        LobbyModels.Status.valueOf(rs.getString("status")), rs.getTimestamp("expires_at").toInstant());

    private final JdbcTemplate db;
    private final SecretKey serverKey;
    private final SecureRandom random = new SecureRandom();

    public LobbyService(JdbcTemplate db, SecretKey serverKey) {
        this.db = db;
        this.serverKey = serverKey;
    }

    @Transactional
    public LobbyModels.HostSession open(UUID eventId, Long hostId) {
        // Serialize opens across all events owned by the same host, including other application instances.
        db.query("SELECT id FROM users WHERE id=? FOR UPDATE", (rs, row) -> rs.getLong(1), hostId);
        // The event lock serializes opening rooms and pins the same version as concurrent publication.
        PublishedVersion version = db.query("""
            SELECT published_version_id, published_revision FROM events WHERE id=? AND owner_id=? FOR UPDATE
            """, (rs, row) -> new PublishedVersion(rs.getObject(1, UUID.class), rs.getLong(2)), eventId, hostId)
            .stream().findFirst().orElseThrow(() -> new LobbyException(HttpStatus.NOT_FOUND, "Мероприятие не найдено"));
        if (version.id() == null) {
            throw new LobbyException(HttpStatus.CONFLICT, "Сначала опубликуйте мероприятие");
        }

        Instant now = Instant.now();
        db.update("UPDATE game_sessions SET status='EXPIRED' WHERE status='LOBBY' AND expires_at <= ? AND event_id IN (SELECT id FROM events WHERE owner_id=?)", Timestamp.from(now), hostId);
        var active = db.query("SELECT s.id, s.event_id FROM game_sessions s JOIN events e ON e.id=s.event_id WHERE e.owner_id=? AND s.status='LOBBY' ORDER BY s.created_at DESC FOR UPDATE OF s",
            (rs, row) -> new UUID[] { rs.getObject(1, UUID.class), rs.getObject(2, UUID.class) }, hostId);
        if (!active.isEmpty()) {
            if (active.size() == 1 && active.getFirst()[1].equals(eventId)) {
                Room existing = room("FROM game_sessions s WHERE s.id=?", active.getFirst()[0]).orElseThrow();
                return hostSnapshot(existing, now);
            }
            throw new LobbyException(HttpStatus.CONFLICT, "У вас уже есть активное лобби. Закройте его перед созданием нового.");
        }

        UUID id = UUID.randomUUID();
        UUID inviteId = UUID.randomUUID();
        Instant expires = now.plus(LOBBY_TTL);
        for (int attempt = 0; attempt < CODE_RETRIES; attempt++) {
            String code = String.format(Locale.ROOT, "%06d", random.nextInt(1_000_000));
            int inserted = db.update("""
                INSERT INTO game_sessions (id, event_id, event_version_id, event_revision, join_code, invite_id,
                                           status, created_at, expires_at)
                VALUES (?, ?, ?, ?, ?, ?, 'LOBBY', ?, ?) ON CONFLICT (join_code) DO NOTHING
                """, id, eventId, version.id(), version.revision(), code, inviteId, Timestamp.from(now), Timestamp.from(expires));
            if (inserted == 1) return new LobbyModels.HostSession(id, code, inviteId, List.of(), LobbyModels.Status.LOBBY);
        }
        throw new LobbyException(HttpStatus.SERVICE_UNAVAILABLE, "Не удалось выделить код. Повторите попытку");
    }

    @Transactional(readOnly = true)
    public List<LobbyModels.ActiveSession> active(Long hostId) {
        return db.query("""
            SELECT s.id, v.title, s.join_code, (SELECT count(*) FROM session_players p WHERE p.session_id=s.id) AS player_count
            FROM game_sessions s JOIN events e ON e.id=s.event_id JOIN event_versions v ON v.id=s.event_version_id
            WHERE e.owner_id=? AND s.status='LOBBY' AND s.expires_at > now() ORDER BY s.created_at DESC
            """, (rs, row) -> new LobbyModels.ActiveSession(rs.getObject(1, UUID.class), rs.getString(2), rs.getString(3), rs.getInt(4)), hostId);
    }

    @Transactional
    public LobbyModels.HostSession close(UUID sessionId, Long hostId) {
        Room room = room("FROM game_sessions s JOIN events e ON e.id=s.event_id WHERE s.id=? AND e.owner_id=? FOR UPDATE OF s", sessionId, hostId)
            .orElseThrow(() -> new LobbyException(HttpStatus.NOT_FOUND, "Лобби не найдено"));
        if (room.status() == LobbyModels.Status.LOBBY && room.statusAt(Instant.now()) == LobbyModels.Status.LOBBY) {
            db.update("UPDATE game_sessions SET status='CLOSED' WHERE id=?", sessionId);
        } else if (room.status() == LobbyModels.Status.LOBBY) {
            db.update("UPDATE game_sessions SET status='EXPIRED' WHERE id=?", sessionId);
        }
        return hostSnapshot(room("FROM game_sessions s WHERE s.id=?", sessionId).orElseThrow(), Instant.now());
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public LobbyModels.HostSession host(UUID sessionId, Long hostId) {
        Room room = room("FROM game_sessions s JOIN events e ON e.id=s.event_id WHERE s.id=? AND e.owner_id=?", sessionId, hostId)
            .orElseThrow(() -> new LobbyException(HttpStatus.NOT_FOUND, "Лобби не найдено"));
        return hostSnapshot(room, Instant.now());
    }

    @Transactional
    public LobbyModels.JoinResult join(LobbyModels.JoinRequest request, UUID requestId, String requestSecret) {
        byte[] secret = joinSecret(requestId, requestSecret);
        String name = request.name().strip();
        if (name.isBlank() || name.codePoints().anyMatch(Character::isISOControl)) {
            throw new LobbyException(HttpStatus.BAD_REQUEST, "Введите игровое имя без управляющих символов");
        }

        Optional<Room> matchingRoom = request.inviteId() == null
            ? room("FROM game_sessions s WHERE s.join_code=? FOR UPDATE", request.code())
            : room("FROM game_sessions s WHERE s.join_code=? AND s.invite_id=? FOR UPDATE", request.code(), UUID.fromString(request.inviteId()));
        Room room = matchingRoom.filter(match -> match.statusAt(Instant.now()) == LobbyModels.Status.LOBBY)
            .orElseThrow(() -> new LobbyException(HttpStatus.NOT_FOUND, "Код или приглашение недействительны"));

        String token = retryableToken(room.id(), requestId, secret);
        byte[] tokenHash = hash(token);
        Optional<PreviousJoin> previous = db.query("""
            SELECT id, name, token_hash FROM session_players WHERE session_id=? AND join_request_id=?
            """, (rs, row) -> new PreviousJoin(rs.getObject(1, UUID.class), rs.getString(2), rs.getBytes(3)), room.id(), requestId)
            .stream().findFirst();
        if (previous.isPresent()) {
            PreviousJoin accepted = previous.get();
            if (!accepted.name().equals(name) || !MessageDigest.isEqual(accepted.tokenHash(), tokenHash)) {
                throw new LobbyException(HttpStatus.CONFLICT, "Такой запрос на вход уже обработан с другими данными");
            }
            return joinResult(room.id(), accepted.id(), token);
        }

        // Room lock covers capacity, seat assignment and insert. A replay uses its original seat even in a full room.
        Integer players = db.queryForObject("SELECT count(*)::integer FROM session_players WHERE session_id=?", Integer.class, room.id());
        if (players >= CAPACITY) throw new LobbyException(HttpStatus.CONFLICT, "В лобби уже 30 игроков");
        UUID playerId = UUID.randomUUID();
        db.update("""
            INSERT INTO session_players (id, session_id, name, seat, token_hash, join_request_id) VALUES (?, ?, ?, ?, ?, ?)
            """, playerId, room.id(), name, players + 1, tokenHash, requestId);
        return joinResult(room.id(), playerId, token);
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public LobbyModels.GuestSession guest(UUID sessionId, String token) {
        if (decodeToken(token) == null) throw invalidToken();
        Room room = room("""
            FROM game_sessions s JOIN session_players p ON p.session_id=s.id WHERE s.id=? AND p.token_hash=?
            """, sessionId, hash(token)).orElseThrow(LobbyService::invalidToken);
        LobbyModels.Status status = room.statusAt(Instant.now());
        if (status == LobbyModels.Status.EXPIRED) throw new LobbyException(HttpStatus.GONE, "Приглашение в лобби истекло");
        // A closed room only exposes its terminal status, not the former participant list.
        if (status == LobbyModels.Status.CLOSED) return new LobbyModels.GuestSession(room.id(), List.of(), status);
        return new LobbyModels.GuestSession(room.id(), players(room.id()), status);
    }

    private Optional<Room> room(String fromClause, Object... args) {
        return db.query("SELECT " + SESSION_COLUMNS + " " + fromClause, ROOM_MAPPER, args).stream().findFirst();
    }

    private List<LobbyModels.Player> players(UUID sessionId) {
        return db.query("SELECT id, name FROM session_players WHERE session_id=? ORDER BY seat",
            (rs, row) -> new LobbyModels.Player(rs.getObject(1, UUID.class), rs.getString(2)), sessionId);
    }

    private LobbyModels.HostSession hostSnapshot(Room room, Instant now) {
        return new LobbyModels.HostSession(room.id(), room.code(), room.inviteId(), players(room.id()), room.statusAt(now));
    }

    private LobbyModels.JoinResult joinResult(UUID sessionId, UUID playerId, String token) {
        return new LobbyModels.JoinResult(new LobbyModels.GuestSession(sessionId, players(sessionId), LobbyModels.Status.LOBBY), playerId, token);
    }

    private String retryableToken(UUID sessionId, UUID requestId, byte[] secret) {
        // Derive the same credential on retry while storing only its hash. The prefix separates it from JWT signing.
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(serverKey);
            mac.update(("67cards:lobby-player:v1:" + sessionId + ":" + requestId + ":").getBytes(UTF_8));
            return TOKEN_ENCODER.encodeToString(mac.doFinal(secret));
        } catch (GeneralSecurityException error) {
            throw new IllegalStateException("Cannot derive lobby player credential", error);
        }
    }

    private static byte[] hash(String token) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(token.getBytes(UTF_8));
        } catch (GeneralSecurityException error) {
            throw new IllegalStateException("SHA-256 is unavailable", error);
        }
    }

    private static byte[] joinSecret(UUID requestId, String encoded) {
        byte[] decoded = decodeToken(encoded);
        if (requestId == null || requestId.version() != 4 || decoded == null) {
            throw new LobbyException(HttpStatus.BAD_REQUEST, "Некорректный идентификатор или секрет запроса на вход");
        }
        return decoded;
    }

    private static byte[] decodeToken(String encoded) {
        if (encoded == null || encoded.length() != 43) return null;
        try {
            byte[] decoded = TOKEN_DECODER.decode(encoded);
            return TOKEN_ENCODER.encodeToString(decoded).equals(encoded) ? decoded : null;
        } catch (IllegalArgumentException error) {
            return null;
        }
    }

    private static LobbyException invalidToken() {
        return new LobbyException(HttpStatus.UNAUTHORIZED, "Подключитесь к лобби заново");
    }

    private record PublishedVersion(UUID id, long revision) {}

    private record PreviousJoin(UUID id, String name, byte[] tokenHash) {}

    private record Room(UUID id, String code, UUID inviteId, LobbyModels.Status status, Instant expiresAt) {
        LobbyModels.Status statusAt(Instant time) {
            return status == LobbyModels.Status.LOBBY && !time.isBefore(expiresAt) ? LobbyModels.Status.EXPIRED : status;
        }
    }
}
