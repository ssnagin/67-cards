package com.cards.modules.games.persistence;

import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Embeddable;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.hibernate.annotations.Immutable;

/** Read-only player and score ledger for calculating a round's rank. */
@Entity
@Immutable
@Table(name = "session_players")
class RankingPlayer {
    @Id UUID id;
    @Column(name = "session_id") UUID sessionId;
    @Column(name = "kicked_at") Instant kickedAt;

    @ElementCollection
    @CollectionTable(name = "game_score_entries", joinColumns = @JoinColumn(name = "player_id"))
    List<Score> scores;

    protected RankingPlayer() {}

    @Embeddable
    static class Score {
        @Column(name = "session_id") UUID sessionId;
        long amount;
        protected Score() {}
    }
}
