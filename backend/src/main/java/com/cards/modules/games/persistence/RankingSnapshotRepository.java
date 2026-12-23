package com.cards.modules.games.persistence;

import jakarta.persistence.EntityManager;
import java.util.List;
import java.util.HashSet;
import java.util.UUID;

/**
 * Записывает снимки рангов всех активных игроков сессии в {@code game_round_rank_snapshot}.
 * Вызывающий код обязан удерживать блокировку сессии и открытую транзакцию; операция
 * идемпотентна — снимки игроков, уже записанных для раунда, не перезаписываются.
 * Инвариант: после записи вызывается {@code flush()}, чтобы последующие JdbcTemplate-запросы
 * в той же транзакции увидели новые строки.
 */
public final class RankingSnapshotRepository {
    private final EntityManager entityManager;

    /**
     * Создаёт репозиторий, привязанный к EntityManager текущей транзакции вызывающего кода.
     *
     * @param entityManager EntityManager транзакции, в которой выполняются запись и flush
     */
    public RankingSnapshotRepository(EntityManager entityManager) { this.entityManager = entityManager; }

    /**
     * Считает балансы всех некикнутых игроков сессии и записывает их ранги для указанного раунда.
     * Балансы агрегируются из {@code game_score_entries} с джойном по {@code sessionId}, поэтому
     * начисления других сессий не учитываются. Ранги считаются по семантике SQL RANK: равные
     * балансы получают одинаковый ранг, а следующие ранги сдвигаются с пропуском позиций.
     *
     * @param session идентификатор сессии
     * @param round   идентификатор раунда, для которого записывается снимок
     * @throws jakarta.persistence.PersistenceException при ошибке запроса, записи или flush в БД
     */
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
