package com.cards.modules.games.engine;

import com.cards.modules.games.model.LobbyModels;
import com.cards.modules.games.model.GameModels;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.PreparedStatementCreator;
import org.springframework.jdbc.core.ResultSetExtractor;
import org.springframework.orm.jpa.SharedEntityManagerCreator;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.mockingDetails;
import static org.mockito.Mockito.spy;

/** Counts JdbcTemplate executions in an isolated database, not Hibernate or transaction commands. */
class PlayViewQueryCountPostgresTest extends LobbyPostgresFixture {
    @Test
    void countsMarketViewQueriesForHostAndPlayer() {
        UUID event = UUID.randomUUID();
        var settings = new GameModels.MarketSettings("Что произойдёт?", "Да", "Нет", 60, 1, 100,
            true, false, "NONE", 0, "NONE", 0, null, 1);
        games.save(event, owner, new GameModels.SaveRequest("Игра", 0L,
            List.of(new GameModels.Stage(UUID.randomUUID(), "MARKET", "Прогноз", null, null, settings)), 100));
        var lobby = lobbies.open(event, owner);
        var guest = lobbies.join(new LobbyModels.JoinRequest(lobby.code(), "Анна", null), UUID.randomUUID(), joinSecret());
        var round = play.start(lobby.id(), owner);
        makeRoundReady(lobby.id(), round.roundId());
        play.bet(lobby.id(), guest.token(), round.roundId(), 0, 40, 0);

        JdbcTemplate counted = spy(db);
        var entityManager = SharedEntityManagerCreator.createSharedEntityManager(entityManagerFactory.getObject());
        var reader = new PlayService(counted, new JsonMapper(), transactionManager, entityManager);
        clearInvocations(counted);
        var playerView = reader.guestView(lobby.id(), guest.token());
        System.out.printf("Guest MARKET OPEN view: %d JDBC queries%n", queryCount(counted));
        assertThat(playerView.phase()).isEqualTo("OPEN");
        assertThat(playerView.betA()).isEqualTo(40);
        assertThat(playerView.marketStats()).isNull();
        assertThat(queryCount(counted)).isEqualTo(15);

        clearInvocations(counted);
        var hostView = reader.hostView(lobby.id(), owner);
        System.out.printf("Host MARKET OPEN view: %d JDBC queries%n", queryCount(counted));
        assertThat(hostView.phase()).isEqualTo("OPEN");
        assertThat(hostView.pool()).isEqualTo(40);
        assertThat(queryCount(counted)).isEqualTo(13);

        db.update("UPDATE event_version_market_settings SET show_pool=true");
        clearInvocations(counted);
        assertThat(reader.guestView(lobby.id(), guest.token()).pool()).isEqualTo(40);
        assertThat(queryCount(counted)).isEqualTo(16);
    }

