package com.cards.modules.games.engine;

import com.cards.modules.games.model.LobbyModels;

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

/**
 * Управляет жизненным циклом лобби игровых сессий: создание и закрытие сессий, вход гостей
 * и авторизованных участников, кик и выход игроков, список активных сессий ведущего.
 * Не более 30 игроков на сессию; лобби живёт 2 часа, затем помечается истёкшим.
 * Вход подтверждается токеном игрока (X-Player-Token), в БД хранится только его SHA-256 хеш.
 */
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
    private final GameService games;
    private final SecureRandom random = new SecureRandom();

    /**
     * Создаёт сервис с доступом к БД, серверным ключом для вывода учётных данных игроков
     * и сервисом игр, публикующим актуальную версию игры при открытии лобби.
     *
     * @param db        шаблон JDBC для операций с сессиями и игроками
     * @param serverKey серверный ключ HMAC для детерминированного вывода токенов игроков
     * @param games     сервис игр для публикации версии мероприятия при открытии лобби
     */
    public LobbyService(JdbcTemplate db, SecretKey serverKey, GameService games) {
        this.db = db;
        this.serverKey = serverKey;
        this.games = games;
    }

    /**
     * Открывает лобби без замены уже существующей активной сессии; см. полный перегруз.
     *
     * @param eventId идентификатор мероприятия
     * @param hostId  идентификатор ведущего-владельца
     * @return срез лобби для ведущего
     */
    @Transactional
    public LobbyModels.HostSession open(UUID eventId, Long hostId) {
        return open(eventId, hostId, false);
    }

    /**
     * Открывает новое лобби для мероприятия ведущего. Сериализует открытие блокировками
     * пользователя и мероприятия, помечает истёкшие лобби как EXPIRED, а при наличии активной
     * сессии возвращает её или закрывает её при replaceExisting (в одной транзакции с созданием).
     * Публикует свежую версию игры и вставляет сессию со статусом LOBBY и уникальным
     * шестизначным кодом входа (до CODE_RETRIES попыток).
     *
     * @param eventId         идентификатор мероприятия
     * @param hostId          идентификатор ведущего-владельца мероприятия
     * @param replaceExisting закрывать ли существующую активную сессию вместо ошибки CONFLICT
     * @return срез лобби ведущему: код, invite-id, пустой список игроков, статус LOBBY
     * @throws LobbyException если мероприятие не найдено, есть активная сессия без replaceExisting или исчерпаны попытки выделения кода
     */
    @Transactional
    public LobbyModels.HostSession open(UUID eventId, Long hostId, boolean replaceExisting) {
        // Serialize opens across all events owned by the same host, including other application instances.
        db.query("SELECT id FROM users WHERE id=? FOR UPDATE", (rs, row) -> rs.getLong(1), hostId);
        // The event lock serializes opening rooms and pins the same version as concurrent publication.
        Long revision = db.query("""
            SELECT revision FROM events WHERE id=? AND owner_id=? FOR UPDATE
            """, (rs, row) -> rs.getLong(1), eventId, hostId)
            .stream().findFirst().orElseThrow(() -> new LobbyException(HttpStatus.NOT_FOUND, "Мероприятие не найдено"));

        Instant now = Instant.now();
        db.update("UPDATE game_sessions SET status='EXPIRED' WHERE status='LOBBY' AND expires_at <= ? AND event_id IN (SELECT id FROM events WHERE owner_id=?)", Timestamp.from(now), hostId);
        var active = db.query("SELECT s.id, s.event_id FROM game_sessions s JOIN events e ON e.id=s.event_id WHERE e.owner_id=? AND s.status IN ('LOBBY','RUNNING') ORDER BY s.created_at DESC FOR UPDATE OF s",
            (rs, row) -> new UUID[] { rs.getObject(1, UUID.class), rs.getObject(2, UUID.class) }, hostId);
        if (!active.isEmpty()) {
            if (active.size() == 1 && active.getFirst()[1].equals(eventId)) {
                Room existing = room("FROM game_sessions s WHERE s.id=?", active.getFirst()[0]).orElseThrow();
                return hostSnapshot(existing, now);
            }
            if (!replaceExisting) throw new LobbyException(HttpStatus.CONFLICT, "У вас уже есть активное лобби. Закройте его перед созданием нового.");
            // Replacement and creation are one transaction, so an invalid new game leaves the old session intact.
            for (var existing : active) db.update("UPDATE game_sessions SET status='CLOSED' WHERE id=?", existing[0]);
        }

        // Validate and snapshot current cards atomically with room creation.
        var published = games.publishFresh(eventId, hostId, revision);

        UUID id = UUID.randomUUID();
        UUID inviteId = UUID.randomUUID();
        Instant expires = now.plus(LOBBY_TTL);
        for (int attempt = 0; attempt < CODE_RETRIES; attempt++) {
            String code = String.format(Locale.ROOT, "%06d", random.nextInt(1_000_000));
            int inserted = db.update("""
                INSERT INTO game_sessions (id, event_id, event_version_id, event_revision, join_code, invite_id,
                                           status, created_at, expires_at)
                VALUES (?, ?, ?, ?, ?, ?, 'LOBBY', ?, ?) ON CONFLICT (join_code) DO NOTHING
                """, id, eventId, published.publishedVersionId(), published.publishedRevision(), code, inviteId, Timestamp.from(now), Timestamp.from(expires));
            if (inserted == 1) {
                // Session overrides begin with the published game settings.
                db.update("UPDATE game_sessions s SET auto_advance_delay=v.auto_advance_delay, auto_advance_seconds=CASE WHEN v.auto_advance_enabled THEN v.auto_advance_delay ELSE NULL END FROM event_version_game_settings v WHERE s.id=? AND v.version_id=?", id, published.publishedVersionId());
                return new LobbyModels.HostSession(id, code, inviteId, List.of(), LobbyModels.Status.LOBBY);
            }
        }
        throw new LobbyException(HttpStatus.SERVICE_UNAVAILABLE, "Не удалось выделить код. Повторите попытку");
    }

    /**
     * Возвращает активные сессии ведущего: запущенные игры и неистёкшие лобби с числом активных игроков.
     *
     * @param hostId идентификатор ведущего-владельца
     * @return список активных сессий, отсортированный по дате создания (сначала новые)
     */
    @Transactional(readOnly = true)
    public List<LobbyModels.ActiveSession> active(Long hostId) {
        return db.query("""
            SELECT s.id, v.title, s.join_code, (SELECT count(*) FROM session_players p WHERE p.session_id=s.id AND p.kicked_at IS NULL AND p.left_at IS NULL) AS player_count
            FROM game_sessions s JOIN events e ON e.id=s.event_id JOIN event_versions v ON v.id=s.event_version_id
            WHERE e.owner_id=? AND (s.status='RUNNING' OR (s.status='LOBBY' AND s.expires_at > now())) ORDER BY s.created_at DESC
            """, (rs, row) -> new LobbyModels.ActiveSession(rs.getObject(1, UUID.class), rs.getString(2), rs.getString(3), rs.getInt(4)), hostId);
    }

    /**
     * Ведущий исключает игрока из лобби; повторный кик не меняет уже выставленную метку.
     * Доступен только владельцу сессии и только пока лобби находится в статусе LOBBY.
     *
     * @param sessionId идентификатор сессии
     * @param playerId  идентификатор исключаемого игрока
     * @param hostId    идентификатор ведущего-владельца
     * @return обновлённый срез лобби для ведущего
     * @throws LobbyException если лобби или игрок не найдены либо лобби уже закрыто
     */
    @Transactional
    public LobbyModels.HostSession kick(UUID sessionId, UUID playerId, Long hostId) {
        Room room = room("FROM game_sessions s JOIN events e ON e.id=s.event_id WHERE s.id=? AND e.owner_id=? FOR UPDATE OF s", sessionId, hostId)
            .orElseThrow(() -> new LobbyException(HttpStatus.NOT_FOUND, "Лобби не найдено"));
        if (room.statusAt(Instant.now()) != LobbyModels.Status.LOBBY) throw new LobbyException(HttpStatus.CONFLICT, "Лобби уже закрыто");
        int updated = db.update("UPDATE session_players SET kicked_at=COALESCE(kicked_at, now()) WHERE session_id=? AND id=?", sessionId, playerId);
        if (updated == 0) throw new LobbyException(HttpStatus.NOT_FOUND, "Игрок не найден");
        return hostSnapshot(room, Instant.now());
    }

    /**
     * Закрывает сессию по решению ведущего: RUNNING и актуальное LOBBY переходят в CLOSED,
     * истёкшее LOBBY помечается EXPIRED. Доступно только владельцу сессии.
     *
     * @param sessionId идентификатор сессии
     * @param hostId    идентификатор ведущего-владельца
     * @return срез лобби для ведущего после закрытия
     * @throws LobbyException если лобби не найдено у указанного ведущего
     */
    @Transactional
    public LobbyModels.HostSession close(UUID sessionId, Long hostId) {
        Room room = room("FROM game_sessions s JOIN events e ON e.id=s.event_id WHERE s.id=? AND e.owner_id=? FOR UPDATE OF s", sessionId, hostId)
            .orElseThrow(() -> new LobbyException(HttpStatus.NOT_FOUND, "Лобби не найдено"));
        if (room.status() == LobbyModels.Status.RUNNING || (room.status() == LobbyModels.Status.LOBBY && room.statusAt(Instant.now()) == LobbyModels.Status.LOBBY)) {
            db.update("UPDATE game_sessions SET status='CLOSED' WHERE id=?", sessionId);
        } else if (room.status() == LobbyModels.Status.LOBBY) {
            db.update("UPDATE game_sessions SET status='EXPIRED' WHERE id=?", sessionId);
        }
        return hostSnapshot(room("FROM game_sessions s WHERE s.id=?", sessionId).orElseThrow(), Instant.now());
    }

    /**
     * Возвращает ведущему текущее состояние лобби со списком активных игроков; доступ только владельцу сессии.
     *
     * @param sessionId идентификатор сессии
     * @param hostId    идентификатор ведущего-владельца
     * @return срез лобби для ведущего
     * @throws LobbyException если лобби не найдено у указанного ведущего
     */
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public LobbyModels.HostSession host(UUID sessionId, Long hostId) {
        Room room = room("FROM game_sessions s JOIN events e ON e.id=s.event_id WHERE s.id=? AND e.owner_id=?", sessionId, hostId)
            .orElseThrow(() -> new LobbyException(HttpStatus.NOT_FOUND, "Лобби не найдено"));
        return hostSnapshot(room, Instant.now());
    }

    /**
     * Вход гостя в лобби по коду (и опциональному invite-id) с выдачей токена X-Player-Token.
     * Идемпотентен по request_id: повтор с теми же именем и секретом возвращает прежний токен,
     * кикнутый игрок отклоняется; лимит 30 мест и выдача места контролируются под блокировкой комнаты.
     *
     * @param request       запрос на вход (код, invite-id, имя, аватар)
     * @param requestId     идентификатор запроса на вход, гарантирует идемпотентность
     * @param requestSecret Base64url-секрет запроса, используемый для вывода токена
     * @return результат входа: срез гостя, идентификатор игрока и токен
     * @throws LobbyException при некорректном секрете или имени, недействительном коде, переполнении лобби или кике игрока
     */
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
        Room room = matchingRoom.filter(match -> match.statusAt(Instant.now()) == LobbyModels.Status.LOBBY || match.status() == LobbyModels.Status.RUNNING)
            .orElseThrow(() -> new LobbyException(HttpStatus.NOT_FOUND, "Код или приглашение недействительны"));

        String token = retryableToken(room.id(), requestId, secret);
        byte[] tokenHash = hash(token);
        Optional<PreviousJoin> previous = db.query("""
            SELECT id, name, token_hash, kicked_at IS NOT NULL OR left_at IS NOT NULL FROM session_players WHERE session_id=? AND join_request_id=?
            """, (rs, row) -> new PreviousJoin(rs.getObject(1, UUID.class), rs.getString(2), rs.getBytes(3), rs.getBoolean(4)), room.id(), requestId)
            .stream().findFirst();
        if (previous.isPresent()) {
            PreviousJoin accepted = previous.get();
            if (accepted.kicked()) throw new LobbyException(HttpStatus.GONE, "Игрок уже покинул лобби или был удалён ведущим");
            if (!accepted.name().equals(name) || !MessageDigest.isEqual(accepted.tokenHash(), tokenHash)) {
                throw new LobbyException(HttpStatus.CONFLICT, "Такой запрос на вход уже обработан с другими данными");
            }
            return joinResult(room, accepted.id(), token);
        }

        if (room.status() != LobbyModels.Status.LOBBY) throw new LobbyException(HttpStatus.NOT_FOUND, "Игра уже началась");

        // Room lock covers capacity, seat assignment and insert. A replay uses its original seat even in a full room.
        Integer seat = db.query("SELECT n FROM generate_series(1, ?) n WHERE NOT EXISTS (SELECT 1 FROM session_players WHERE session_id=? AND seat=n AND kicked_at IS NULL AND left_at IS NULL) ORDER BY n LIMIT 1", (rs, row) -> rs.getInt(1), CAPACITY, room.id()).stream().findFirst().orElse(null);
        if (seat == null) throw new LobbyException(HttpStatus.CONFLICT, "В лобби уже 30 игроков");
        UUID playerId = UUID.randomUUID();
        db.update("""
            INSERT INTO session_players (id, session_id, name, seat, token_hash, join_request_id) VALUES (?, ?, ?, ?, ?, ?)
            """, playerId, room.id(), name, seat, tokenHash, requestId);
        AvatarRegistry.put(playerId, request.avatar());
        return joinResult(room, playerId, token);
    }

    /**
     * Вход авторизованного участника в лобби по коду (и опциональному invite-id) с выдачей X-Player-Token.
     * Имя берётся из профиля и обрезается до 80 кодированных точек; повторный вход того же пользователя
     * перерабатывает его место: активное место обновляется, а кикнутое или вышедшее восстанавливается
     * только пока лобби в статусе LOBBY. Идентификатор запроса не может быть занят другим участником.
     *
     * @param request       запрос на вход от авторизованного пользователя (код, invite-id, аватар)
     * @param requestId     идентификатор запроса на вход, гарантирует идемпотентность
     * @param requestSecret Base64url-секрет запроса, используемый для вывода токена
     * @param userId        идентификатор авторизованного пользователя
     * @return результат входа: срез гостя, идентификатор игрока и токен
     * @throws LobbyException при некорректных данных, недействительном коде, переполнении лобби или занятом запросе
     */
    @Transactional
    public LobbyModels.JoinResult joinAccount(LobbyModels.AccountJoinRequest request, UUID requestId, String requestSecret, Long userId) {
        byte[] secret = joinSecret(requestId, requestSecret);
        String username = db.query("SELECT username FROM users WHERE id=?", (rs, row) -> rs.getString(1), userId)
            .stream().findFirst().orElseThrow(LobbyService::invalidToken);
        // Profile names may be longer than the lobby's 80-code-point display limit.
        String name = username.strip();
        if (name.isBlank() || name.codePoints().anyMatch(Character::isISOControl)) throw new LobbyException(HttpStatus.BAD_REQUEST, "Измените имя профиля: оно содержит недопустимые символы");
        if (name.codePointCount(0, name.length()) > 80) name = name.substring(0, name.offsetByCodePoints(0, 80));
        String avatar = request.avatar();
        Optional<Room> matching = request.inviteId() == null
            ? room("FROM game_sessions s WHERE s.join_code=? FOR UPDATE", request.code())
            : room("FROM game_sessions s WHERE s.join_code=? AND s.invite_id=? FOR UPDATE", request.code(), UUID.fromString(request.inviteId()));
        Room room = matching.filter(match -> match.statusAt(Instant.now()) == LobbyModels.Status.LOBBY || match.status() == LobbyModels.Status.RUNNING)
            .orElseThrow(() -> new LobbyException(HttpStatus.NOT_FOUND, "Код или приглашение недействительны"));
        String token = retryableToken(room.id(), requestId, secret);
        byte[] tokenHash = hash(token);
        // A request identifier can never be claimed by another participant.
        int conflictingReceipt = db.queryForObject("SELECT count(*)::integer FROM session_players WHERE session_id=? AND join_request_id=? AND user_id IS DISTINCT FROM ?", Integer.class, room.id(), requestId, userId);
        if (conflictingReceipt > 0) throw new LobbyException(HttpStatus.CONFLICT, "Такой запрос на вход уже обработан");
        // The room lock serializes reconnects and prevents two seats for one account.
        var previous = db.query("SELECT id, kicked_at IS NOT NULL, left_at IS NOT NULL FROM session_players WHERE session_id=? AND user_id=?",
            (rs, row) -> new Object[]{rs.getObject(1, UUID.class), rs.getBoolean(2), rs.getBoolean(3)}, room.id(), userId).stream().findFirst().orElse(null);
        if (previous != null) {
            boolean inactive = (Boolean) previous[1] || (Boolean) previous[2];
            if (inactive && room.status() != LobbyModels.Status.LOBBY) throw new LobbyException(HttpStatus.GONE, "Повторный вход в начавшуюся игру недоступен");
            if (inactive) {
                Integer seat = availableSeat(room.id());
                if (seat == null) throw new LobbyException(HttpStatus.CONFLICT, "В лобби уже 30 игроков");
                db.update("UPDATE session_players SET name=?, seat=?, token_hash=?, join_request_id=?, kicked_at=NULL, left_at=NULL WHERE id=?", name, seat, tokenHash, requestId, previous[0]);
            } else db.update("UPDATE session_players SET name=?, token_hash=?, join_request_id=? WHERE id=?", name, tokenHash, requestId, previous[0]);
            AvatarRegistry.put((UUID) previous[0], avatar);
            return joinResult(room, (UUID) previous[0], token);
        }
        if (room.status() != LobbyModels.Status.LOBBY) throw new LobbyException(HttpStatus.NOT_FOUND, "Игра уже началась");
        Integer seat = availableSeat(room.id());
        if (seat == null) throw new LobbyException(HttpStatus.CONFLICT, "В лобби уже 30 игроков");
        UUID playerId = UUID.randomUUID();
        db.update("INSERT INTO session_players(id,session_id,name,seat,token_hash,join_request_id,user_id) VALUES (?,?,?,?,?,?,?)", playerId, room.id(), name, seat, tokenHash, requestId, userId);
        AvatarRegistry.put(playerId, avatar);
        return joinResult(room, playerId, token);
    }

    /**
     * Возвращает первый свободный номер места (1..CAPACITY) среди некикнутых и не вышедших игроков.
     *
     * @param sessionId идентификатор сессии
     * @return номер свободного места или null, если лобби заполнено
     */
    private Integer availableSeat(UUID sessionId) {
        return db.query("SELECT n FROM generate_series(1, ?) n WHERE NOT EXISTS (SELECT 1 FROM session_players WHERE session_id=? AND seat=n AND kicked_at IS NULL AND left_at IS NULL) ORDER BY n LIMIT 1", (rs, row) -> rs.getInt(1), CAPACITY, sessionId).stream().findFirst().orElse(null);
    }

    /**
     * Состояние лобби для гостя по его токену: проверяет владение сессией; кикнутый получает
     * статус KICKED без списка игроков, закрытая комната отдаёт только терминальный статус,
     * истёкшее лобби отклоняется.
     *
     * @param sessionId идентификатор сессии
     * @param token     токен игрока (X-Player-Token); в БД хранится только его хеш
     * @return срез гостя со статусом и списком активных игроков
     * @throws LobbyException при некорректном токене, отсутствии членства по токену или истёкшем лобби
     */
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public LobbyModels.GuestSession guest(UUID sessionId, String token) {
        if (decodeToken(token) == null) throw invalidToken();
        byte[] tokenHash = hash(token);
        // Read the room and kick marker together; kicked status still takes precedence over room status.
        record GuestRoom(Room room, boolean kicked) {}
        var membership = db.query("SELECT " + SESSION_COLUMNS + ", p.kicked_at IS NOT NULL AS kicked "
            + "FROM game_sessions s JOIN session_players p ON p.session_id=s.id WHERE s.id=? AND p.token_hash=? AND p.left_at IS NULL",
            (rs, row) -> new GuestRoom(ROOM_MAPPER.mapRow(rs, row), rs.getBoolean("kicked")),
            sessionId, tokenHash).stream().findFirst().orElseThrow(LobbyService::invalidToken);
        if (membership.kicked()) return new LobbyModels.GuestSession(sessionId, List.of(), LobbyModels.Status.KICKED);
        Room room = membership.room();
        LobbyModels.Status status = room.statusAt(Instant.now());
        if (status == LobbyModels.Status.EXPIRED) throw new LobbyException(HttpStatus.GONE, "Приглашение в лобби истекло");
        // A closed room only exposes its terminal status, not the former participant list.
        if (status == LobbyModels.Status.CLOSED) return new LobbyModels.GuestSession(room.id(), List.of(), status);
        return new LobbyModels.GuestSession(room.id(), players(room.id()), status);
    }

    /**
     * Игрок покидает лобби: помечает left_at у своего места по токену. Блокировка сессии
     * сериализует выход с входами, киками и игровыми действиями; повторный выход идемпотентен.
     *
     * @param sessionId идентификатор сессии
     * @param token     токен игрока (X-Player-Token)
     * @throws LobbyException при некорректном токене или отсутствии такого игрока в сессии
     */
    @Transactional
    public void leave(UUID sessionId, String token) {
        if (decodeToken(token) == null) throw invalidToken();
        // The session lock serializes departure with joins, kicks and game actions.
        room("FROM game_sessions s WHERE s.id=? FOR UPDATE", sessionId).orElseThrow(LobbyService::invalidToken);
        int updated = db.update("UPDATE session_players SET left_at=COALESCE(left_at, now()) WHERE session_id=? AND token_hash=? AND kicked_at IS NULL", sessionId, hash(token));
        if (updated == 0) throw invalidToken();
    }

    /**
     * Вспомогательный запрос базовых полей сессии по произвольному FROM/JOIN-выражению.
     *
     * @param fromClause FROM-выражение с блокировками (например, FOR UPDATE)
     * @param args       параметры для подстановки в запрос
     * @return срез комнаты или пустой Optional, если сессия не найдена
     */
    private Optional<Room> room(String fromClause, Object... args) {
        return db.query("SELECT " + SESSION_COLUMNS + " " + fromClause, ROOM_MAPPER, args).stream().findFirst();
    }

    /**
     * Список активных игроков сессии (некикнутые и не вышедшие), упорядоченный по местам.
     *
     * @param sessionId идентификатор сессии
     * @return список игроков с именами и аватарами из реестра
     */
    private List<LobbyModels.Player> players(UUID sessionId) {
        return db.query("SELECT id, name FROM session_players WHERE session_id=? AND kicked_at IS NULL AND left_at IS NULL ORDER BY seat",
            (rs, row) -> { UUID id = rs.getObject(1, UUID.class); return new LobbyModels.Player(id, rs.getString(2), AvatarRegistry.get(id)); }, sessionId);
    }

    /**
     * Собирает срез лобби для ведущего: код, invite-id, активных игроков и актуальный статус.
     *
     * @param room комната лобби
     * @param now  текущее время для вычисления актуального статуса (включая истечение)
     * @return срез лобби ведущему
     */
    private LobbyModels.HostSession hostSnapshot(Room room, Instant now) {
        return new LobbyModels.HostSession(room.id(), room.code(), room.inviteId(), players(room.id()), room.statusAt(now));
    }

    /**
     * Собирает результат входа: текущий срез гостя, идентификатор игрока и выданный токен.
     *
     * @param room     комната лобби
     * @param playerId идентификатор игрока (нового или восстановленного места)
     * @param token    токен игрока для последующих запросов (X-Player-Token)
     * @return результат входа для клиента
     */
    private LobbyModels.JoinResult joinResult(Room room, UUID playerId, String token) {
        return new LobbyModels.JoinResult(new LobbyModels.GuestSession(room.id(), players(room.id()), room.status()), playerId, token);
    }

    /**
     * Детерминированно выводит токен игрока через HMAC-SHA256 от секрета запроса;
     * в БД хранится только хеш, поэтому повторный вход выдаёт тот же токен.
     *
     * @param sessionId идентификатор сессии, привязывающий токен к лобби
     * @param requestId идентификатор запроса на вход
     * @param secret    секрет запроса на вход
     * @return Base64url-токен игрока без паддинга
     * @throws IllegalStateException если HMAC-алгоритм недоступен
     */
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

    /**
     * SHA-256 хеш токена для хранения в БД; открытый токен игроку повторно не возвращается.
     *
     * @param token токен игрока
     * @return 32-байтный хеш
     * @throws IllegalStateException если SHA-256 недоступен
     */
    public static byte[] hash(String token) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(token.getBytes(UTF_8));
        } catch (GeneralSecurityException error) {
            throw new IllegalStateException("SHA-256 is unavailable", error);
        }
    }

    /**
     * Проверяет и декодирует секрет запроса на вход; идентификатор запроса должен быть корректным UUID v4.
     *
     * @param requestId идентификатор запроса на вход
     * @param encoded   Base64url-кодированный секрет запроса
     * @return байты секрета
     * @throws LobbyException если идентификатор или секрет некорректны
     */
    private static byte[] joinSecret(UUID requestId, String encoded) {
        byte[] decoded = decodeToken(encoded);
        if (requestId == null || requestId.version() != 4 || decoded == null) {
            throw new LobbyException(HttpStatus.BAD_REQUEST, "Некорректный идентификатор или секрет запроса на вход");
        }
        return decoded;
    }

    /**
     * Декодирует Base64url-токен длиной 43 символа с проверкой каноничности кодировки.
     *
     * @param encoded кодированный токен
     * @return байты токена или null, если строка не является каноничным токеном
     */
    public static byte[] decodeToken(String encoded) {
        if (encoded == null || encoded.length() != 43) return null;
        try {
            byte[] decoded = TOKEN_DECODER.decode(encoded);
            return TOKEN_ENCODER.encodeToString(decoded).equals(encoded) ? decoded : null;
        } catch (IllegalArgumentException error) {
            return null;
        }
    }

    /**
     * Стандартная ошибка 401 для недействительного или отсутствующего токена игрока.
     *
     * @return исключение лобби для ответа клиенту
     */
    private static LobbyException invalidToken() {
        return new LobbyException(HttpStatus.UNAUTHORIZED, "Подключитесь к лобби заново");
    }

    /**
     * Снимок ранее обработанного запроса на вход: игрок, имя, хеш токена и признак кика.
     *
     * @param id идентификатор игровой сессии
     * @param name отображаемое имя
     * @param tokenHash SHA-256-хеш токена
     * @param kicked признак исключения игрока
     */
    private record PreviousJoin(UUID id, String name, byte[] tokenHash, boolean kicked) {}

    /**
     * Базовый снимок сессии лобби: идентификатор, код входа, invite-id и состояние с временем истечения.
     *
     * @param id идентификатор игровой сессии
     * @param code шестизначный код комнаты
     * @param inviteId идентификатор приглашения
     * @param status статус сущности
     * @param expiresAt момент истечения срока
     */
    private record Room(UUID id, String code, UUID inviteId, LobbyModels.Status status, Instant expiresAt) {
        /**
         * Возвращает статус комнаты с учётом истечения: LOBBY после expires_at считается EXPIRED.
         *
         * @param time момент времени для проверки
         * @return актуальный статус сессии
         */
        LobbyModels.Status statusAt(Instant time) {
            return status == LobbyModels.Status.LOBBY && !time.isBefore(expiresAt) ? LobbyModels.Status.EXPIRED : status;
        }
    }
}
