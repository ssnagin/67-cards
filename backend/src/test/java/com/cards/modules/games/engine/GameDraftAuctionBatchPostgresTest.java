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
 * Тест пакетного чтения черновиков с аукционом: лоты и настройки загружаются
 * одним запросом на таблицу без смешивания одинаковых stage_id разных событий.
 */
class GameDraftAuctionBatchPostgresTest extends LobbyPostgresFixture {
    /** Проверяет один batch-запрос лотов/настроек, корректную привязку к событиям и ошибку при отсутствии настроек. */
    @Test
    void listsAuctionsAcrossEventsWithoutMixingRepeatedStageIds() {
        UUID stageId = UUID.randomUUID();
        for (int i = 0; i < 10; i++) {
            var lot = new GameModels.AuctionLot(UUID.randomUUID(), "Лот " + i, "", "Приз", i);
            var stage = new GameModels.Stage(stageId, "AUCTION", "Аукцион", null, null, null, null,
                new GameModels.AuctionSettings(30, 1, 0, List.of(lot)));
            games.save(UUID.randomUUID(), owner, new GameModels.SaveRequest("Игра " + i, 0L, List.of(stage)));
        }
        var otherStage = new GameModels.Stage(stageId, "AUCTION", "Аукцион", null, null, null, null,
            new GameModels.AuctionSettings(30, 1, 0, List.of(new GameModels.AuctionLot(UUID.randomUUID(), "Чужой лот", "", "Приз", 1))));
        games.save(UUID.randomUUID(), other, new GameModels.SaveRequest("Чужая игра", 0L, List.of(otherStage)));
        JdbcTemplate counted = spy(db);
        var reader = new GameDraftReader(counted);
        clearInvocations(counted);
        var drafts = reader.list(owner);
        long lotsQueries = mockingDetails(counted).getInvocations().stream()
            .filter(call -> call.getMethod().getName().equals("query"))
            .filter(call -> {
                var types = call.getMethod().getParameterTypes();
                return types.length == 3 && types[0] == String.class && types[1] == RowCallbackHandler.class;
            })
            .filter(call -> call.getArgument(0) instanceof String sql && sql.contains("FROM event_draft_auction_lots"))
            .count();
        assertThat(lotsQueries).isEqualTo(1);
        long settingsQueries = mockingDetails(counted).getInvocations().stream()
            .filter(call -> call.getMethod().getName().equals("query"))
            .filter(call -> {
                var types = call.getMethod().getParameterTypes();
                return types.length == 3 && types[0] == String.class && types[1] == RowCallbackHandler.class;
            })
            .filter(call -> call.getArgument(0) instanceof String sql && sql.contains("FROM event_draft_auction_settings"))
            .count();
        assertThat(settingsQueries).isEqualTo(1);
        assertThat(drafts).hasSize(10).allSatisfy(draft -> {
            String suffix = draft.title().substring("Игра ".length());
            assertThat(draft.stages()).singleElement().satisfies(stage ->
                assertThat(stage.auction().lots()).singleElement().satisfies(lot -> assertThat(lot.title()).isEqualTo("Лот " + suffix)));
        });
        UUID brokenEvent = drafts.getFirst().id();
        db.update("DELETE FROM event_draft_auction_lots WHERE event_id=? AND stage_id=?", brokenEvent, stageId);
        db.update("DELETE FROM event_draft_auction_settings WHERE event_id=? AND stage_id=?", brokenEvent, stageId);
        assertThatExceptionOfType(org.springframework.dao.EmptyResultDataAccessException.class)
            .isThrownBy(() -> reader.get(brokenEvent, owner));
    }
}
