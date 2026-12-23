package com.cards.modules.games.persistence;

import com.cards.modules.games.engine.LobbyException;
import com.cards.modules.games.engine.LobbyService;
import jakarta.persistence.EntityManager;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Общий доступ к БД для живых игровых сценариев: сессии, раунды, игроки и реестр начислений.
 * Транзакция принадлежит вызывающему коду: чтения идут в снимке REPEATABLE READ (PlayService.inRead),
 * а мутации — под блокировкой строки сессии через FOR UPDATE. Начисления пишутся идемпотентно
 * через ON CONFLICT DO NOTHING, дедлайны сверяются с серверным clock_timestamp(), а конфликты
 * состояния возвращаются как LobbyException CONFLICT. Настройки этапов читаются из неизменяемых
 * снимков event_version_*; rich-контент вопросов хранится в JSONB и здесь не разбирается.
 */
public final class PlayRepository {
    /** Виды пакетно записываемых начислений для общего метода batchScoreInsert. */
    private enum BatchedScoreKind { QUIZ, MARKET, ROULETTE, CASE }
    private final JdbcTemplate db;
    private final EntityManager entityManager;
    /**
     * Создаёт репозиторий с шаблонным JDBC-доступом и менеджером сущностей JPA.
     *
     * @param db            шаблон JDBC для прямых запросов и блокировок
     * @param entityManager менеджер сущностей JPA для чтения типа этапа
     */
    public PlayRepository(JdbcTemplate db, EntityManager entityManager) { this.db = db; this.entityManager = entityManager; }

    /**
     * Срез живой сессии: версия игры, статус и момент истечения.
     *
     * @param version идентификатор версии
     * @param status статус сущности
     * @param expires момент истечения срока
     */
    public record Session(UUID version, String status, Instant expires) {}
    /**
     * Срез раунда: этап, вопрос, фаза, дедлайн и результат расчёта.
     *
     * @param id идентификатор игровой сессии
     * @param stageId идентификатор стадии
     * @param questionId идентификатор вопроса
     * @param sequence порядковый номер раунда
     * @param phase фаза раунда
     * @param opened момент открытия раунда
     * @param deadline дедлайн раунда
     * @param result результат раунда
     */
    public record Round(UUID id, UUID stageId, UUID questionId, int sequence, String phase, Instant opened, Instant deadline, Integer result) {}
    /**
     * Срез вопроса раунда для отображения.
     *
     * @param stageId идентификатор стадии
     * @param questionId идентификатор вопроса
     * @param type тип сущности или раунда
     * @param seconds время в секундах
     * @param title заголовок или название
     */
    public record Item(UUID stageId, UUID questionId, String type, int seconds, String title) {}
    /**
     * Настройки рынка этапа из снимка event_version_market_settings.
     *
     * @param question идентификатор вопроса
     * @param a подпись исхода A
     * @param b подпись исхода B
     * @param min минимальное значение
     * @param max максимальное значение
     * @param change разрешено ли изменение ставки
     * @param showPool показывать ли общий банк
     * @param noWinners политика при отсутствии победителей
     * @param noWinnersAmount сумма политики без победителей
     * @param noBets политика при отсутствии ставок
     * @param noBetsAmount сумма политики без ставок
     */
    public record Market(String question, String a, String b, int min, int max, boolean change, boolean showPool,
                          String noWinners, int noWinnersAmount, String noBets, int noBetsAmount) {}

