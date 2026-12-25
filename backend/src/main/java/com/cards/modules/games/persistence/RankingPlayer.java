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

/**
 * Read-only сущность таблицы игроков {@code session_players} вместе с записями начислений
 * из {@code game_score_entries}; используется для расчёта рангов раунда в
 * {@link RankingSnapshotRepository}. Сущность неизменяема ({@code @Immutable}): данные
 * только читаются и никогда не сохраняются через JPA. Инвариант: из расчёта рангов
 * исключаются кикнутые игроки ({@code kickedAt != null}).
 */
@Entity
@Immutable
@Table(name = "session_players")
class RankingPlayer {
    @Id UUID id;
    @Column(name = "session_id") UUID sessionId;
    @Column(name = "kicked_at") Instant kickedAt;

    /** Записи начислений игрока; в запросах джойнится по {@code player_id}, чужие сессии отсекаются по {@code sessionId}. */
    @ElementCollection
    @CollectionTable(name = "game_score_entries", joinColumns = @JoinColumn(name = "player_id"))
    List<Score> scores;

    /** Требуется JPA для конструирования сущности; прикладным кодом не вызывается. */
    protected RankingPlayer() {}

    /**
     * Строка журнала начислений {@code game_score_entries}, вложенная в {@link RankingPlayer}.
     * Поле {@code sessionId} нужно, чтобы при джойне агрегировались только записи той же сессии.
     */
    @Embeddable
    static class Score {
        @Column(name = "session_id") UUID sessionId;
        long amount;

        /** Требуется JPA для конструирования вложенной сущности; прикладным кодом не вызывается. */
        protected Score() {}
    }
}
