package com.cards.modules.games;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

/** Server-authoritative rounds. All commands take the same session row lock. */
@Service
public class PlayService {
    private final JdbcTemplate db;
    private final ObjectMapper json;
    public PlayService(JdbcTemplate db, ObjectMapper json) { this.db = db; this.json = json; }

    public record Option(int position, String text) {}
    public record PlayerScore(UUID id, String name, long balance, long change) {}
    public record ImageRef(String scope, UUID id) {}
    public record AutoAdvance(Integer seconds, int delay) {}
    public record View(String status, UUID roundId, String phase, String type, String stageTitle,
                       Object question, List<Option> options, Instant opensAt, Instant deadline, Integer correctOption,
                       Integer chosenOption, long betA, long betB, long betRevisionA, long betRevisionB, Long pool, boolean allowChange,
                       int minBet, int maxBet, List<PlayerScore> scores, Instant serverNow, Long availableBalance, ImageRef image) {}
    private record Session(UUID version, String status, Instant expires) {}
    private record Round(UUID id, UUID stageId, UUID questionId, int sequence, String phase, Instant opened, Instant deadline, Integer result) {}
    private record Item(UUID stageId, UUID questionId, String type, int seconds, String title) {}
    private record Market(String question, String a, String b, int min, int max, boolean change, boolean showPool,
                          String noWinners, int noWinnersAmount, String noBets, int noBetsAmount) {}

    @Transactional
    public View start(UUID id, long owner) {
        Session session = hostLock(id, owner);
        if (session.status().equals("RUNNING") || session.status().equals("FINISHED")) return view(id, null);
        if (!session.status().equals("LOBBY") || !dbNow().isBefore(session.expires())) throw conflict("Лобби недоступно для запуска");
        var players = activePlayerIds(id);
        if (players.isEmpty()) throw conflict("Для начала игры нужен хотя бы один игрок");
        int initial = db.queryForObject("SELECT initial_balance FROM event_version_game_settings WHERE version_id=?", Integer.class, session.version());
        for (UUID player : players) db.update("INSERT INTO game_score_entries (session_id, player_id, kind, amount) VALUES (?, ?, 'INITIAL', ?) ON CONFLICT DO NOTHING", id, player, initial);
        db.update("UPDATE game_sessions SET status='RUNNING' WHERE id=?", id);
        openNext(id, session.version(), null);
        return view(id, null);
    }

    @Transactional
    public View hostView(UUID id, long owner) {
        Session session = hostLock(id, owner);
        if (session.status().equals("RUNNING")) settleDue(id);
        return view(id, null);
    }

    @Transactional
    public AutoAdvance autoAdvance(UUID id, long owner, Integer seconds, boolean update) {
        return autoAdvance(id, owner, seconds, null, update);
    }

    @Transactional
    public AutoAdvance autoAdvance(UUID id, long owner, Integer seconds, Integer delay, boolean update) {
        Session session = hostLock(id, owner);
        if (update) {
            if (session.status().equals("CLOSED") || session.status().equals("FINISHED") || session.status().equals("EXPIRED")) throw conflict("Сессия уже завершена");
            if (seconds != null && (seconds < 3 || seconds > 120)) throw conflict("Выберите задержку от 3 до 120 секунд");
            if (delay != null && (delay < 3 || delay > 120)) throw conflict("Выберите задержку от 3 до 120 секунд");
            if (seconds != null && delay != null && !seconds.equals(delay)) throw conflict("Задержка перехода не совпадает с настройкой");
            db.update("UPDATE game_sessions SET auto_advance_seconds=?, auto_advance_delay=coalesce(?, ?, auto_advance_delay) WHERE id=?", seconds, delay, seconds, id);
            // Turning automatic advance on grants the host a full interval to interrupt it.
            if (seconds != null) db.update("UPDATE game_rounds SET result_at=clock_timestamp() WHERE id=(SELECT id FROM game_rounds WHERE session_id=? ORDER BY sequence_no DESC LIMIT 1) AND phase='RESULT'", id);
        }
        return db.queryForObject("SELECT auto_advance_seconds, auto_advance_delay FROM game_sessions WHERE id=?", (rs, row) -> new AutoAdvance(rs.getObject(1, Integer.class), rs.getInt(2)), id);
    }

