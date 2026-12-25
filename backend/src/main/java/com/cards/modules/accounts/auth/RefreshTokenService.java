package com.cards.modules.accounts.auth;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.UUID;
import java.util.function.Supplier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.JdbcTransactionManager;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Opaque refresh tokens are stored only as SHA-256 hashes. Every refresh rotates the token inside
 * one login family; presenting an already used or revoked token revokes the whole family.
 */
@Service
public class RefreshTokenService {
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final Base64.Encoder ENCODER = Base64.getUrlEncoder().withoutPadding();

    private final JdbcTemplate db;
    private final Duration ttl;
    private final TransactionTemplate writeTx;

    /**
     * Создаёт сервис refresh-токенов с транзакционным шаблоном.
     *
     * @param db  шаблон JDBC для чтения и записи таблицы refresh_tokens
     * @param ttl срок жизни refresh-токена из app.jwt.refresh-token-ttl (по умолчанию P30D)
     */
    public RefreshTokenService(JdbcTemplate db, @Value("${app.jwt.refresh-token-ttl:P30D}") Duration ttl) {
        this.db = db;
        this.ttl = ttl;
        var dataSource = db.getDataSource();
        this.writeTx = dataSource == null ? null : new TransactionTemplate(new JdbcTransactionManager(dataSource));
    }

    /**
     * Результат ротации: пользователь, семейство входа и новый refresh-токен.
     *
     * @param userId идентификатор пользователя
     * @param familyId идентификатор семейства refresh-токенов
     * @param refreshToken значение refresh-токена
     */
    public record Rotation(Long userId, UUID familyId, String refreshToken) {}

    /**
     * Строка таблицы refresh_tokens, прочитанная под блокировкой.
     *
     * @param id идентификатор записи токена
     * @param userId идентификатор владельца
     * @param familyId идентификатор семейства входа
     * @param expiresAt момент истечения срока
     * @param revokedAt момент отзыва или null
     * @param replacedBy идентификатор заменившей записи или null
     */
    private record Stored(UUID id, Long userId, UUID familyId, Instant expiresAt, Instant revokedAt, UUID replacedBy) {}

    /**
     * Выпускает refresh-токен и начинает новое семейство (familyId) для входа.
     * В БД попадает только SHA-256-хеш; наружу возвращается исходный токен.
     *
     * @param userId идентификатор пользователя
     * @return свежий opaque refresh-токен
     */
    public String issue(Long userId) {
        return inTx(() -> insert(userId, UUID.randomUUID()));
    }

    /** Returns the rotated token or throws when the presented token is no longer valid.
     *
     * @param rawToken refresh-токен, предъявленный клиентом
     * @return пользователь, семейство и новый refresh-токен
     * @throws InvalidRefreshTokenException если токен неизвестен, истёк, отозван или повторно использован
     */
    public Rotation rotate(String rawToken) {
        Rotation result = inTx(() -> doRotate(rawToken));
        if (result == null) throw new InvalidRefreshTokenException();
        return result;
    }

    /** Revokes the login chain the token belongs to; safe to call with an unknown or empty token.
     *
     * @param rawToken refresh-токен, семейство которого нужно отозвать; null/пустая строка — no-op
     */
    public void revokeFamily(String rawToken) {
        if (rawToken == null || rawToken.isBlank()) return;
        inTx(() -> {
            var family = db.query("SELECT user_id, family_id FROM refresh_tokens WHERE token_hash=?",
                (rs, row) -> new Object[]{rs.getLong(1), rs.getObject(2, UUID.class)}, hash(rawToken)).stream().findFirst().orElse(null);
            if (family != null) revokeFamilyRows((Long) family[0], (UUID) family[1]);
            return null;
        });
    }

    /** Used after credential changes: all devices must obtain a fresh session.
     *
     * @param userId пользователь, у которого отзываются все активные refresh-токены
     */
    public void revokeAllForUser(Long userId) {
        inTx(() -> {
            db.update("UPDATE refresh_tokens SET revoked_at=clock_timestamp() WHERE user_id=? AND revoked_at IS NULL", userId);
            return null;
        });
    }

