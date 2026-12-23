package com.cards.modules.games.engine;

import com.cards.modules.games.model.GameModels;
import com.cards.modules.games.model.LobbyModels;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.orm.jpa.SharedEntityManagerCreator;
import org.springframework.transaction.annotation.AnnotationTransactionAttributeSource;
import org.springframework.transaction.interceptor.TransactionInterceptor;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

/**
 * Тест расчёта рынка на PostgreSQL: штраф для десяти не поставивших игроков
 * записывается одним INSERT ... ON CONFLICT DO NOTHING и повтор resolve идемпотентен.
 */
class MarketScoreBatchPostgresTest extends LobbyPostgresFixture {
    /** Проверяет один batch-INSERT на 10 игроков, штраф -5 каждому и отсутствие дублей при повторном resolve. */
    @Test
    void settlesTenNonBettorsOnce() {
        UUID event = UUID.randomUUID();
        var config = new GameModels.MarketSettings("Событие?", "Да", "Нет", 60, 1, 100, true, true, "NONE", 0, "PENALTY", 5, null);
        var stage = new GameModels.Stage(UUID.randomUUID(), "MARKET", "Прогноз", null, null, config);
        games.save(event, owner, new GameModels.SaveRequest("Игра", 0L, List.of(stage), 100));
        var lobby = lobbies.open(event, owner);
        for (int i = 0; i < 10; i++)
            lobbies.join(new LobbyModels.JoinRequest(lobby.code(), "Игрок " + i, null), UUID.randomUUID(), joinSecret());
        var round = play.start(lobby.id(), owner);
        makeRoundReady(lobby.id(), round.roundId());
        assertThat(play.closeRound(lobby.id(), owner, round.roundId()).phase()).isEqualTo("AWAIT_RESULT");

        JdbcTemplate counted = spy(db);
        var em = SharedEntityManagerCreator.createSharedEntityManager(entityManagerFactory.getObject());
        var tx = new TransactionInterceptor();
        tx.setTransactionManager(transactionManager);
        tx.setTransactionAttributeSource(new AnnotationTransactionAttributeSource());
        var service = transactional(new PlayService(counted, new JsonMapper(), transactionManager, em), PlayService.class, tx);
        clearInvocations(counted);
        assertThat(service.resolve(lobby.id(), owner, round.roundId(), 0).phase()).isEqualTo("RESULT");
        long inserts = mockingDetails(counted).getInvocations().stream()
            .filter(call -> call.getMethod().getName().equals("update")
                && java.util.Arrays.equals(call.getMethod().getParameterTypes(), new Class<?>[] {String.class, Object[].class}))
            .filter(call -> call.getArgument(0) instanceof String sql && sql.contains("INSERT INTO game_score_entries") && sql.contains("ON CONFLICT DO NOTHING"))
            .count();
        assertThat(inserts).isEqualTo(1);
        assertThat(db.queryForList("SELECT amount FROM game_score_entries WHERE round_id=? AND kind='MARKET'", Long.class, round.roundId()))
            .hasSize(10).allMatch(amount -> amount == -5L);
        service.resolve(lobby.id(), owner, round.roundId(), 0);
        assertThat(db.queryForObject("SELECT count(*) FROM game_score_entries WHERE round_id=? AND kind='MARKET'", Integer.class, round.roundId())).isEqualTo(10);
    }
}
