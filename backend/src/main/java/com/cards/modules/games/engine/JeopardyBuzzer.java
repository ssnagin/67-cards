package com.cards.modules.games.engine;

import io.swagger.v3.oas.annotations.media.Schema;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Долговременная регистрация нажатий готовности в «Своей игре»: каждое нажатие
 * сохраняется в {@code game_jeopardy_presses}, а позиция присваивается по порядку
 * поступления; повторное нажатие того же игрока идемпотентно и возвращает
 * прежний чек.
 *
 * <p>Инварианты: метод выполняется в транзакции и берёт строку сессии под
 * блокировку ({@code SELECT ... FOR UPDATE}) — тот же замок используют все прочие
 * команды комнаты, включая дедлайны, что исключает гонку нажатий и смены статуса игры.
 */
@Service
public class JeopardyBuzzer {
    private final JdbcTemplate db;

    /**
     * Создаёт сервис регистрации нажатий готовности поверх JDBC.
     *
     * @param db шаблон JdbcTemplate для выполнения запросов
     */
    public JeopardyBuzzer(JdbcTemplate db) { this.db = db; }

    /**
     * Чек, подтверждающий регистрацию нажатия готовности.
     *
     * @param roundId    идентификатор раунда
     * @param playerId   идентификатор игрока
     * @param position   номер нажатия в раунде, начиная с 1
     * @param receivedAt время регистрации по серверным часам ({@code clock_timestamp()})
     */
    @Schema(description = "Квитанция регистрации нажатия готовности игрока в раунде.")
    public record Receipt(
            @Schema(description = "Идентификатор раунда", example = "550e8400-e29b-41d4-a716-446655440000") UUID roundId,
            @Schema(description = "Идентификатор игрока", example = "550e8400-e29b-41d4-a716-446655440001") UUID playerId,
            @Schema(description = "Номер нажатия в раунде, начиная с 1", example = "1") int position,
            @Schema(description = "Время регистрации по серверным часам", example = "2026-12-21T12:00:00Z") Instant receivedAt
    ) {}

    /**
     * Регистрирует нажатие готовности игрока: проверяет токен, членство игрока
     * (не исключён и не покинул игру), статус сессии и открытость раунда
     * ({@code phase = 'OPEN'}, дедлайн не истёк, раунд — последний).
     *
     * @param sessionId идентификатор игровой сессии
     * @param token     токен подключения игрока
     * @param roundId   идентификатор раунда, в котором регистрируется нажатие
     * @return чек с номером нажатия и временем регистрации по серверным часам
     * @throws LobbyException            если токен недействителен, сессия не найдена,
     *                                  доступ игрока отозван, игра закрыта/не идёт
     *                                  или приём готовности закрыт
     * @throws org.springframework.dao.DataAccessException при ошибке доступа к БД
     */
    @Transactional
    public Receipt press(UUID sessionId, String token, UUID roundId) {
        if (LobbyService.decodeToken(token) == null) throw new LobbyException(HttpStatus.UNAUTHORIZED, "Подключитесь к лобби заново");
        // The same lock is used by all other room commands, including deadlines.
        String status = db.query("SELECT status FROM game_sessions WHERE id=? FOR UPDATE", (rs, row) -> rs.getString(1), sessionId)
            .stream().findFirst().orElseThrow(() -> new LobbyException(HttpStatus.NOT_FOUND, "Игра не найдена"));
        UUID player = db.query("SELECT id FROM session_players WHERE session_id=? AND token_hash=? AND kicked_at IS NULL AND left_at IS NULL",
            (rs, row) -> rs.getObject(1, UUID.class), sessionId, LobbyService.hash(token)).stream().findFirst()
            .orElseThrow(() -> new LobbyException(HttpStatus.UNAUTHORIZED, "Доступ к игре недействителен"));
        if ("CLOSED".equals(status) || "EXPIRED".equals(status)) throw conflict("Игра закрыта");
        var prior = db.query("SELECT position, received_at FROM game_jeopardy_presses WHERE round_id=? AND player_id=?",
            (rs, row) -> new Receipt(roundId, player, rs.getInt(1), rs.getTimestamp(2).toInstant()), roundId, player).stream().findFirst();
        // A retry is safe even if the round closed after the original press.
        if (prior.isPresent()) return prior.get();
        if (!"RUNNING".equals(status)) throw conflict("Игра не идёт");
        Boolean open = db.query("""
            SELECT r.phase='OPEN' AND r.deadline > clock_timestamp() AND s.type='JEOPARDY'
            FROM game_rounds r JOIN event_version_stages s ON s.id=r.stage_id
            WHERE r.id=? AND r.session_id=? AND NOT EXISTS
              (SELECT 1 FROM game_rounds newer WHERE newer.session_id=r.session_id AND newer.sequence_no>r.sequence_no)
            """, (rs, row) -> rs.getBoolean(1), roundId, sessionId).stream().findFirst().orElse(false);
        if (!open) throw conflict("Приём готовности закрыт");
        int position = db.queryForObject("SELECT count(*)::integer + 1 FROM game_jeopardy_presses WHERE round_id=?", Integer.class, roundId);
        Instant registered = db.queryForObject("SELECT clock_timestamp()", Timestamp.class).toInstant();
        db.update("INSERT INTO game_jeopardy_presses(round_id, player_id, position, received_at) VALUES (?, ?, ?, ?)", roundId, player, position, Timestamp.from(registered));
        return new Receipt(roundId, player, position, registered);
    }

    /**
     * Готовит исключение с HTTP-статусом 409 (конфликт состояния).
     *
     * @param  message описание конфликта для игрока
     * @return         подготовленное исключение
     */
    private static LobbyException conflict(String message) { return new LobbyException(HttpStatus.CONFLICT, message); }
}
