package com.cards.modules.games.engine;

import com.cards.modules.games.model.LobbyModels;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.orm.jpa.SharedEntityManagerCreator;
import org.springframework.transaction.annotation.AnnotationTransactionAttributeSource;
import org.springframework.transaction.interceptor.TransactionInterceptor;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.mockingDetails;
import static org.mockito.Mockito.spy;

/**
 * Тест старта игры на PostgreSQL: старт отклоняется без начального баланса, начисляет
 * INITIAL только активным игрокам одним batch-INSERT и идемпотентен при повторе.
 */
class PlayStartBatchPostgresTest extends LobbyPostgresFixture {
    /** Проверяет отказ без настройки баланса, один INSERT на 30 активных игроков и пропуск ушедшего игрока. */
    @Test
    void startCreditsOnlyActivePlayersOnce() {
        var room = openPublishedRoom();
        assertThatExceptionOfType(LobbyException.class).isThrownBy(() -> play.start(room.id(), owner));
        db.update("UPDATE event_version_game_settings SET initial_balance=800 WHERE version_id=(SELECT event_version_id FROM game_sessions WHERE id=?)", room.id());
        var left = lobbies.join(new LobbyModels.JoinRequest(room.code(), "Ушедший", null), UUID.randomUUID(), joinSecret());
        lobbies.leave(room.id(), left.token());
        for (int i = 0; i < 30; i++) {
            lobbies.join(new LobbyModels.JoinRequest(room.code(), "Игрок " + i, null), UUID.randomUUID(), joinSecret());
        }

        JdbcTemplate counted = spy(db);
        var entityManager = SharedEntityManagerCreator.createSharedEntityManager(entityManagerFactory.getObject());
        var transaction = new TransactionInterceptor();
        transaction.setTransactionManager(transactionManager);
        transaction.setTransactionAttributeSource(new AnnotationTransactionAttributeSource());
        var service = transactional(new PlayService(counted, new JsonMapper(), transactionManager, entityManager), PlayService.class, transaction);
        clearInvocations(counted);
        var first = service.start(room.id(), owner);
        long inserts = mockingDetails(counted).getInvocations().stream()
            .filter(call -> call.getMethod().getName().equals("update")
                && java.util.Arrays.equals(call.getMethod().getParameterTypes(), new Class<?>[] {String.class, Object[].class}))
            .filter(call -> call.getArgument(0) instanceof String sql && sql.contains("INSERT INTO game_score_entries") && sql.contains("'INITIAL'"))
            .count();
        System.out.printf("Initial balance SQL updates for 30 active players: %d%n", inserts);
        assertThat(inserts).isEqualTo(1);
        assertThat(first.status()).isEqualTo("RUNNING");
        assertThat(service.start(room.id(), owner).roundId()).isEqualTo(first.roundId());
        assertThat(db.queryForObject("SELECT count(*) FROM game_score_entries WHERE session_id=? AND kind='INITIAL'", Integer.class, room.id())).isEqualTo(30);
        assertThat(db.queryForObject("SELECT count(*) FROM game_score_entries WHERE session_id=? AND kind='INITIAL' AND amount=800", Integer.class, room.id())).isEqualTo(30);
        assertThat(db.queryForObject("SELECT count(*) FROM game_score_entries WHERE session_id=? AND player_id=? AND kind='INITIAL'", Integer.class, room.id(), left.playerId())).isZero();
    }
}
