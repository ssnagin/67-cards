package com.cards.modules.games.engine;

import com.cards.modules.games.model.GameModels;
import com.cards.modules.games.model.LobbyModels;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.orm.jpa.SharedEntityManagerCreator;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

/**
 * Тест расчёта рулетки на PostgreSQL: выигрыши и проигрыши десяти игроков
 * записываются одним batch-INSERT и повторное закрытие раунда не дублирует баллы.
 */
class RouletteScoreBatchPostgresTest extends LobbyPostgresFixture {
    /** Проверяет один batch-INSERT на 10 игроков, ожидаемые суммы ставок и идемпотентность settleTimed. */
    @Test
    void settlesTenPlayersOnce() {
        var weights = new ArrayList<>(Collections.nCopies(37, 0));
        weights.set(7, 1);
        var settings = new GameModels.RouletteSettings(30, 1, 1_000, weights, List.of(
            new BigDecimal("36"), new BigDecimal("1.5"), new BigDecimal("2"), new BigDecimal("2"), new BigDecimal("2")));
        var stage = new GameModels.Stage(UUID.randomUUID(), "ROULETTE", "Рулетка", null, null, null, null, null, settings);
        UUID event = UUID.randomUUID();
        games.save(event, owner, new GameModels.SaveRequest("Игра", 0L, List.of(stage), 1_000));
        var room = lobbies.open(event, owner);
        var players = new ArrayList<LobbyModels.JoinResult>();
        for (int i = 0; i < 10; i++)
            players.add(lobbies.join(new LobbyModels.JoinRequest(room.code(), "Игрок " + i, null), UUID.randomUUID(), joinSecret()));
        var round = play.start(room.id(), owner);
        makeRoundReady(room.id(), round.roundId());
        for (int i = 0; i < 10; i++)
            play.rouletteBet(room.id(), players.get(i).token(), round.roundId(), UUID.randomUUID(), i < 5 ? "NUMBER" : "BLACK", i < 5 ? 7 : null, 10);
        db.update("UPDATE game_rounds SET deadline=clock_timestamp()-interval '1 second' WHERE id=?", round.roundId());

        JdbcTemplate counted = spy(db);
        var em = SharedEntityManagerCreator.createSharedEntityManager(entityManagerFactory.getObject());
        var service = new PlayService(counted, new JsonMapper(), transactionManager, em);
        clearInvocations(counted);
        service.settleTimed(room.id());
        long inserts = mockingDetails(counted).getInvocations().stream()
            .filter(call -> call.getMethod().getName().equals("update")
                && java.util.Arrays.equals(call.getMethod().getParameterTypes(), new Class<?>[] {String.class, Object[].class}))
            .filter(call -> call.getArgument(0) instanceof String sql && sql.contains("INSERT INTO game_score_entries") && sql.contains("ON CONFLICT DO NOTHING"))
            .count();
        assertThat(inserts).isEqualTo(1);
        assertThat(db.queryForList("SELECT amount FROM game_score_entries WHERE round_id=? AND kind='ROULETTE' ORDER BY amount", Long.class, round.roundId()))
            .containsExactly(-10L, -10L, -10L, -10L, -10L, 350L, 350L, 350L, 350L, 350L);
        service.settleTimed(room.id());
        assertThat(db.queryForObject("SELECT count(*) FROM game_score_entries WHERE round_id=? AND kind='ROULETTE'", Integer.class, round.roundId())).isEqualTo(10);
    }
}