    @Transactional
    public View guestView(UUID id, String token) {
        Session session = lock(id);
        UUID player = player(id, token);
        if (session.status().equals("CLOSED") || session.status().equals("EXPIRED")) throw new LobbyException(HttpStatus.GONE, "Игра закрыта");
        settleDue(id);
        return view(id, player);
    }

    @Transactional
    public View next(UUID id, long owner, UUID expected) {
        Session session = hostLock(id, owner);
        if (!session.status().equals("RUNNING") && !session.status().equals("FINISHED")) throw conflict("Игра не идёт");
        settleDue(id);
        Round round = current(id);
        // A replay of an already accepted command returns the current state without advancing twice.
        if (round == null || !round.id().equals(expected) || session.status().equals("FINISHED")) return view(id, null);
        if (!round.phase().equals("RESULT")) throw conflict("Сначала завершите текущий раунд");
        openNext(id, session.version(), round);
        return view(id, null);
    }

    @Transactional
    public View resolve(UUID id, long owner, UUID expected, int outcome) {
        Session session = hostLock(id, owner);
        if (!session.status().equals("RUNNING")) throw conflict("Игра не идёт");
        if (outcome != 0 && outcome != 1) throw conflict("Выберите один из исходов");
        settleDue(id);
        Round round = current(id);
        if (round == null || !round.id().equals(expected)) return view(id, null);
        if (round.phase().equals("RESULT")) {
            if (!Objects.equals(round.result(), outcome)) throw conflict("Результат уже зафиксирован");
            return view(id, null);
        }
        if (!round.phase().equals("AWAIT_RESULT")) throw conflict("Дождитесь закрытия ставок");
        Market market = market(round.stageId());
        List<EconomyRules.Bet> bets = db.query("SELECT player_id, outcome, amount FROM game_market_bets WHERE round_id=? AND amount > 0", (rs, row) -> new EconomyRules.Bet(rs.getObject(1, UUID.class), rs.getInt(2), rs.getLong(3)), round.id());
        Map<UUID, Long> changes = EconomyRules.market(playerIds(id), bets, outcome, market.noWinners(), market.noWinnersAmount(), market.noBets(), market.noBetsAmount());
        changes.forEach((player, amount) -> score(id, player, round.id(), "MARKET", amount));
        db.update("UPDATE game_rounds SET phase='RESULT', result=?, result_at=clock_timestamp() WHERE id=?", outcome, round.id());
        return view(id, null);
    }

    @Transactional
    public View closeRound(UUID id, long owner, UUID expected) {
        Session session = hostLock(id, owner);
        if (!session.status().equals("RUNNING")) throw conflict("Игра не идёт");
        Round round = current(id);
        if (round == null || !round.id().equals(expected)) return view(id, null);
        settleDue(id, true);
        return view(id, null);
    }

    @Transactional
    public void settleTimed(UUID id) {
        // A busy room must not stall processing of other overdue sessions.
        db.execute("SET LOCAL lock_timeout = '250ms'");
        Session session = lock(id);
        if (session.status().equals("RUNNING")) {
            settleDue(id);
            Round round = current(id);
            if (round != null && round.questionId() != null && round.phase().equals("RESULT")) {
                Boolean due = db.queryForObject("SELECT s.auto_advance_seconds IS NOT NULL AND r.result_at IS NOT NULL AND r.result_at + s.auto_advance_seconds * interval '1 second' <= clock_timestamp() FROM game_sessions s JOIN game_rounds r ON r.session_id=s.id WHERE s.id=? AND r.id=?", Boolean.class, id, round.id());
                if (Boolean.TRUE.equals(due)) openNext(id, session.version(), round);
            }
        }
    }

