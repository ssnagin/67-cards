package com.cards.modules.games.engine;

import com.cards.modules.games.model.GameModels;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowCallbackHandler;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.mockito.Mockito.*;

/**
 * Тест пакетного чтения черновиков с кейсом: секторы и настройки загружаются
 * batch-запросами и не смешиваются при повторяющихся stage_id.
 */
class GameDraftCaseBatchPostgresTest extends LobbyPostgresFixture {
    /** Проверяет один запрос секторов/настроек, корректный launchMode и ошибку при отсутствии настроек. */
    @Test
    void listsCasesAcrossEventsWithoutMixingRepeatedStageIds() {
        UUID stageId = UUID.randomUUID();
        for (int i = 0; i < 10; i++) {
            var sector = new GameModels.CaseSector(UUID.randomUUID(), "Сектор " + i, 1, "POINTS", (long) i, null, null);
            var stage = new GameModels.Stage(stageId, "CASE", "Кейс", null, null, null, null, null, null,
                new GameModels.CaseSettings("HOST", List.of(sector)));
            games.save(UUID.randomUUID(), owner, new GameModels.SaveRequest("Игра " + i, 0L, List.of(stage)));
        }
        var otherSector = new GameModels.CaseSector(UUID.randomUUID(), "Чужой сектор", 1, "POINTS", 1L, null, null);
        var otherStage = new GameModels.Stage(stageId, "CASE", "Кейс", null, null, null, null, null, null,
            new GameModels.CaseSettings("HOST", List.of(otherSector)));
        games.save(UUID.randomUUID(), other, new GameModels.SaveRequest("Чужая игра", 0L, List.of(otherStage)));

        JdbcTemplate counted = spy(db);
        var reader = new GameDraftReader(counted);
        clearInvocations(counted);
        var drafts = reader.list(owner);
        long sectorQueries = mockingDetails(counted).getInvocations().stream()
            .filter(call -> call.getMethod().getName().equals("query"))
            .filter(call -> {
                var types = call.getMethod().getParameterTypes();
                return types.length == 3 && types[0] == String.class && types[1] == RowCallbackHandler.class;
            })
            .filter(call -> call.getArgument(0) instanceof String sql && sql.contains("FROM event_draft_case_sectors"))
            .count();
        assertThat(sectorQueries).isEqualTo(1);
        long settingsQueries = mockingDetails(counted).getInvocations().stream()
            .filter(call -> call.getMethod().getName().equals("query"))
            .filter(call -> {
                var types = call.getMethod().getParameterTypes();
                return types.length == 3 && types[0] == String.class && types[1] == RowCallbackHandler.class;
            })
            .filter(call -> call.getArgument(0) instanceof String sql && sql.contains("FROM event_draft_case_settings"))
            .count();
        assertThat(settingsQueries).isEqualTo(1);
        assertThat(drafts).hasSize(10).allSatisfy(draft -> {
            String suffix = draft.title().substring("Игра ".length());
            assertThat(draft.stages()).singleElement().satisfies(stage -> {
                assertThat(stage.caseSettings().launchMode()).isEqualTo("HOST");
                assertThat(stage.caseSettings().sectors()).singleElement().satisfies(sector ->
                    assertThat(sector.title()).isEqualTo("Сектор " + suffix));
            });
        });
        UUID broken = drafts.getFirst().id();
        db.update("DELETE FROM event_draft_case_sectors WHERE event_id=? AND stage_id=?", broken, stageId);
        assertThat(reader.get(broken, owner).stages().getFirst().caseSettings().sectors()).isEmpty();
        db.update("DELETE FROM event_draft_case_settings WHERE event_id=? AND stage_id=?", broken, stageId);
        assertThatExceptionOfType(org.springframework.dao.EmptyResultDataAccessException.class)
            .isThrownBy(() -> reader.get(broken, owner));
    }
}