    /**
     * Ротирует токен внутри транзакции SELECT ... FOR UPDATE.
     * Повторное использование уже заменённого/отозванного токена считается утечкой:
     * отзывается всё семейство, возвращается null.
     *
     * @param rawToken исходный refresh-токен
     * @return результат ротации или null, если токен недействителен
     */
    private Rotation doRotate(String rawToken) {
        if (rawToken == null || rawToken.isBlank()) return null;
        var stored = db.query("""
            SELECT id, user_id, family_id, expires_at, revoked_at, replaced_by
            FROM refresh_tokens WHERE token_hash=? FOR UPDATE
            """, (rs, row) -> new Stored(
                rs.getObject(1, UUID.class), rs.getLong(2), rs.getObject(3, UUID.class),
                rs.getTimestamp(4).toInstant(), rs.getTimestamp(5) == null ? null : rs.getTimestamp(5).toInstant(),
                rs.getObject(6, UUID.class)), hash(rawToken)).stream().findFirst().orElse(null);
        if (stored == null) return null;
        Instant now = Instant.now();
        if (stored.revokedAt() != null || stored.replacedBy() != null) {
            // Reuse of an already rotated token: the token likely leaked, revoke the whole family.
            revokeFamilyRows(stored.userId(), stored.familyId());
            return null;
        }
        if (!stored.expiresAt().isAfter(now)) {
            db.update("UPDATE refresh_tokens SET revoked_at=clock_timestamp() WHERE id=?", stored.id());
            return null;
        }
        UUID newId = UUID.randomUUID();
        String newToken = generate();
        db.update("INSERT INTO refresh_tokens(id, user_id, token_hash, family_id, expires_at) VALUES (?,?,?,?,?)",
            newId, stored.userId(), hash(newToken), stored.familyId(), Timestamp.from(now.plus(ttl)));
        db.update("UPDATE refresh_tokens SET revoked_at=clock_timestamp(), replaced_by=? WHERE id=?", newId, stored.id());
        return new Rotation(stored.userId(), stored.familyId(), newToken);
    }

    /**
     * Вставляет хеш нового токена в БД.
     *
     * @param userId   пользователь-владелец токена
     * @param familyId идентификатор семейства входа
     * @return исходный токен для отправки клиенту
     */
    private String insert(Long userId, UUID familyId) {
        Instant now = Instant.now();
        UUID id = UUID.randomUUID();
        String token = generate();
        db.update("INSERT INTO refresh_tokens(id, user_id, token_hash, family_id, created_at, expires_at) VALUES (?,?,?,?,?,?)",
            id, userId, hash(token), familyId, Timestamp.from(now), Timestamp.from(now.plus(ttl)));
        return token;
    }

    /**
     * Отзывает все активные токены одного семейства (один вход на одном устройстве).
     *
     * @param userId   пользователь-владелец токенов
     * @param familyId семейство входа
     */
    private void revokeFamilyRows(Long userId, UUID familyId) {
        db.update("UPDATE refresh_tokens SET revoked_at=clock_timestamp() WHERE user_id=? AND family_id=? AND revoked_at IS NULL", userId, familyId);
    }

    /** Removes long-expired tokens; revocation history is kept briefly for reuse diagnostics. */
    @Scheduled(fixedDelayString = "PT6H", initialDelayString = "PT1M")
    public void purgeExpired() {
        try {
            db.update("DELETE FROM refresh_tokens WHERE expires_at < clock_timestamp() - interval '1 day' OR revoked_at < clock_timestamp() - interval '30 days'");
        } catch (RuntimeException ignored) {
            // Maintenance must never prevent startup or refresh operations.
        }
    }

    /**
     * Генерирует 32 криптографически стойких случайных байта
     * в base64url без выравнивания — готовый opaque-токен.
     *
     * @return новый refresh-токен
     */
    private static String generate() {
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        return ENCODER.encodeToString(bytes);
    }

    /**
     * Считает SHA-256-хеш токена; в БД никогда не попадает исходный токен.
     *
     * @param token токен в открытом виде
     * @return 32-байтовый хеш для поиска в refresh_tokens.token_hash
     * @throws IllegalStateException если алгоритм SHA-256 недоступен
     */
    private static byte[] hash(String token) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8));
        } catch (NoSuchAlgorithmException failure) {
            throw new IllegalStateException(failure);
        }
    }

    /**
     * Выполняет действие в транзакции записи; если транзакционный менеджер
     * недоступен (нет DataSource), выполняет его без транзакции.
     *
     * @param action действие над БД
     * @return результат действия
     * @param <T> тип результата операции
     */
    private <T> T inTx(Supplier<T> action) {
        return writeTx == null ? action.get() : writeTx.execute(status -> action.get());
    }
}
