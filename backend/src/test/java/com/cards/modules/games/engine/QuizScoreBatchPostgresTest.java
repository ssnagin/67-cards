package com.cards.modules.games.engine;

import com.cards.modules.games.model.LobbyModels;
import java.util.ArrayList;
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
 * Тест пакетного начисления за викторину на PostgreSQL: десять ответов
 * фиксируются одним INSERT ... ON CONFLICT DO NOTHING и повтор команды идемпотентен.
 */
class QuizScoreBatchPostgresTest extends LobbyPostgresFixture {
    /** Проверяет один batch-INSERT на 10 игроков, одинаковое начисление и отсутствие дублей при повторе ответа. */
    @Test
    void awardsTenAnswersOnce() {
        var lobby = openPublishedRoom();
        var players = new ArrayList<LobbyModels.JoinResult>();
        for (int i = 0; i < 10; i++)
            players.add(lobbies.join(new LobbyModels.JoinRequest(lobby.code(), "Игрок " + i, null), UUID.randomUUID(), joinSecret()));
        var round = play.start(lobby.id(), owner);
        makeRoundReady(lobby.id(), round.roundId());
        for (int i = 0; i < 9; i++) play.answer(lobby.id(), players.get(i).token(), round.roundId(), 1);

        JdbcTemplate counted = spy(db);
        var em = SharedEntityManagerCreator.createSharedEntityManager(entityManagerFactory.getObject());
        var tx = new TransactionInterceptor();
        tx.setTransactionManager(transactionManager);
        tx.setTransactionAttributeSource(new AnnotationTransactionAttributeSource());
        var service = transactional(new PlayService(counted, new JsonMapper(), transactionManager, em), PlayService.class, tx);
        clearInvocations(counted);
        assertThat(service.answer(lobby.id(), players.get(9).token(), round.roundId(), 1).phase()).isEqualTo("RESULT");
        long inserts = mockingDetails(counted).getInvocations().stream()
            .filter(call -> call.getMethod().getName().equals("update")
                && java.util.Arrays.equals(call.getMethod().getParameterTypes(), new Class<?>[] {String.class, Object[].class}))
            .filter(call -> call.getArgument(0) instanceof String sql && sql.contains("INSERT INTO game_score_entries") && sql.contains("ON CONFLICT DO NOTHING"))
            .count();
        System.out.printf("Quiz score inserts for 10 players: %d%n", inserts);
        assertThat(inserts).isEqualTo(1);
        assertThat(db.queryForList("SELECT amount FROM game_score_entries WHERE round_id=? AND kind='QUIZ'", Long.class, round.roundId()))
            .hasSize(10).allMatch(amount -> amount == 100L);
        service.answer(lobby.id(), players.get(9).token(), round.roundId(), 1);
        assertThat(db.queryForObject("SELECT count(*) FROM game_score_entries WHERE round_id=? AND kind='QUIZ'", Integer.class, round.roundId())).isEqualTo(10);
    }
}