    @Transactional
    public View answer(UUID id, String token, UUID expected, int option) {
        lockRunning(id);
        UUID player = player(id, token);
        settleDue(id);
        Round round = current(id);
        if (round == null || !round.id().equals(expected)) throw conflict("Этот вопрос уже завершён");
        if (round.questionId() == null) throw conflict("Сейчас не вопрос викторины");
        Integer previous = db.query("SELECT option_position FROM game_quiz_answers WHERE round_id=? AND player_id=?", (rs, row) -> rs.getInt(1), round.id(), player).stream().findFirst().orElse(null);
        if (previous != null) {
            if (previous != option) throw conflict("Ответ уже принят");
            return view(id, player);
        }
        Instant now = dbNow();
        if (!round.phase().equals("OPEN") || !now.isBefore(round.deadline())) throw conflict("Время ответа истекло");
        Integer valid = db.queryForObject("SELECT count(*)::integer FROM event_version_options WHERE question_id=? AND position=?", Integer.class, round.questionId(), option);
        if (valid == 0) throw conflict("Вариант ответа не найден");
        db.update("INSERT INTO game_quiz_answers VALUES (?, ?, ?, ?)", round.id(), player, option, Timestamp.from(now));
        settleDue(id);
        return view(id, player);
    }

    @Transactional
    public View bet(UUID id, String token, UUID expected, int outcome, long amount, long expectedRevision) {
        lockRunning(id);
        UUID player = player(id, token);
        settleDue(id);
        Round round = current(id);
        if (round == null || !round.id().equals(expected) || round.questionId() != null) throw conflict("Приём ставок закрыт");
        if (outcome < 0 || outcome > 1 || amount < 0 || expectedRevision < 0) throw conflict("Некорректная ставка");
        Market config = market(round.stageId());
        long[] existing = db.query("SELECT amount, revision FROM game_market_bets WHERE round_id=? AND player_id=? AND outcome=?", (rs, row) -> new long[] {rs.getLong(1), rs.getLong(2)}, round.id(), player, outcome).stream().findFirst().orElse(new long[] {0, 0});
        long previous = existing[0];
        if (previous == amount) return view(id, player);
        if (existing[1] != expectedRevision) throw conflict("Ставка изменилась. Проверьте сумму и повторите");
        if (!round.phase().equals("OPEN") || !dbNow().isBefore(round.deadline())) throw conflict("Приём ставок закрыт");
        if (existing[1] != 0 && !config.change()) throw conflict("Изменение ставки отключено");
        if (amount > 0 && (amount < config.min() || amount > config.max())) throw conflict("Ставка вне разрешённых границ");
        long other = db.queryForObject("SELECT coalesce(sum(amount),0) FROM game_market_bets WHERE round_id=? AND player_id=? AND outcome<>?", Long.class, round.id(), player, outcome);
        if (amount > balance(id, player) - other) throw conflict("Недостаточно баллов для ставки");
        db.update("INSERT INTO game_market_bets (round_id,player_id,outcome,amount,revision) VALUES (?, ?, ?, ?, 1) ON CONFLICT (round_id, player_id, outcome) DO UPDATE SET amount=excluded.amount, revision=game_market_bets.revision+1", round.id(), player, outcome, amount);
        return view(id, player);
    }