    /**
     * Проверяет, пора ли запускать расчёт: последний раунд сессии достиг дедлайна
     * или условия закрыты голосами. Все сравнения времени идут с серверным
     * clock_timestamp(), а не с часами приложения.
     *
     * @param  session идентификатор игровой сессии
     * @return         {@code true}, если раунд готов к расчёту
     */
    public boolean needsSettlement(UUID session) {
        return Boolean.TRUE.equals(db.queryForObject("""
            SELECT EXISTS (
              SELECT 1 FROM game_sessions s
              JOIN game_rounds r ON r.id=(SELECT r2.id FROM game_rounds r2 WHERE r2.session_id=s.id ORDER BY r2.sequence_no DESC LIMIT 1)
              JOIN event_version_stages st ON st.id=r.stage_id
              WHERE s.id=? AND s.status='RUNNING' AND (
                (r.phase='PREPARING' AND r.opened_at <= clock_timestamp())
                OR (r.phase='BOARD' AND st.type='JEOPARDY' AND EXISTS (
                  SELECT 1 FROM event_version_jeopardy_settings j WHERE j.stage_id=st.id AND j.selection_mode='VOTE' AND j.vote_close_mode='ALL'
                ) AND EXISTS (SELECT 1 FROM game_jeopardy_votes v JOIN session_players p ON p.id=v.player_id WHERE v.round_id=r.id AND p.left_at IS NULL AND p.kicked_at IS NULL)
                AND NOT EXISTS (SELECT 1 FROM session_players p WHERE p.session_id=s.id AND p.left_at IS NULL AND p.kicked_at IS NULL AND NOT EXISTS (SELECT 1 FROM game_jeopardy_votes v WHERE v.round_id=r.id AND v.player_id=p.id)))
                OR (r.phase='OPEN' AND (
                  (st.type='AUCTION' AND r.deadline IS NOT NULL AND r.deadline <= clock_timestamp()
                    AND EXISTS (SELECT 1 FROM event_version_auction_settings c WHERE c.stage_id=r.stage_id AND c.close_mode='TIMED'))
                  OR (st.type='JEOPARDY' AND r.deadline IS NOT NULL AND r.deadline <= clock_timestamp())
                  OR (st.type IN ('QUIZ','MARKET') AND r.question_id IS NULL AND r.deadline IS NOT NULL AND r.deadline <= clock_timestamp())
                  OR (st.type='QUIZ' AND r.question_id IS NOT NULL AND (
                    (r.deadline IS NOT NULL AND r.deadline <= clock_timestamp())
                    OR (SELECT count(*) FROM game_quiz_answers a JOIN session_players p ON p.id=a.player_id WHERE a.round_id=r.id AND p.kicked_at IS NULL AND p.left_at IS NULL)
                       >= (SELECT count(*) FROM session_players p WHERE p.session_id=s.id AND p.kicked_at IS NULL AND p.left_at IS NULL)
                  ))
                ))
              )
            )
            """, Boolean.class, session));
    }


