package com.cards.modules.games.engine;

import com.cards.modules.games.model.GameModels;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.mockito.Mockito.*;

/**
 * Тест пакетного чтения черновиков с рулеткой: веса, множители и настройки
 * загружаются одним запросом на таблицу и сохраняют порядок значений.
 */
class GameDraftRouletteBatchPostgresTest extends LobbyPostgresFixture {
    /** Проверяет batch-загрузку весов/множителей, 37 весов и 5 множителей для каждого черновика. */
    @Test
    void listsRouletteAcrossEventsWithoutMixingRepeatedStageIds() {
        UUID stageId = UUID.randomUUID();
        for (int i = 0; i < 10; i++) {
            var weights = new ArrayList<>(Collections.nCopies(37, 1));
            weights.set(7, i);
            var config = new GameModels.RouletteSettings(30, 1, 100, weights,
                List.of(new BigDecimal("36"), new BigDecimal("1.5"), new BigDecimal("2"), new BigDecimal("2"), new BigDecimal("2")));
            var stage = new GameModels.Stage(stageId, "ROULETTE", "Рулетка", null, null, null, null, null, config);
            games.save(UUID.randomUUID(), owner, new GameModels.SaveRequest("Игра " + i, 0L, List.of(stage)));
        }
        JdbcTemplate counted = spy(db);
        var reader = new GameDraftReader(counted);
        clearInvocations(counted);
        var drafts = reader.list(owner);
        long weightQueries = mockingDetails(counted).getInvocations().stream()
            .filter(call -> call.getMethod().getName().equals("query"))
            .filter(call -> {
                var types = call.getMethod().getParameterTypes();
                return types.length == 3 && types[0] == String.class
                    && types[1] == org.springframework.jdbc.core.RowCallbackHandler.class;
            })
            .filter(call -> call.getArgument(0) instanceof String sql && sql.contains("FROM event_draft_roulette_sectors"))
            .count();
        assertThat(weightQueries).isEqualTo(1);
        long multiplierQueries = mockingDetails(counted).getInvocations().stream()
            .filter(call -> call.getMethod().getName().equals("query"))
            .filter(call -> {
                var types = call.getMethod().getParameterTypes();
                return types.length == 3 && types[0] == String.class
                    && types[1] == org.springframework.jdbc.core.RowCallbackHandler.class;
            })
            .filter(call -> call.getArgument(0) instanceof String sql && sql.contains("FROM event_draft_roulette_multipliers"))
            .count();
        assertThat(multiplierQueries).isEqualTo(1);
        long settingsQueries = mockingDetails(counted).getInvocations().stream()
            .filter(call -> call.getMethod().getName().equals("query"))
            .filter(call -> {
                var types = call.getMethod().getParameterTypes();
                return types.length == 3 && types[0] == String.class
                    && types[1] == org.springframework.jdbc.core.RowCallbackHandler.class;
            })
            .filter(call -> call.getArgument(0) instanceof String sql && sql.contains("FROM event_draft_roulette_settings"))
            .count();
        assertThat(settingsQueries).isEqualTo(1);
        assertThat(drafts).hasSize(10).allSatisfy(draft -> {
            int expected = Integer.parseInt(draft.title().substring("Игра ".length()));
            var roulette = draft.stages().getFirst().roulette();
            assertThat(roulette.weights()).hasSize(37);
            assertThat(roulette.weights().get(7)).isEqualTo(expected);
            assertThat(roulette.multipliers()).containsExactly(new BigDecimal("36"), new BigDecimal("1.5"),
                new BigDecimal("2"), new BigDecimal("2"), new BigDecimal("2"));
        });
        UUID broken = drafts.getFirst().id();
        db.update("DELETE FROM event_draft_roulette_sectors WHERE event_id=? AND stage_id=?", broken, stageId);
        db.update("DELETE FROM event_draft_roulette_multipliers WHERE event_id=? AND stage_id=?", broken, stageId);
        db.update("DELETE FROM event_draft_roulette_settings WHERE event_id=? AND stage_id=?", broken, stageId);
        assertThatExceptionOfType(org.springframework.dao.EmptyResultDataAccessException.class)
            .isThrownBy(() -> reader.get(broken, owner));
    }
}