    private void settleDue(UUID session) { settleDue(session, false); }
    private void settleDue(UUID session, boolean forced) {
        Round round = current(session);
        if (round == null) return;
        Instant now = dbNow();
        if (round.phase().equals("PREPARING")) {
            if (now.isBefore(round.opened())) return;
            db.update("UPDATE game_rounds SET phase='OPEN' WHERE id=?", round.id());
            round = current(session);
        }
        if (!round.phase().equals("OPEN")) return;
        if (round.questionId() == null) {
            if (forced || !now.isBefore(round.deadline())) db.update("UPDATE game_rounds SET phase='AWAIT_RESULT' WHERE id=?", round.id());
            return;
        }
        int answered = db.queryForObject("SELECT count(*)::integer FROM game_quiz_answers a JOIN session_players p ON p.id=a.player_id WHERE a.round_id=? AND p.kicked_at IS NULL AND p.left_at IS NULL", Integer.class, round.id());
        if (!forced && now.isBefore(round.deadline()) && answered < activePlayerIds(session).size()) return;
        record Answer(UUID player, boolean correct, Instant received) {}
        var answers = db.query("SELECT a.player_id, o.correct, a.received_at FROM game_quiz_answers a JOIN event_version_options o ON o.question_id=? AND o.position=a.option_position WHERE a.round_id=?",
            (rs, row) -> new Answer(rs.getObject(1, UUID.class), rs.getBoolean(2), rs.getTimestamp(3).toInstant()), round.questionId(), round.id());
        int[] values = db.queryForObject("SELECT s.points, q.speed_bonus, q.wrong_penalty FROM event_version_stages s JOIN event_version_quiz_settings q ON q.stage_id=s.id WHERE s.id=?", (rs, row) -> new int[] {rs.getInt(1), rs.getInt(2), rs.getInt(3)}, round.stageId());
        long duration = java.time.Duration.between(round.opened(), round.deadline()).toMillis();
        for (Answer answer : answers) {
            long elapsed = Math.max(0, java.time.Duration.between(round.opened(), answer.received()).toMillis());
            score(session, answer.player(), round.id(), "QUIZ", EconomyRules.quiz(answer.correct(), values[0], values[1], values[2], elapsed, duration));
        }
        db.update("UPDATE game_rounds SET phase='RESULT', result_at=clock_timestamp() WHERE id=?", round.id());
    }

