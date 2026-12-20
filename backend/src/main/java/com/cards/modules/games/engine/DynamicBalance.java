package com.cards.modules.games.engine;

import java.math.BigInteger;
import java.security.SecureRandom;
import java.util.UUID;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;

/** Called with the session lock held, inside the transaction settling the round. */
public final class DynamicBalance {
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final String MODIFIERS_SQL = """
        SELECT r.player_id, coalesce(top.leader_penalty,0), coalesce(bottom.trailing_bonus,0)
        FROM game_round_rank_snapshot r JOIN game_rounds gr ON gr.id=r.round_id
        JOIN game_sessions s ON s.id=gr.session_id
        JOIN event_version_dynamic_balance cfg ON cfg.version_id=s.event_version_id AND cfg.enabled
        LEFT JOIN event_version_rank_modifiers top ON top.version_id=cfg.version_id AND top.position=r.leader_rank
        LEFT JOIN event_version_rank_modifiers bottom ON bottom.version_id=cfg.version_id AND bottom.position=r.trailing_rank
        WHERE r.round_id=? AND gr.session_id=?
        """;
    private final JdbcTemplate db;
    public DynamicBalance(JdbcTemplate db) { this.db = db; }
    public record Draw(UUID playerId, String playerName, String playerAvatar, int face, int sides, boolean applied, long balanceBefore, long balanceAfter) {}

    public long reward(UUID session, UUID round, UUID player, long amount) {
        if (amount <= 0) return amount;
        int[] percentages = db.query(MODIFIERS_SQL + " AND r.player_id=?",
            (rs, row) -> new int[]{rs.getInt(2), rs.getInt(3)}, round, session, player).stream().findFirst().orElse(null);
        if (percentages == null) return amount;
        return apply(amount, percentages[0], percentages[1]);
    }

    /** Load the immutable rank modifiers once for all rewards in one locked round. */
    public Map<UUID, Long> rewards(UUID session, UUID round, Map<UUID, Long> amounts) {
        if (amounts.values().stream().noneMatch(amount -> amount > 0)) return new java.util.LinkedHashMap<>(amounts);
        record Modifier(UUID player, int penalty, int bonus) {}
        var modifiers = db.query(MODIFIERS_SQL,
            (rs, row) -> new Modifier(rs.getObject(1, UUID.class), rs.getInt(2), rs.getInt(3)), round, session);
        var byPlayer = new java.util.HashMap<UUID, Modifier>();
        modifiers.forEach(modifier -> byPlayer.put(modifier.player(), modifier));
        var result = new java.util.LinkedHashMap<UUID, Long>();
        amounts.forEach((player, amount) -> {
            var modifier = byPlayer.get(player);
            result.put(player, amount <= 0 || modifier == null ? amount : apply(amount, modifier.penalty(), modifier.bonus()));
        });
        return result;
    }

    private static long apply(long amount, int penalty, int bonus) {
        return BigInteger.valueOf(amount).multiply(BigInteger.valueOf(100L-penalty)).multiply(BigInteger.valueOf(100L+bonus)).divide(BigInteger.valueOf(10000)).longValueExact();
    }

    public void draw(UUID session, UUID round) {
        var config = db.query("SELECT d.lead_threshold_percent, d.reduction_faces FROM game_sessions s JOIN event_version_dynamic_balance d ON d.version_id=s.event_version_id WHERE s.id=? AND d.reduction_enabled", (rs, row) -> new long[]{rs.getLong(1),rs.getLong(2)}, session).stream().findFirst().orElse(null);
        if (config == null) return;
        record Leader(UUID id, long balance) {}
        var leaders = db.query("""
            SELECT p.id, coalesce(sum(e.amount),0) balance FROM session_players p
            LEFT JOIN game_score_entries e ON e.session_id=p.session_id AND e.player_id=p.id
            WHERE p.session_id=? AND p.kicked_at IS NULL GROUP BY p.id,p.seat ORDER BY balance DESC,p.seat LIMIT 2
            """, (rs,row) -> new Leader(rs.getObject(1,UUID.class), rs.getLong(2)), session);
        if (leaders.size() < 2) return;
        Leader first = leaders.get(0), second = leaders.get(1);
        if (second.balance() <= 0 || first.balance() <= second.balance()) return;
        if (BigInteger.valueOf(first.balance()).subtract(BigInteger.valueOf(second.balance())).multiply(BigInteger.valueOf(100)).compareTo(BigInteger.valueOf(second.balance()).multiply(BigInteger.valueOf(config[0]))) <= 0) return;
        if (Boolean.TRUE.equals(db.queryForObject("SELECT EXISTS(SELECT 1 FROM game_leader_draws WHERE round_id=?)", Boolean.class, round))) return;
        int face = RANDOM.nextInt(6) + 1;
        boolean applied = face <= config[1];
        long after = applied ? first.balance()/2 : first.balance();
        db.update("INSERT INTO game_leader_draws(round_id,player_id,face,applied,balance_before,balance_after) VALUES (?, ?, ?, ?, ?, ?)", round, first.id(), face, applied, first.balance(), after);
        if (applied) db.update("INSERT INTO game_score_entries(session_id,player_id,round_id,kind,amount) VALUES (?, ?, ?, 'LEADER_DRAW', ?)", session, first.id(), round, after-first.balance());
    }
    Draw get(UUID round) {
        return db.query("SELECT d.player_id,p.name,d.face,d.applied,d.balance_before,d.balance_after FROM game_leader_draws d JOIN session_players p ON p.id=d.player_id WHERE d.round_id=?", (rs,row) -> { UUID id = rs.getObject(1,UUID.class); return new Draw(id,rs.getString(2),AvatarRegistry.get(id),rs.getInt(3),6,rs.getBoolean(4),rs.getLong(5),rs.getLong(6)); }, round).stream().findFirst().orElse(null);
    }
}
