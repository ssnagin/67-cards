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

/** Database access shared by the live-game workflows; callers own the transaction. */
public final class PlayRepository {
    private enum BatchedScoreKind { QUIZ, MARKET, ROULETTE, CASE }
    private final JdbcTemplate db;
    private final EntityManager entityManager;
    public PlayRepository(JdbcTemplate db, EntityManager entityManager) { this.db = db; this.entityManager = entityManager; }

    public record Session(UUID version, String status, Instant expires) {}
    public record Round(UUID id, UUID stageId, UUID questionId, int sequence, String phase, Instant opened, Instant deadline, Integer result) {}
    public record Item(UUID stageId, UUID questionId, String type, int seconds, String title) {}
    public record Market(String question, String a, String b, int min, int max, boolean change, boolean showPool,
                          String noWinners, int noWinnersAmount, String noBets, int noBetsAmount) {}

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


    public Session hostLock(UUID id, long owner) {
        Session session = lock(id);
        if (!ownsGame(id, owner)) throw new LobbyException(HttpStatus.NOT_FOUND, "Игра не найдена");
        return session;
    }
    public Session hostSession(UUID id, long owner) {
        // Read session and ownership together without taking the mutation lock.
        return db.query("""
            SELECT s.event_version_id, s.status, s.expires_at
            FROM game_sessions s JOIN events e ON e.id=s.event_id
            WHERE s.id=? AND e.owner_id=?
            """, (rs, row) -> new Session(rs.getObject(1, UUID.class), rs.getString(2), rs.getTimestamp(3).toInstant()), id, owner)
            .stream().findFirst().orElseThrow(() -> new LobbyException(HttpStatus.NOT_FOUND, "Игра не найдена"));
    }
    public boolean ownsGame(UUID id, long owner) {
        return db.queryForObject("SELECT count(*)::integer FROM game_sessions s JOIN events e ON e.id=s.event_id WHERE s.id=? AND e.owner_id=?", Integer.class, id, owner) > 0;
    }
    public Session lock(UUID id) { return session(id, true); }
    public Session lockRunning(UUID id) { Session s = lock(id); if (!s.status().equals("RUNNING")) throw conflict("Игра не идёт"); return s; }
    public Session session(UUID id, boolean lock) {
        return db.query("SELECT event_version_id, status, expires_at FROM game_sessions WHERE id=?" + (lock ? " FOR UPDATE" : ""),
            (rs, row) -> new Session(rs.getObject(1, UUID.class), rs.getString(2), rs.getTimestamp(3).toInstant()), id)
            .stream().findFirst().orElseThrow(() -> new LobbyException(HttpStatus.NOT_FOUND, "Игра не найдена"));
    }
    public UUID player(UUID id, String token) {
        if (LobbyService.decodeToken(token) == null) throw new LobbyException(HttpStatus.UNAUTHORIZED, "Подключитесь к лобби заново");
        return db.query("SELECT id FROM session_players WHERE session_id=? AND token_hash=? AND kicked_at IS NULL AND left_at IS NULL", (rs, row) -> rs.getObject(1, UUID.class), id, LobbyService.hash(token)).stream().findFirst()
            .orElseThrow(() -> new LobbyException(HttpStatus.UNAUTHORIZED, "Доступ к игре недействителен"));
    }
    public List<UUID> playerIds(UUID session) { return db.query("SELECT id FROM session_players WHERE session_id=? AND kicked_at IS NULL ORDER BY seat", (rs, row) -> rs.getObject(1, UUID.class), session); }
    public List<UUID> activePlayerIds(UUID session) { return db.query("SELECT id FROM session_players WHERE session_id=? AND kicked_at IS NULL AND left_at IS NULL ORDER BY seat", (rs, row) -> rs.getObject(1, UUID.class), session); }
    /** A locked case round can reuse this snapshot for all percentage rolls. */
    public java.util.Map<UUID, Long> activeBalances(UUID session) {
        var balances = new java.util.HashMap<UUID, Long>();
        db.query("""
            SELECT p.id, coalesce(sum(e.amount),0) FROM session_players p
            LEFT JOIN game_score_entries e ON e.session_id=p.session_id AND e.player_id=p.id
            WHERE p.session_id=? AND p.kicked_at IS NULL AND p.left_at IS NULL GROUP BY p.id
            """, rs -> { balances.put(rs.getObject(1, UUID.class), rs.getLong(2)); }, session);
        return balances;
    }
    public long balance(UUID session, UUID player) { return db.queryForObject("SELECT coalesce(sum(amount),0) FROM game_score_entries WHERE session_id=? AND player_id=?", Long.class, session, player); }
    public void score(UUID session, UUID player, UUID round, String kind, long amount) { db.update("INSERT INTO game_score_entries (session_id, player_id, round_id, kind, amount) VALUES (?, ?, ?, ?, ?) ON CONFLICT DO NOTHING", session, player, round, kind, amount); }
    /** Quiz settlement already owns the session lock; preserve idempotency in one insert. */
    public void quizScores(UUID session, UUID round, java.util.Map<UUID, Long> amounts) {
        batchScores(session, round, amounts, BatchedScoreKind.QUIZ);
    }
    /** Market settlement uses the same bounded, idempotent ledger writes. */
    public void marketScores(UUID session, UUID round, java.util.Map<UUID, Long> amounts) {
        batchScores(session, round, amounts, BatchedScoreKind.MARKET);
    }
    /** Roulette settlement uses the same bounded, idempotent ledger writes. */
    public void rouletteScores(UUID session, UUID round, java.util.Map<UUID, Long> amounts) {
        batchScores(session, round, amounts, BatchedScoreKind.ROULETTE);
    }
    /** Only newly inserted case results may be credited. */
    public void caseScores(UUID session, UUID round, java.util.Map<UUID, Long> amounts) {
        batchScores(session, round, amounts, BatchedScoreKind.CASE);
    }
    private void batchScores(UUID session, UUID round, java.util.Map<UUID, Long> amounts, BatchedScoreKind kind) {
        if (amounts.isEmpty()) return;
        var args = new java.util.ArrayList<Object>();
        for (var entry : amounts.entrySet()) {
            args.add(session); args.add(entry.getKey()); args.add(round); args.add(entry.getValue());
            if (args.size() == 2_000) { insertScores(args, kind); args.clear(); }
        }
        if (!args.isEmpty()) insertScores(args, kind);
    }
    private void insertScores(java.util.List<Object> args, BatchedScoreKind kind) {
        // kind is a closed internal enum; keep parameter counts bounded for imported rounds.
        db.update("INSERT INTO game_score_entries (session_id, player_id, round_id, kind, amount) VALUES "
            + String.join(",", java.util.Collections.nCopies(args.size() / 4, "(?,?,?,'" + kind + "',?)"))
            + " ON CONFLICT DO NOTHING", args.toArray());
    }
    public Instant dbNow() { return db.queryForObject("SELECT clock_timestamp()", Timestamp.class).toInstant(); }
    public Round current(UUID session) { return db.query("SELECT id,stage_id,question_id,sequence_no,phase,opened_at,deadline,result FROM game_rounds WHERE session_id=? ORDER BY sequence_no DESC LIMIT 1", (rs, row) -> new Round(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class), rs.getObject(3, UUID.class), rs.getInt(4), rs.getString(5), rs.getTimestamp(6).toInstant(), rs.getTimestamp(7) == null ? null : rs.getTimestamp(7).toInstant(), rs.getObject(8, Integer.class)), session).stream().findFirst().orElse(null); }
    public Market market(UUID id) { return db.queryForObject("SELECT question,outcome_a,outcome_b,min_bet,max_bet,allow_change,show_pool,no_winners,no_winners_amount,no_bets,no_bets_amount FROM event_version_market_settings WHERE stage_id=?", (rs, row) -> new Market(rs.getString(1),rs.getString(2),rs.getString(3),rs.getInt(4),rs.getInt(5),rs.getBoolean(6),rs.getBoolean(7),rs.getString(8),rs.getInt(9),rs.getString(10),rs.getInt(11)), id); }
    public String stageType(Round round) {
        return entityManager.createQuery("select s.type from PublishedStage s where s.id = :id", String.class)
            .setParameter("id", round.stageId()).getSingleResult();
    }

    public String selectionMode(Round round) {
        return db.query("SELECT selection_mode FROM event_version_jeopardy_settings WHERE stage_id=?", (rs, row) -> rs.getString(1), round.stageId()).stream().findFirst().orElse("HOST");
    }

    public UUID nextSelector(UUID session, Round round) {
        Integer previousSeat = db.query("SELECT p.seat FROM game_jeopardy_selectors s JOIN game_rounds r ON r.id=s.round_id JOIN session_players p ON p.id=s.player_id WHERE r.session_id=? AND r.stage_id=? AND r.sequence_no<? ORDER BY r.sequence_no DESC LIMIT 1", (rs, row) -> rs.getInt(1), session, round.stageId(), round.sequence()).stream().findFirst().orElse(0);
        return db.query("SELECT id FROM session_players WHERE session_id=? AND left_at IS NULL AND kicked_at IS NULL ORDER BY CASE WHEN seat>? THEN 0 ELSE 1 END, seat LIMIT 1", (rs, row) -> rs.getObject(1, UUID.class), session, previousSeat).stream().findFirst().orElse(null);
    }

    public String questionAnswerMode(Round round) {
        return "MANUAL";
    }

    private static LobbyException conflict(String message) { return new LobbyException(HttpStatus.CONFLICT, message); }
}
