package com.cards.modules.games.engine;

import com.cards.modules.games.model.GameModels;
import com.cards.modules.games.model.LobbyModels;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.orm.jpa.SharedEntityManagerCreator;
import org.springframework.transaction.annotation.AnnotationTransactionAttributeSource;
import org.springframework.transaction.interceptor.TransactionInterceptor;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

/**
 * PostgreSQL-тесты кейса: процент от баланса, идемпотентность результата и ранговые модификаторы для десяти игроков.
 */
class CaseScoreBatchPostgresTest extends LobbyPostgresFixture {
    /** Проверяет сценарий: процент сектор читает каждый игроки баланс. */
    @Test
    void percentSectorReadsEachPlayersBalance() {
        var sector = new GameModels.CaseSector(UUID.randomUUID(), "Процент", 1, "PERCENT", null, 10, 10);
        var stage = new GameModels.Stage(UUID.randomUUID(), "CASE", "Кейс", null, null, null, null, null, null, new GameModels.CaseSettings("HOST", List.of(sector)));
        UUID event = UUID.randomUUID();
        games.save(event, owner, new GameModels.SaveRequest("Игра", 0L, List.of(stage), 1_000));
        var room = lobbies.open(event, owner);
        var players = new java.util.ArrayList<LobbyModels.JoinResult>();
        for (int i = 0; i < 10; i++)
            players.add(lobbies.join(new LobbyModels.JoinRequest(room.code(), "Игрок " + i, null), UUID.randomUUID(), joinSecret()));
        var round = play.start(room.id(), owner);
        play.adjust(room.id(), owner, UUID.randomUUID(), players.getFirst().playerId(), 100, "Проверка процента");
        JdbcTemplate counted = spy(db);
        var em = SharedEntityManagerCreator.createSharedEntityManager(entityManagerFactory.getObject());
        var tx = new TransactionInterceptor();
        tx.setTransactionManager(transactionManager);
        tx.setTransactionAttributeSource(new AnnotationTransactionAttributeSource());
        var service = transactional(new PlayService(counted, new JsonMapper(), transactionManager, em), PlayService.class, tx);
      /** Проверяет сценарий: clear Invocations. */
        clearInvocations(counted);
        var result = service.spinCase(room.id(), owner, round.roundId());
        long balanceQueries = mockingDetails(counted).getInvocations().stream()
            .filter(call -> call.getMethod().getName().equals("queryForObject")
                && java.util.Arrays.equals(call.getMethod().getParameterTypes(), new Class<?>[] {String.class, Class.class, Object[].class}))
            .filter(call -> call.getArgument(0) instanceof String sql && sql.startsWith("SELECT coalesce(sum(amount),0) FROM game_score_entries"))
            .count();
        System.out.printf("Balance query calls: %d%n", balanceQueries);
        // The result view also reads balances with its result rows.
      /** Проверяет сценарий: проверяет что. */
        assertThat(balanceQueries).isZero();
        long groupedBalances = mockingDetails(counted).getInvocations().stream()
            .filter(call -> call.getMethod().getName().equals("query"))
            .filter(call -> {
                var types = call.getMethod().getParameterTypes();
                return types.length == 3 && types[0] == String.class
                    && types[1] == org.springframework.jdbc.core.RowCallbackHandler.class;
            })
            .filter(call -> call.getArgument(0) instanceof String sql && sql.contains("SELECT p.id, coalesce(sum(e.amount),0)"))
            .count();
      /** Проверяет сценарий: проверяет что. */
        assertThat(groupedBalances).isEqualTo(1);
      /** Проверяет сценарий: проверяет что. */
        assertThat(db.queryForList("SELECT amount FROM game_score_entries WHERE round_id=? AND kind='CASE' ORDER BY amount", Long.class, round.roundId()))
            .containsExactly(100L, 100L, 100L, 100L, 100L, 100L, 100L, 100L, 100L, 110L);
      /** Проверяет сценарий: проверяет что. */
        assertThat(result.results()).hasSize(10);
      /** Проверяет сценарий: проверяет что. */
        assertThat(result.results()).filteredOn(row -> row.playerId().equals(players.getFirst().playerId()))
            .singleElement().satisfies(row -> assertThat(row.balance()).isEqualTo(1_210L));
        var guest = play.caseGuest(room.id(), players.getFirst().token());
      /** Проверяет сценарий: проверяет что. */
        assertThat(guest.results()).isEmpty();
      /** Проверяет сценарий: проверяет что. */
        assertThat(guest.myResult().balance()).isEqualTo(1_210L);
    }

