package com.cards.modules.games.persistence;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.io.Serializable;
import java.util.UUID;

/**
 * Неизменяемый снимок ранга игрока в раунде, хранимый в {@code game_round_rank_snapshot}.
 * Записывается один раз {@link RankingSnapshotRepository#snapshot(UUID, UUID)} под блокировкой
 * сессии; при повторных расчётах уже существующие снимки не перезаписываются. Инварианты:
 * пара {@code (roundId, playerId)} уникальна; ранги считаются по семантике SQL RANK —
 * равные балансы получают одинаковый ранг.
 */
@Entity
@Table(name = "game_round_rank_snapshot")
class RankSnapshot {
    /**
     * Составной первичный ключ снимка: раунд и игрок.
     *
     * @param roundId  идентификатор раунда
     * @param playerId идентификатор игрока
     */
    @Embeddable
    record Key(@Column(name = "round_id") UUID roundId, @Column(name = "player_id") UUID playerId) implements Serializable {}

    @EmbeddedId Key id;
    @Column(name = "leader_rank") int leaderRank;
    @Column(name = "trailing_rank") int trailingRank;

    /** Требуется JPA для конструирования сущности; прикладным кодом не вызывается. */
    protected RankSnapshot() {}

    /**
     * Создаёт снимок ранга игрока для указанного раунда.
     *
     * @param round        идентификатор раунда
     * @param player       идентификатор игрока
     * @param leaderRank   ранг среди лидеров: 1 плюс число игроков с строго большим балансом
     * @param trailingRank ранг среди отстающих: 1 плюс число игроков с строго меньшим балансом
     */
    RankSnapshot(UUID round, UUID player, int leaderRank, int trailingRank) {
        this.id = new Key(round, player);
        this.leaderRank = leaderRank;
        this.trailingRank = trailingRank;
    }
}