    @Test
    void countsGuestQuizViewQueries() {
        var lobby = openPublishedRoom();
        var first = lobbies.join(new LobbyModels.JoinRequest(lobby.code(), "Анна", null), UUID.randomUUID(), joinSecret());
        var second = lobbies.join(new LobbyModels.JoinRequest(lobby.code(), "Борис", null), UUID.randomUUID(), joinSecret());
        var round = play.start(lobby.id(), owner);
        makeRoundReady(lobby.id(), round.roundId());

        JdbcTemplate counted = spy(db);
        var entityManager = SharedEntityManagerCreator.createSharedEntityManager(entityManagerFactory.getObject());
        var reader = new PlayService(counted, new JsonMapper(), transactionManager, entityManager);

        clearInvocations(counted);
        var view = reader.guestView(lobby.id(), first.token());
        long count = queryCount(counted);
        System.out.printf("Guest QUIZ OPEN view: %d JDBC queries%n", count);
        assertThat(view.phase()).isEqualTo("OPEN");
        assertThat(view.correctOption()).isNull();
        assertThat(view.chosenOption()).isNull();
        assertThat(view.chosenOptions()).isEmpty();
        // Guard the measured count so changes are explicitly reviewed.
        assertThat(count).isEqualTo(12);

        clearInvocations(counted);
        var hostView = reader.hostView(lobby.id(), owner);
        System.out.printf("Host QUIZ OPEN view: %d JDBC queries%n", queryCount(counted));
        assertThat(hostView.phase()).isEqualTo("OPEN");
        assertThat(queryCount(counted)).isEqualTo(9);
        assertThatExceptionOfType(LobbyException.class)
            .isThrownBy(() -> reader.hostView(lobby.id(), other))
            .satisfies(error -> {
                assertThat(error.status()).isEqualTo(HttpStatus.NOT_FOUND);
                assertThat(error.getMessage()).isEqualTo("Игра не найдена");
            });
        assertThatExceptionOfType(LobbyException.class)
            .isThrownBy(() -> reader.hostView(UUID.randomUUID(), owner))
            .satisfies(error -> {
                assertThat(error.status()).isEqualTo(HttpStatus.NOT_FOUND);
                assertThat(error.getMessage()).isEqualTo("Игра не найдена");
            });

        play.answer(lobby.id(), first.token(), round.roundId(), 1);
        db.update("UPDATE game_quiz_answers SET option_positions=NULL WHERE round_id=? AND player_id=?",
            round.roundId(), first.playerId());
        var legacy = reader.guestView(lobby.id(), first.token());
        assertThat(legacy.chosenOption()).isEqualTo(1);
        assertThat(legacy.chosenOptions()).containsExactly(1);
        assertThat(legacy.correctOption()).isNull();
        assertThat(reader.hostView(lobby.id(), owner).chosenOptions()).isEmpty();

        db.update("UPDATE game_quiz_answers SET option_positions=ARRAY[0,1] WHERE round_id=? AND player_id=?",
            round.roundId(), first.playerId());
        var multiple = reader.guestView(lobby.id(), first.token());
        assertThat(multiple.chosenOption()).isEqualTo(1);
        assertThat(multiple.chosenOptions()).containsExactly(0, 1);

        db.update("UPDATE game_quiz_answers SET option_positions=ARRAY[]::integer[] WHERE round_id=? AND player_id=?",
            round.roundId(), first.playerId());
        assertThat(reader.guestView(lobby.id(), first.token()).chosenOptions()).isEmpty();

        play.answer(lobby.id(), second.token(), round.roundId(), 0);
        clearInvocations(counted);
        var result = reader.guestView(lobby.id(), first.token());
        System.out.printf("Guest QUIZ RESULT view: %d JDBC queries%n", queryCount(counted));
        assertThat(queryCount(counted)).isEqualTo(15);
        assertThat(result.phase()).isEqualTo("RESULT");
        assertThat(result.correctOption()).isEqualTo(1);
        assertThat(result.correctOptions()).containsExactly(1);
        db.update("""
            UPDATE event_version_options SET correct=true
            WHERE question_id=(SELECT question_id FROM game_rounds WHERE id=?) AND position=0
            """, round.roundId());
        var multipleCorrect = reader.guestView(lobby.id(), first.token());
        assertThat(multipleCorrect.correctOptions()).containsExactly(0, 1);
        assertThat(multipleCorrect.correctOption()).isIn(0, 1);
    }

    private long queryCount(JdbcTemplate counted) {
        return mockingDetails(counted).getInvocations().stream()
            .filter(invocation -> invocation.getMethod().getName().equals("query"))
            // Count the innermost public query overload, once per execution.
            .filter(invocation -> {
                var types = invocation.getMethod().getParameterTypes();
                return (types.length == 3 && types[0] == PreparedStatementCreator.class)
                    || (types.length == 2 && types[0] == String.class && types[1] == ResultSetExtractor.class);
            })
            .count();
    }
}
