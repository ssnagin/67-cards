package com.cards.modules.games.engine;

import com.cards.modules.games.model.play.ImageRef;
import com.cards.modules.games.model.play.MarketStats;
import com.cards.modules.games.model.play.Option;
import com.cards.modules.games.model.play.View;
import com.cards.modules.games.persistence.PlayRepository;
import com.cards.modules.games.persistence.PlayRepository.Item;
import com.cards.modules.games.persistence.PlayRepository.Market;
import com.cards.modules.games.persistence.PlayRepository.Round;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Собирает ролевую проекцию рынка в транзакции вызывающего кода.
 * Личные ставки доступны только их владельцу, банк — согласно настройкам этапа,
 * а идентификатор запущенного видео — только ведущему.
 */
final class MarketPlayViewReader {
    private final JdbcTemplate db;
    private final PlayRepository repository;

    /**
     * Создаёт читатель рынка без собственной транзакции.
     *
     * @param db JDBC-доступ к ставкам и настройкам рынка
     * @param repository общие операции чтения игровой сессии
     */
    MarketPlayViewReader(JdbcTemplate db, PlayRepository repository) {
        this.db = db;
        this.repository = repository;
    }

    /**
     * Дополняет снимок данными рынка и преобразует его в ответ зрителю.
     *
     * @param snapshot заполняемый снимок текущего запроса
     * @param sessionId идентификатор игровой сессии
     * @param round текущий раунд рынка
     * @param stage активный этап
     * @param player идентификатор игрока или null для ведущего
     * @return ролевой снимок рынка в прежнем формате API
     */
    View read(PlayViewSnapshot snapshot, UUID sessionId, Round round, Item stage, UUID player) {
        Market market = repository.market(stage.stageId());
        // A player can bet on both outcomes; hide the pool unless its settings permit it.
        MarketStats stats = player == null || market.showPool() ? db.queryForObject("""
            SELECT count(*) FILTER (WHERE outcome=0 AND amount>0)::integer,
                   count(*) FILTER (WHERE outcome=1 AND amount>0)::integer,
                   coalesce(sum(amount) FILTER (WHERE outcome=0),0),
                   coalesce(sum(amount) FILTER (WHERE outcome=1),0)
            FROM game_market_bets WHERE round_id=?
            """, (rs, row) -> new MarketStats(rs.getInt(1), rs.getInt(2), rs.getLong(3), rs.getLong(4), market.showPool()), round.id()) : null;
        long[] bets = {0, 0};
        long[] revisions = {0, 0};
        if (player != null) db.query("SELECT outcome, amount, revision FROM game_market_bets WHERE round_id=? AND player_id=?", rs -> { int outcome = rs.getInt(1); bets[outcome] = rs.getLong(2); revisions[outcome] = rs.getLong(3); }, round.id(), player);
        Long available = player == null ? null : repository.balance(sessionId, player) - (round.phase().equals("RESULT") ? 0 : bets[0] + bets[1]);
        snapshot.image = db.query("SELECT m.image_id, s.event_id FROM event_version_market_settings m JOIN game_sessions s ON s.id=? WHERE m.stage_id=? AND m.image_id IS NOT NULL", (rs, row) -> new ImageRef("events/" + rs.getObject(2, UUID.class), rs.getObject(1, UUID.class)), sessionId, round.stageId()).stream().findFirst().orElse(null);
        UUID video = db.queryForObject("SELECT video_id FROM event_version_market_settings WHERE stage_id=?", UUID.class, round.stageId());
        boolean videoStarted = Boolean.TRUE.equals(db.queryForObject("SELECT EXISTS (SELECT 1 FROM game_market_reveals WHERE round_id=?)", Boolean.class, round.id()));
        snapshot.question = market.question();
        snapshot.options = List.of(new Option(0, market.a()), new Option(1, market.b()));
        snapshot.correctOption = round.phase().equals("RESULT") ? round.result() : null;
        snapshot.betA = bets[0];
        snapshot.betB = bets[1];
        snapshot.betRevisionA = revisions[0];
        snapshot.betRevisionB = revisions[1];
        snapshot.pool = stats == null ? null : stats.amountA() + stats.amountB();
        snapshot.allowChange = market.change();
        snapshot.minBet = market.min();
        snapshot.maxBet = market.max();
        snapshot.marketStats = stats;
        // Keep the original clock read before the preset-outcome query.
        var serverNow = repository.dbNow();
        snapshot.presetOutcomeEnabled = Boolean.TRUE.equals(db.queryForObject("SELECT preset_outcome IS NOT NULL FROM event_version_market_settings WHERE stage_id=?", Boolean.class, round.stageId()));
        snapshot.marketVideoAvailable = video != null;
        snapshot.marketVideoStarted = videoStarted;
        snapshot.marketVideoId = player == null && videoStarted ? video : null;
        return snapshot.toView(serverNow, available);
    }
}