    /** Проверяет сценарий: существующий результат делает не создаёт другой баллы. */
    @Test
    void existingResultDoesNotCreateAnotherScore() {
        var sector = new GameModels.CaseSector(UUID.randomUUID(), "Приз", 1, "POINTS", 500L, null, null);
        var stage = new GameModels.Stage(UUID.randomUUID(), "CASE", "Кейс", null, null, null, null, null, null, new GameModels.CaseSettings("HOST", List.of(sector)));
        UUID event = UUID.randomUUID();
        games.save(event, owner, new GameModels.SaveRequest("Игра", 0L, List.of(stage)));
        var room = lobbies.open(event, owner);
        var first = lobbies.join(new LobbyModels.JoinRequest(room.code(), "Анна", null), UUID.randomUUID(), joinSecret());
        var second = lobbies.join(new LobbyModels.JoinRequest(room.code(), "Борис", null), UUID.randomUUID(), joinSecret());
        var round = play.start(room.id(), owner);
        UUID publishedSector = db.queryForObject("SELECT id FROM event_version_case_sectors", UUID.class);
        db.update("INSERT INTO game_case_results(round_id,player_id,sector_id,percent,base_amount,amount) VALUES (?,?,?,NULL,500,500)",
            round.roundId(), first.playerId(), publishedSector);
        play.spinCase(room.id(), owner, round.roundId());
      /** Проверяет сценарий: проверяет что. */
        assertThat(db.queryForObject("SELECT count(*) FROM game_score_entries WHERE round_id=? AND player_id=? AND kind='CASE'", Integer.class, round.roundId(), first.playerId())).isZero();
      /** Проверяет сценарий: проверяет что. */
        assertThat(db.queryForObject("SELECT amount FROM game_score_entries WHERE round_id=? AND player_id=? AND kind='CASE'", Long.class, round.roundId(), second.playerId())).isEqualTo(500L);
    }

    /** Проверяет сценарий: применяет ранг модификаторы для 10 игроки. */
    @Test
    void appliesRankModifiersForTenPlayers() {
        var sector = new GameModels.CaseSector(UUID.randomUUID(), "Приз", 1, "POINTS", 500L, null, null);
        var stage = new GameModels.Stage(UUID.randomUUID(), "CASE", "Кейс", null, null, null, null, null, null, new GameModels.CaseSettings("HOST", List.of(sector)));
        UUID event = UUID.randomUUID();
        games.save(event, owner, new GameModels.SaveRequest("Игра", 0L, List.of(stage), 1_000));
        var room = lobbies.open(event, owner);
        for (int i = 0; i < 10; i++)
            lobbies.join(new LobbyModels.JoinRequest(room.code(), "Игрок " + i, null), UUID.randomUUID(), joinSecret());
        UUID version = db.queryForObject("SELECT event_version_id FROM game_sessions WHERE id=?", UUID.class, room.id());
        db.update("UPDATE event_version_dynamic_balance SET enabled=true WHERE version_id=?", version);
        var round = play.start(room.id(), owner);

        JdbcTemplate counted = spy(db);
        var em = SharedEntityManagerCreator.createSharedEntityManager(entityManagerFactory.getObject());
        var tx = new TransactionInterceptor();
        tx.setTransactionManager(transactionManager);
        tx.setTransactionAttributeSource(new AnnotationTransactionAttributeSource());
        var service = transactional(new PlayService(counted, new JsonMapper(), transactionManager, em), PlayService.class, tx);
      /** Проверяет сценарий: clear Invocations. */
        clearInvocations(counted);
      /** Проверяет сценарий: проверяет что. */
        assertThat(service.spinCase(room.id(), owner, round.roundId()).phase()).isEqualTo("RESULT");
        long modifierQueries = mockingDetails(counted).getInvocations().stream()
            .filter(call -> call.getMethod().getName().equals("query"))
            .filter(call -> {
                var types = call.getMethod().getParameterTypes();
                return types.length == 3 && types[0] == String.class && types[1] == RowMapper.class;
            })
            .filter(call -> call.getArgument(0) instanceof String sql && sql.contains("FROM game_round_rank_snapshot r JOIN game_rounds"))
            .count();
      /** Проверяет сценарий: проверяет что. */
        assertThat(modifierQueries).isEqualTo(1);
        long scoreInserts = mockingDetails(counted).getInvocations().stream()
            .filter(call -> call.getMethod().getName().equals("update")
                && java.util.Arrays.equals(call.getMethod().getParameterTypes(), new Class<?>[] {String.class, Object[].class}))
            .filter(call -> call.getArgument(0) instanceof String sql && sql.contains("INSERT INTO game_score_entries") && sql.contains("ON CONFLICT DO NOTHING"))
            .count();
      /** Проверяет сценарий: проверяет что. */
        assertThat(scoreInserts).isEqualTo(1);
        long resultInserts = mockingDetails(counted).getInvocations().stream()
            .filter(call -> call.getMethod().getName().equals("query"))
            .filter(call -> {
                var types = call.getMethod().getParameterTypes();
                return types.length == 3 && types[0] == String.class && types[1] == RowMapper.class;
            })
            .filter(call -> call.getArgument(0) instanceof String sql && sql.contains("INSERT INTO game_case_results"))
            .count();
      /** Проверяет сценарий: проверяет что. */
        assertThat(resultInserts).isEqualTo(1);
      /** Проверяет сценарий: проверяет что. */
        assertThat(db.queryForList("SELECT amount FROM game_score_entries WHERE round_id=? AND kind='CASE'", Long.class, round.roundId()))
            .hasSize(10).allMatch(amount -> amount == 637L);
        service.spinCase(room.id(), owner, round.roundId());
      /** Проверяет сценарий: проверяет что. */
        assertThat(db.queryForObject("SELECT count(*) FROM game_score_entries WHERE round_id=? AND kind='CASE'", Integer.class, round.roundId())).isEqualTo(10);
    }
}
