package com.cards.modules.games.persistence;

import jakarta.persistence.EntityManager;
import java.util.List;
import java.util.HashSet;
import java.util.UUID;

/** Writes rankings while the caller holds the session lock and transaction. */
public final class RankingSnapshotRepository {
    private final EntityManager entityManager;
    public RankingSnapshotRepository(EntityManager entityManager) { this.entityManager = entityManager; }

    public void snapshot(UUID session, UUID round) {
        List<Object[]> balances = entityManager.createQuery("""
            select p.id, coalesce(sum(s.amount), 0)
            from RankingPlayer p left join p.scores s on s.sessionId = p.sessionId
            where p.sessionId = :session and p.kickedAt is null
            group by p.id
            """, Object[].class).setParameter("session", session).getResultList();
        var existing = new HashSet<>(entityManager.createQuery(
            "select r.id.playerId from RankSnapshot r where r.id.roundId = :round", UUID.class)
            .setParameter("round", round).getResultList());
        for (Object[] player : balances) {
            UUID id = (UUID) player[0];
            long balance = ((Number) player[1]).longValue();
            // SQL RANK assigns tied balances the same place and leaves gaps afterwards.
            int leader = 1, trailing = 1;
            for (Object[] other : balances) {
                long otherBalance = ((Number) other[1]).longValue();
                if (otherBalance > balance) leader++;
                if (otherBalance < balance) trailing++;
            }
            if (!existing.contains(id)) {
                entityManager.persist(new RankSnapshot(round, id, leader, trailing));
            }
        }
        // Later JdbcTemplate queries in the same transaction must see these inserts.
        entityManager.flush();
    }
}
