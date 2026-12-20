package com.cards.modules.games.engine;

import com.cards.modules.games.model.LobbyModels;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.PreparedStatementCreator;
import org.springframework.jdbc.core.ResultSetExtractor;
import org.springframework.orm.jpa.SharedEntityManagerCreator;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.mockingDetails;
import static org.mockito.Mockito.spy;

/** Counts JdbcTemplate executions in an isolated database, not Hibernate or transaction commands. */
class PlayViewQueryCountPostgresTest extends LobbyPostgresFixture {
    @Test
    void countsGuestQuizViewQueries() {
        var lobby = openPublishedRoom();
        var first = lobbies.join(new LobbyModels.JoinRequest(lobby.code(), "Анна", null), UUID.randomUUID(), joinSecret());
        lobbies.join(new LobbyModels.JoinRequest(lobby.code(), "Борис", null), UUID.randomUUID(), joinSecret());
        var round = play.start(lobby.id(), owner);
        makeRoundReady(lobby.id(), round.roundId());

        JdbcTemplate counted = spy(db);
        var entityManager = SharedEntityManagerCreator.createSharedEntityManager(entityManagerFactory.getObject());
        var reader = new PlayService(counted, new JsonMapper(), transactionManager, entityManager);

        clearInvocations(counted);
        var view = reader.guestView(lobby.id(), first.token());
        long count = mockingDetails(counted).getInvocations().stream()
            .filter(invocation -> invocation.getMethod().getName().equals("query"))
            // Count the innermost public query overload, once per execution.
            .filter(invocation -> {
                var types = invocation.getMethod().getParameterTypes();
                return (types.length == 3 && types[0] == PreparedStatementCreator.class)
                    || (types.length == 2 && types[0] == String.class && types[1] == ResultSetExtractor.class);
            })
            .count();
        System.out.printf("Guest QUIZ OPEN view: %d JDBC queries%n", count);
        assertThat(view.phase()).isEqualTo("OPEN");
        assertThat(view.correctOption()).isNull();
        // Guard the baseline so a future reduction or increase is explicitly reviewed.
        assertThat(count).isEqualTo(14);
    }
}