    /**
     * Блокирует строку сессии для ведущего и проверяет владение игрой.
     *
     * @param  id    идентификатор сессии
     * @param  owner идентификатор ведущего-владельца
     * @return       срез сессии под блокировкой FOR UPDATE
     * @throws LobbyException если сессия или игра не найдены (NOT_FOUND)
     */
    public Session hostLock(UUID id, long owner) {
        Session session = lock(id);
        if (!ownsGame(id, owner)) throw new LobbyException(HttpStatus.NOT_FOUND, "Игра не найдена");
        return session;
    }
    /**
     * Читает сессию и проверку владения одним запросом без блокировки мутаций.
     *
     * @param  id    идентификатор сессии
     * @param  owner идентификатор ведущего-владельца
     * @return       срез лобби для ведущего
     * @throws LobbyException если сессия не найдена или не принадлежит ведущему
     */
    public Session hostSession(UUID id, long owner) {
        // Read session and ownership together without taking the mutation lock.
        return db.query("""
            SELECT s.event_version_id, s.status, s.expires_at
            FROM game_sessions s JOIN events e ON e.id=s.event_id
            WHERE s.id=? AND e.owner_id=?
            """, (rs, row) -> new Session(rs.getObject(1, UUID.class), rs.getString(2), rs.getTimestamp(3).toInstant()), id, owner)
            .stream().findFirst().orElseThrow(() -> new LobbyException(HttpStatus.NOT_FOUND, "Игра не найдена"));
    }
    /**
     * Проверяет, что мероприятие сессии принадлежит ведущему.
     *
     * @param  id    идентификатор сессии
     * @param  owner идентификатор ведущего-владельца
     * @return       {@code true}, если ведущий владеет игрой
     */
    public boolean ownsGame(UUID id, long owner) {
        return db.queryForObject("SELECT count(*)::integer FROM game_sessions s JOIN events e ON e.id=s.event_id WHERE s.id=? AND e.owner_id=?", Integer.class, id, owner) > 0;
    }
    /**
     * Блокирует строку сессии (SELECT ... FOR UPDATE) и возвращает её срез.
     *
     * @param  id идентификатор сессии
     * @return    срез сессии под блокировкой
     * @throws LobbyException если сессия не найдена
     */
    public Session lock(UUID id) { return session(id, true); }
    /**
     * Блокирует сессию и требует, чтобы игра шла; иначе сообщает конфликт.
     *
     * @param  id идентификатор сессии
     * @return    срез идущей сессии под блокировкой
     * @throws LobbyException если сессия не найдена или её статус не RUNNING
     */
    public Session lockRunning(UUID id) { Session s = lock(id); if (!s.status().equals("RUNNING")) throw conflict("Игра не идёт"); return s; }
    /**
     * Читает срез сессии; при {@code lock=true} добавляет SELECT ... FOR UPDATE,
     * сериализуя мутации через блокировку строки.
     *
     * @param  id   идентификатор сессии
     * @param  lock захватывать ли блокировку строки FOR UPDATE
     * @return      срез сессии (версия, статус, срок действия)
     * @throws LobbyException если сессия не найдена
     */
    public Session session(UUID id, boolean lock) {
        return db.query("SELECT event_version_id, status, expires_at FROM game_sessions WHERE id=?" + (lock ? " FOR UPDATE" : ""),
            (rs, row) -> new Session(rs.getObject(1, UUID.class), rs.getString(2), rs.getTimestamp(3).toInstant()), id)
            .stream().findFirst().orElseThrow(() -> new LobbyException(HttpStatus.NOT_FOUND, "Игра не найдена"));
    }
    /**
     * Проверяет токен игрока и возвращает его идентификатор в сессии.
     *
     * @param  id    идентификатор сессии
     * @param  token токен игрока из заголовка запроса
     * @return       идентификатор игрока
     * @throws LobbyException если токен некорректен или доступ недействителен
     */
    public UUID player(UUID id, String token) {
        if (LobbyService.decodeToken(token) == null) throw new LobbyException(HttpStatus.UNAUTHORIZED, "Подключитесь к лобби заново");
        return db.query("SELECT id FROM session_players WHERE session_id=? AND token_hash=? AND kicked_at IS NULL AND left_at IS NULL", (rs, row) -> rs.getObject(1, UUID.class), id, LobbyService.hash(token)).stream().findFirst()
            .orElseThrow(() -> new LobbyException(HttpStatus.UNAUTHORIZED, "Доступ к игре недействителен"));
    }
    /**
     * Возвращает идентификаторы не кикнутых игроков по порядку мест.
     *
     * @param  session идентификатор игровой сессии
     * @return         список идентификаторов игроков
     */
    public List<UUID> playerIds(UUID session) { return db.query("SELECT id FROM session_players WHERE session_id=? AND kicked_at IS NULL ORDER BY seat", (rs, row) -> rs.getObject(1, UUID.class), session); }
    /**
     * Возвращает идентификаторы активных игроков (не кикнуты и не вышли).
     *
     * @param  session идентификатор игровой сессии
     * @return         список идентификаторов активных игроков
     */
    public List<UUID> activePlayerIds(UUID session) { return db.query("SELECT id FROM session_players WHERE session_id=? AND kicked_at IS NULL AND left_at IS NULL ORDER BY seat", (rs, row) -> rs.getObject(1, UUID.class), session); }
    /**
     * Снимок балансов активных игроков для расчёта процентов; заблокированный
     * раунд кейса может переиспользовать его для всех бросков.
     *
     * @param  session идентификатор игровой сессии
     * @return         карта «игрок — баланс» по записям реестра начислений
     */
    public java.util.Map<UUID, Long> activeBalances(UUID session) {
        var balances = new java.util.HashMap<UUID, Long>();
        db.query("""
            SELECT p.id, coalesce(sum(e.amount),0) FROM session_players p
            LEFT JOIN game_score_entries e ON e.session_id=p.session_id AND e.player_id=p.id
            WHERE p.session_id=? AND p.kicked_at IS NULL AND p.left_at IS NULL GROUP BY p.id
            """, rs -> { balances.put(rs.getObject(1, UUID.class), rs.getLong(2)); }, session);
        return balances;
    }
    /**
     * Возвращает баланс игрока по реестру начислений сессии.
     *
     * @param  session идентификатор игровой сессии
     * @param  player  идентификатор игрока
     * @return         сумма начислений игрока
     */
    public long balance(UUID session, UUID player) { return db.queryForObject("SELECT coalesce(sum(amount),0) FROM game_score_entries WHERE session_id=? AND player_id=?", Long.class, session, player); }
    /**
     * Записывает одно начисление в реестр; повтор идемпотентен благодаря
     * ON CONFLICT DO NOTHING.
     *
     * @param session идентификатор игровой сессии
     * @param player  идентификатор игрока
     * @param round   идентификатор раунда
     * @param kind    вид начисления
     * @param amount  сумма начисления
     */
    public void score(UUID session, UUID player, UUID round, String kind, long amount) { db.update("INSERT INTO game_score_entries (session_id, player_id, round_id, kind, amount) VALUES (?, ?, ?, ?, ?) ON CONFLICT DO NOTHING", session, player, round, kind, amount); }
    /**
     * Пачечная запись начислений викторины; расчёт уже владеет блокировкой сессии,
     * идемпотентность сохраняется за счёт ON CONFLICT DO NOTHING.
     *
     * @param session идентификатор игровой сессии
     * @param round   идентификатор раунда
     * @param amounts карта «игрок — сумма начисления»
     */
    public void quizScores(UUID session, UUID round, java.util.Map<UUID, Long> amounts) {
        batchScores(session, round, amounts, BatchedScoreKind.QUIZ);
    }
    /**
     * Пачечная запись начислений рынка; используются те же ограниченные
     * идемпотентные записи реестра.
     *
     * @param session идентификатор игровой сессии
     * @param round   идентификатор раунда
     * @param amounts карта «игрок — сумма начисления»
     */
    public void marketScores(UUID session, UUID round, java.util.Map<UUID, Long> amounts) {
        batchScores(session, round, amounts, BatchedScoreKind.MARKET);
    }
    /**
     * Пачечная запись начислений рулетки; используются те же ограниченные
     * идемпотентные записи реестра.
     *
     * @param session идентификатор игровой сессии
     * @param round   идентификатор раунда
     * @param amounts карта «игрок — сумма начисления»
     */
    public void rouletteScores(UUID session, UUID round, java.util.Map<UUID, Long> amounts) {
        batchScores(session, round, amounts, BatchedScoreKind.ROULETTE);
    }
    /**
     * Пачечная запись начислений кейса; зачисляются только вновь вставленные
     * результаты благодаря ON CONFLICT DO NOTHING.
     *
     * @param session идентификатор игровой сессии
     * @param round   идентификатор раунда
     * @param amounts карта «игрок — сумма начисления»
     */
    public void caseScores(UUID session, UUID round, java.util.Map<UUID, Long> amounts) {
        batchScores(session, round, amounts, BatchedScoreKind.CASE);
    }
    /**
     * Разбивает карту начислений на пачки по 2000 параметров и вставляет их.
     *
     * @param session идентификатор игровой сессии
     * @param round   идентификатор раунда
     * @param amounts карта «игрок — сумма начисления»
     * @param kind    вид пачечного начисления
     */
    private void batchScores(UUID session, UUID round, java.util.Map<UUID, Long> amounts, BatchedScoreKind kind) {
        if (amounts.isEmpty()) return;
        var args = new java.util.ArrayList<Object>();
        for (var entry : amounts.entrySet()) {
            args.add(session); args.add(entry.getKey()); args.add(round); args.add(entry.getValue());
            if (args.size() == 2_000) { insertScores(args, kind); args.clear(); }
        }
        if (!args.isEmpty()) insertScores(args, kind);
    }
    /**
     * Вставляет одну пачку начислений одним INSERT с ON CONFLICT DO NOTHING.
     *
     * @param args плоский список параметров (по 4 на игрока)
     * @param kind вид пачечного начисления
     */
    private void insertScores(java.util.List<Object> args, BatchedScoreKind kind) {
        // kind is a closed internal enum; keep parameter counts bounded for imported rounds.
        db.update("INSERT INTO game_score_entries (session_id, player_id, round_id, kind, amount) VALUES "
            + String.join(",", java.util.Collections.nCopies(args.size() / 4, "(?,?,?,'" + kind + "',?)"))
            + " ON CONFLICT DO NOTHING", args.toArray());
    }
    /**
     * Возвращает текущее время базы данных через серверный clock_timestamp().
     *
     * @return текущий момент времени по часам сервера БД
     */
    public Instant dbNow() { return db.queryForObject("SELECT clock_timestamp()", Timestamp.class).toInstant(); }
    /**
     * Возвращает последний раунд сессии по порядковому номеру.
     *
     * @param  session идентификатор игровой сессии
     * @return         срез последнего раунда или {@code null}, если раундов нет
     */
    public Round current(UUID session) { return db.query("SELECT id,stage_id,question_id,sequence_no,phase,opened_at,deadline,result FROM game_rounds WHERE session_id=? ORDER BY sequence_no DESC LIMIT 1", (rs, row) -> new Round(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class), rs.getObject(3, UUID.class), rs.getInt(4), rs.getString(5), rs.getTimestamp(6).toInstant(), rs.getTimestamp(7) == null ? null : rs.getTimestamp(7).toInstant(), rs.getObject(8, Integer.class)), session).stream().findFirst().orElse(null); }
    /**
     * Читает настройки рынка этапа из снимка event_version_market_settings.
     *
     * @param  id идентификатор этапа
     * @return    настройки рынка этапа
     */
    public Market market(UUID id) { return db.queryForObject("SELECT question,outcome_a,outcome_b,min_bet,max_bet,allow_change,show_pool,no_winners,no_winners_amount,no_bets,no_bets_amount FROM event_version_market_settings WHERE stage_id=?", (rs, row) -> new Market(rs.getString(1),rs.getString(2),rs.getString(3),rs.getInt(4),rs.getInt(5),rs.getBoolean(6),rs.getBoolean(7),rs.getString(8),rs.getInt(9),rs.getString(10),rs.getInt(11)), id); }
    /**
     * Возвращает тип этапа через JPA-проекцию PublishedStage.
     *
     * @param  round срез текущего раунда
     * @return       тип опубликованного этапа
     */
    public String stageType(Round round) {
        return entityManager.createQuery("select s.type from PublishedStage s where s.id = :id", String.class)
            .setParameter("id", round.stageId()).getSingleResult();
    }

    /**
     * Возвращает режим выбора jeopardy-этапа; по умолчанию HOST.
     *
     * @param  round срез текущего раунда
     * @return       режим выбора (например, VOTE или HOST)
     */
    public String selectionMode(Round round) {
        return db.query("SELECT selection_mode FROM event_version_jeopardy_settings WHERE stage_id=?", (rs, row) -> rs.getString(1), round.stageId()).stream().findFirst().orElse("HOST");
    }

    /**
     * Определяет следующего выбирающего в jeopardy по порядку мест после
     * последнего выбирающего более раннего раунда того же этапа.
     *
     * @param  session идентификатор игровой сессии
     * @param  round   срез текущего раунда
     * @return         идентификатор следующего выбирающего или {@code null}
     */
    public UUID nextSelector(UUID session, Round round) {
        Integer previousSeat = db.query("SELECT p.seat FROM game_jeopardy_selectors s JOIN game_rounds r ON r.id=s.round_id JOIN session_players p ON p.id=s.player_id WHERE r.session_id=? AND r.stage_id=? AND r.sequence_no<? ORDER BY r.sequence_no DESC LIMIT 1", (rs, row) -> rs.getInt(1), session, round.stageId(), round.sequence()).stream().findFirst().orElse(0);
        return db.query("SELECT id FROM session_players WHERE session_id=? AND left_at IS NULL AND kicked_at IS NULL ORDER BY CASE WHEN seat>? THEN 0 ELSE 1 END, seat LIMIT 1", (rs, row) -> rs.getObject(1, UUID.class), session, previousSeat).stream().findFirst().orElse(null);
    }

    /**
     * Возвращает режим проверки ответов; сейчас всегда MANUAL.
     *
     * @param  round срез текущего раунда
     * @return       режим проверки ответов
     */
    public String questionAnswerMode(Round round) {
        return "MANUAL";
    }

    /**
     * Создаёт исключение конфликта состояния с кодом HTTP CONFLICT.
     *
     * @param  message сообщение об ошибке
     * @return         исключение LobbyException с кодом CONFLICT
     */
    private static LobbyException conflict(String message) { return new LobbyException(HttpStatus.CONFLICT, message); }
}
