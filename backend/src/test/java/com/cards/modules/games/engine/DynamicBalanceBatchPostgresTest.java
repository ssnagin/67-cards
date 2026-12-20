package com.cards.modules.games.engine;

import com.cards.modules.games.model.LobbyModels;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.mockito.Mockito.*;

class DynamicBalanceBatchPostgresTest extends LobbyPostgresFixture {
    @Test
    void departedPlayerStillReceivesRecordedAnswerReward() {
        var lobby = openPublishedRoom();
        var first = lobbies.join(new LobbyModels.JoinRequest(lobby.code(), "Анна", null), UUID.randomUUID(), joinSecret());
        var second = lobbies.join(new LobbyModels.JoinRequest(lobby.code(), "Борис", null), UUID.randomUUID(), joinSecret());
        UUID version = db.queryForObject("SELECT event_version_id FROM game_sessions WHERE id=?", UUID.class, lobby.id());
        db.update("UPDATE event_version_dynamic_balance SET enabled=true WHERE version_id=?", version);
        var round = play.start(lobby.id(), owner);
        makeRoundReady(lobby.id(), round.roundId());
        play.answer(lobby.id(), first.token(), round.roundId(), 1);
        lobbies.leave(lobby.id(), first.token());
        play.answer(lobby.id(), second.token(), round.roundId(), 1);
        assertThat(db.queryForObject("SELECT amount FROM game_score_entries WHERE round_id=? AND player_id=? AND kind='QUIZ'", Long.class, round.roundId(), first.playerId())).isEqualTo(127L);
        assertThat(db.queryForObject("SELECT count(*) FROM game_score_entries WHERE round_id=? AND kind='QUIZ'", Integer.class, round.roundId())).isEqualTo(2);
    }

    @Test
    void concurrentFinalAnswersAwardEachPlayerOnce() throws Exception {
        var lobby = openPublishedRoom();
        var first = lobbies.join(new LobbyModels.JoinRequest(lobby.code(), "Анна", null), UUID.randomUUID(), joinSecret());
        var second = lobbies.join(new LobbyModels.JoinRequest(lobby.code(), "Борис", null), UUID.randomUUID(), joinSecret());
        UUID version = db.queryForObject("SELECT event_version_id FROM game_sessions WHERE id=?", UUID.class, lobby.id());
        db.update("UPDATE event_version_dynamic_balance SET enabled=true WHERE version_id=?", version);
        var round = play.start(lobby.id(), owner);
        makeRoundReady(lobby.id(), round.roundId());
        var barrier = new java.util.concurrent.CyclicBarrier(2);
        try (var executor = java.util.concurrent.Executors.newFixedThreadPool(2)) {
            var one = executor.submit(() -> { barrier.await(); return play.answer(lobby.id(), first.token(), round.roundId(), 1); });
            var two = executor.submit(() -> { barrier.await(); return play.answer(lobby.id(), second.token(), round.roundId(), 1); });
            one.get(10, java.util.concurrent.TimeUnit.SECONDS);
            two.get(10, java.util.concurrent.TimeUnit.SECONDS);
        }
        assertThat(play.guestView(lobby.id(), first.token()).phase()).isEqualTo("RESULT");
        assertThat(db.queryForObject("SELECT count(*) FROM game_score_entries WHERE round_id=? AND kind='QUIZ'", Integer.class, round.roundId())).isEqualTo(2);
        assertThat(db.queryForObject("SELECT count(DISTINCT player_id) FROM game_score_entries WHERE round_id=? AND kind='QUIZ'", Integer.class, round.roundId())).isEqualTo(2);
        assertThat(db.queryForList("SELECT amount FROM game_score_entries WHERE round_id=? AND kind='QUIZ'", Long.class, round.roundId())).containsExactlyInAnyOrder(127L, 127L);
        play.answer(lobby.id(), first.token(), round.roundId(), 1);
        assertThat(db.queryForObject("SELECT count(*) FROM game_score_entries WHERE round_id=? AND kind='QUIZ'", Integer.class, round.roundId())).isEqualTo(2);
    }

    @Test
    void batchedRewardsPreserveArithmeticAndQueryOnce() {
        var lobby = openPublishedRoom();
        var first = lobbies.join(new LobbyModels.JoinRequest(lobby.code(), "Анна", null), UUID.randomUUID(), joinSecret());
        var second = lobbies.join(new LobbyModels.JoinRequest(lobby.code(), "Борис", null), UUID.randomUUID(), joinSecret());
        var third = lobbies.join(new LobbyModels.JoinRequest(lobby.code(), "Вера", null), UUID.randomUUID(), joinSecret());
        UUID version = db.queryForObject("SELECT event_version_id FROM game_sessions WHERE id=?", UUID.class, lobby.id());
        db.update("UPDATE event_version_dynamic_balance SET enabled=true WHERE version_id=?", version);
        db.update("UPDATE event_version_rank_modifiers SET leader_penalty=10,trailing_bonus=50 WHERE version_id=? AND position=1", version);
        var round = play.start(lobby.id(), owner);
        db.update("UPDATE game_round_rank_snapshot SET leader_rank=2,trailing_rank=2 WHERE round_id=? AND player_id=?", round.roundId(), second.playerId());
        db.update("UPDATE game_round_rank_snapshot SET leader_rank=3,trailing_rank=3 WHERE round_id=? AND player_id=?", round.roundId(), third.playerId());
        UUID absent = UUID.randomUUID();
        JdbcTemplate counted = spy(db);
        var balance = new DynamicBalance(counted);
        var amounts = Map.of(first.playerId(), 3L, second.playerId(), -7L, absent, 3L);

        clearInvocations(counted);
        var result = balance.rewards(lobby.id(), round.roundId(), amounts);
        long queries = mockingDetails(counted).getInvocations().stream()
            .filter(call -> call.getMethod().getName().equals("query"))
            .filter(call -> {
                var types = call.getMethod().getParameterTypes();
                return types.length == 3 && types[0] == String.class && types[1] == RowMapper.class;
            }).count();
        assertThat(queries).isEqualTo(1);
        assertThat(result).containsEntry(first.playerId(), 4L).containsEntry(second.playerId(), -7L).containsEntry(absent, 3L);
        assertThat(balance.reward(lobby.id(), round.roundId(), first.playerId(), 3)).isEqualTo(4);
        assertThat(balance.rewards(lobby.id(), round.roundId(), Map.of(first.playerId(), 100L, second.playerId(), 100L, third.playerId(), 100L)))
            .containsEntry(first.playerId(), 135L).containsEntry(second.playerId(), 112L).containsEntry(third.playerId(), 109L);

        clearInvocations(counted);
        assertThat(balance.rewards(lobby.id(), round.roundId(), Map.of(first.playerId(), 0L, second.playerId(), Long.MIN_VALUE)))
            .containsEntry(first.playerId(), 0L).containsEntry(second.playerId(), Long.MIN_VALUE);
        verifyNoInteractions(counted);
        assertThatExceptionOfType(ArithmeticException.class).isThrownBy(() ->
            balance.rewards(lobby.id(), round.roundId(), Map.of(first.playerId(), Long.MAX_VALUE)));
        assertThat(balance.rewards(lobby.id(), round.roundId(), Map.of(absent, Long.MAX_VALUE))).containsEntry(absent, Long.MAX_VALUE);

        db.update("UPDATE event_version_dynamic_balance SET enabled=false WHERE version_id=?", version);
        assertThat(balance.rewards(lobby.id(), round.roundId(), amounts)).isEqualTo(amounts);
    }
}
