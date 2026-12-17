package com.cards.modules.games.persistence;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.io.Serializable;
import java.util.UUID;

@Entity
@Table(name = "game_round_rank_snapshot")
class RankSnapshot {
    @Embeddable
    record Key(@Column(name = "round_id") UUID roundId, @Column(name = "player_id") UUID playerId) implements Serializable {}

    @EmbeddedId Key id;
    @Column(name = "leader_rank") int leaderRank;
    @Column(name = "trailing_rank") int trailingRank;

    protected RankSnapshot() {}
    RankSnapshot(UUID round, UUID player, int leaderRank, int trailingRank) {
        this.id = new Key(round, player);
        this.leaderRank = leaderRank;
        this.trailingRank = trailingRank;
    }
}
