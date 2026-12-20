package com.cards.modules.games.engine;

import com.cards.modules.games.engine.modes.QuizMode;
import com.cards.modules.games.model.LobbyModels;
import com.cards.modules.games.persistence.PlayRepository;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.PreparedStatementCreator;
import org.springframework.jdbc.core.ResultSetExtractor;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.mockito.Mockito.*;

class QuizSelectionQueryCountPostgresTest extends LobbyPostgresFixture {
    @Test
    void checksSelectionsWithBoundedQueries() {
        var lobby = openPublishedRoom();
        lobbies.join(new LobbyModels.JoinRequest(lobby.code(), "Игрок", null), UUID.randomUUID(), joinSecret());
        var round = play.start(lobby.id(), owner);
        UUID question = db.queryForObject("SELECT question_id FROM game_rounds WHERE id=?", UUID.class, round.roundId());
        JdbcTemplate counted = spy(db);
        var mode = new QuizMode(null, counted, new PlayRepository(counted, null), null);
        clearInvocations(counted);
        assertThat(mode.checkSelection(question, List.of(1))).isTrue();
        long queries = mockingDetails(counted).getInvocations().stream()
            .filter(call -> call.getMethod().getName().equals("query"))
            .filter(call -> {
                var types = call.getMethod().getParameterTypes();
                return (types.length == 3 && types[0] == PreparedStatementCreator.class)
                    || (types.length == 2 && types[0] == String.class && types[1] == ResultSetExtractor.class);
            }).count();
        System.out.printf("Quiz selection: %d JDBC queries%n", queries);
        assertThat(queries).isEqualTo(2);
        assertThat(mode.checkSelection(question, List.of(0))).isFalse();
        assertThatExceptionOfType(LobbyException.class).isThrownBy(() -> mode.checkSelection(question, List.of(42)));
        assertThatExceptionOfType(LobbyException.class).isThrownBy(() -> mode.checkSelection(question, List.of(0, 1)));

        db.update("UPDATE event_version_questions SET answer_rule='ALL' WHERE id=?", question);
        db.update("UPDATE event_version_options SET correct=true WHERE question_id=? AND position=0", question);
        assertThat(mode.checkSelection(question, List.of(0, 1))).isTrue();
        assertThat(mode.checkSelection(question, List.of(1))).isFalse();
    }
}