    private void openNext(UUID sessionId, UUID version, Round previous) {
        List<Item> items = db.query("""
            SELECT s.id, q.id, s.type, s.seconds, s.title FROM event_version_stages s
            LEFT JOIN event_version_questions q ON q.stage_id=s.id AND s.type='QUIZ'
            WHERE s.version_id=? ORDER BY s.position, q.position
            """, (rs, row) -> new Item(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class), rs.getString(3), rs.getInt(4), rs.getString(5)), version);
        int index = 0;
        if (previous != null) {
            index = -1;
            for (int i = 0; i < items.size(); i++) if (items.get(i).stageId().equals(previous.stageId()) && Objects.equals(items.get(i).questionId(), previous.questionId())) { index = i + 1; break; }
            if (index < 0) throw new IllegalStateException("Current round is absent from version");
        }
        if (index >= items.size()) { db.update("UPDATE game_sessions SET status='FINISHED' WHERE id=?", sessionId); return; }
        Item item = items.get(index);
        if (item.type().equals("QUIZ") && item.questionId() == null) throw conflict("В викторине нет вопросов");
        // The shared preparation period gives polling clients time to receive the question before the clock begins.
        Instant opens = dbNow().plusSeconds(6);
        db.update("INSERT INTO game_rounds (id, session_id, stage_id, question_id, sequence_no, phase, opened_at, deadline, result) VALUES (?, ?, ?, ?, ?, 'PREPARING', ?, ?, NULL)", UUID.randomUUID(), sessionId, item.stageId(), item.questionId(), previous == null ? 0 : previous.sequence() + 1, Timestamp.from(opens), Timestamp.from(opens.plusSeconds(item.seconds())));
    }

    private View view(UUID sessionId, UUID player) {
        Session session = session(sessionId, false);
        Round round = current(sessionId);
        List<PlayerScore> scores = db.query("""
            SELECT p.id, p.name, coalesce(sum(e.amount),0), coalesce(sum(e.amount) FILTER (WHERE e.round_id=?),0) FROM session_players p
            LEFT JOIN game_score_entries e ON e.session_id=p.session_id AND e.player_id=p.id
            WHERE p.session_id=? AND p.kicked_at IS NULL GROUP BY p.id,p.name,p.seat ORDER BY coalesce(sum(e.amount),0) DESC,p.seat
            """, (rs, row) -> new PlayerScore(rs.getObject(1, UUID.class), rs.getString(2), rs.getLong(3), round != null && round.phase().equals("RESULT") ? rs.getLong(4) : 0), round == null ? null : round.id(), sessionId);
        if (round == null || session.status().equals("FINISHED") || session.status().equals("CLOSED")) return new View(session.status(), null, null, null, null, null, List.of(), null, null, null, null, 0, 0, 0, 0, null, false, 0, 0, scores, dbNow(), player == null ? null : balance(sessionId, player), null);
        Item stage = db.queryForObject("SELECT id, type, seconds, title FROM event_version_stages WHERE id=?", (rs, row) -> new Item(rs.getObject(1, UUID.class), round.questionId(), rs.getString(2), rs.getInt(3), rs.getString(4)), round.stageId());
        // The shared countdown is public, but the question is withheld until the start time.
        if (round.phase().equals("PREPARING")) return new View(session.status(), round.id(), round.phase(), stage.type(), stage.title(), null, List.of(), round.opened(), round.deadline(), null, null, 0, 0, 0, 0, null, false, 0, 0, scores, dbNow(), player == null ? null : balance(sessionId, player), null);
        if (round.questionId() != null) {
            String question = db.queryForObject("SELECT question::text FROM event_version_questions WHERE id=?", String.class, round.questionId());
            Object blocks = json.readValue(question, Object.class);
            List<Option> options = db.query("SELECT position, text FROM event_version_options WHERE question_id=? ORDER BY position", (rs, row) -> new Option(rs.getInt(1), rs.getString(2)), round.questionId());
            Integer correct = round.phase().equals("RESULT") ? db.queryForObject("SELECT position FROM event_version_options WHERE question_id=? AND correct", Integer.class, round.questionId()) : null;
            Integer selected = player == null ? null : db.query("SELECT option_position FROM game_quiz_answers WHERE round_id=? AND player_id=?", (rs, row) -> rs.getInt(1), round.id(), player).stream().findFirst().orElse(null);
            // An answer image must never be disclosed before the result is revealed.
            ImageRef image = round.phase().equals("RESULT") ? db.query("SELECT image_id, source_deck_id FROM event_version_questions WHERE id=? AND image_id IS NOT NULL AND source_deck_id IS NOT NULL", (rs, row) -> new ImageRef("decks/" + rs.getString(2), rs.getObject(1, UUID.class)), round.questionId()).stream().findFirst().orElse(null) : null;
            return new View(session.status(), round.id(), round.phase(), stage.type(), stage.title(), blocks, options, round.opened(), round.deadline(), correct, selected, 0, 0, 0, 0, null, false, 0, 0, scores, dbNow(), player == null ? null : balance(sessionId, player), image);
        }
        Market m = market(stage.stageId());
        Long pool = m.showPool() ? db.queryForObject("SELECT coalesce(sum(amount),0) FROM game_market_bets WHERE round_id=?", Long.class, round.id()) : null;
        long[] bets = {0, 0};
        long[] revisions = {0, 0};
        if (player != null) db.query("SELECT outcome, amount, revision FROM game_market_bets WHERE round_id=? AND player_id=?", rs -> { int outcome = rs.getInt(1); bets[outcome] = rs.getLong(2); revisions[outcome] = rs.getLong(3); }, round.id(), player);
        Long available = player == null ? null : balance(sessionId, player) - (round.phase().equals("RESULT") ? 0 : bets[0] + bets[1]);
        ImageRef image = db.query("SELECT m.image_id, s.event_id FROM event_version_market_settings m JOIN game_sessions s ON s.id=? WHERE m.stage_id=? AND m.image_id IS NOT NULL", (rs, row) -> new ImageRef("events/" + rs.getObject(2, UUID.class), rs.getObject(1, UUID.class)), sessionId, round.stageId()).stream().findFirst().orElse(null);
        return new View(session.status(), round.id(), round.phase(), stage.type(), stage.title(), m.question(), List.of(new Option(0, m.a()), new Option(1, m.b())), round.opened(), round.deadline(), round.phase().equals("RESULT") ? round.result() : null, null, bets[0], bets[1], revisions[0], revisions[1], pool, m.change(), m.min(), m.max(), scores, dbNow(), available, image);
    }

    private Session hostLock(UUID id, long owner) {
        Session session = lock(id);
        int found = db.queryForObject("SELECT count(*)::integer FROM game_sessions s JOIN events e ON e.id=s.event_id WHERE s.id=? AND e.owner_id=?", Integer.class, id, owner);
        if (found == 0) throw new LobbyException(HttpStatus.NOT_FOUND, "Игра не найдена");
        return session;
    }
    private Session lock(UUID id) { return session(id, true); }
    private Session lockRunning(UUID id) { Session s = lock(id); if (!s.status().equals("RUNNING")) throw conflict("Игра не идёт"); return s; }
    private Session session(UUID id, boolean lock) {
        return db.query("SELECT event_version_id, status, expires_at FROM game_sessions WHERE id=?" + (lock ? " FOR UPDATE" : ""),
            (rs, row) -> new Session(rs.getObject(1, UUID.class), rs.getString(2), rs.getTimestamp(3).toInstant()), id)
            .stream().findFirst().orElseThrow(() -> new LobbyException(HttpStatus.NOT_FOUND, "Игра не найдена"));
    }
    private UUID player(UUID id, String token) {
        if (LobbyService.decodeToken(token) == null) throw new LobbyException(HttpStatus.UNAUTHORIZED, "Подключитесь к лобби заново");
        return db.query("SELECT id FROM session_players WHERE session_id=? AND token_hash=? AND kicked_at IS NULL AND left_at IS NULL", (rs, row) -> rs.getObject(1, UUID.class), id, LobbyService.hash(token)).stream().findFirst()
            .orElseThrow(() -> new LobbyException(HttpStatus.UNAUTHORIZED, "Доступ к игре недействителен"));
    }
    private List<UUID> playerIds(UUID session) { return db.query("SELECT id FROM session_players WHERE session_id=? AND kicked_at IS NULL ORDER BY seat", (rs, row) -> rs.getObject(1, UUID.class), session); }
    private List<UUID> activePlayerIds(UUID session) { return db.query("SELECT id FROM session_players WHERE session_id=? AND kicked_at IS NULL AND left_at IS NULL ORDER BY seat", (rs, row) -> rs.getObject(1, UUID.class), session); }
    private long balance(UUID session, UUID player) { return db.queryForObject("SELECT coalesce(sum(amount),0) FROM game_score_entries WHERE session_id=? AND player_id=?", Long.class, session, player); }
    private void score(UUID session, UUID player, UUID round, String kind, long amount) { db.update("INSERT INTO game_score_entries (session_id, player_id, round_id, kind, amount) VALUES (?, ?, ?, ?, ?) ON CONFLICT DO NOTHING", session, player, round, kind, amount); }
    private Instant dbNow() { return db.queryForObject("SELECT clock_timestamp()", Timestamp.class).toInstant(); }
    private Round current(UUID session) { return db.query("SELECT id,stage_id,question_id,sequence_no,phase,opened_at,deadline,result FROM game_rounds WHERE session_id=? ORDER BY sequence_no DESC LIMIT 1", (rs, row) -> new Round(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class), rs.getObject(3, UUID.class), rs.getInt(4), rs.getString(5), rs.getTimestamp(6).toInstant(), rs.getTimestamp(7).toInstant(), rs.getObject(8, Integer.class)), session).stream().findFirst().orElse(null); }
    private Market market(UUID id) { return db.queryForObject("SELECT question,outcome_a,outcome_b,min_bet,max_bet,allow_change,show_pool,no_winners,no_winners_amount,no_bets,no_bets_amount FROM event_version_market_settings WHERE stage_id=?", (rs, row) -> new Market(rs.getString(1),rs.getString(2),rs.getString(3),rs.getInt(4),rs.getInt(5),rs.getBoolean(6),rs.getBoolean(7),rs.getString(8),rs.getInt(9),rs.getString(10),rs.getInt(11)), id); }
    private static LobbyException conflict(String message) { return new LobbyException(HttpStatus.CONFLICT, message); }
}
