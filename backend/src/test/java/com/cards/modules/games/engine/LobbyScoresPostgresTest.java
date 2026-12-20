package com.cards.modules.games.engine;

import com.cards.modules.games.model.play.*;

import com.cards.modules.games.model.LobbyModels;

import com.cards.modules.games.model.GameModels;

import com.cards.modules.games.api.*;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class LobbyScoresPostgresTest extends LobbyPostgresFixture {
    @Test
    void manualAdjustmentsAreAuditedAndIdempotent() {
        var lobby = openPublishedRoom();
        var guest = lobbies.join(new LobbyModels.JoinRequest(lobby.code(), "Анна", null), UUID.randomUUID(), joinSecret());
        play.start(lobby.id(), owner);
        UUID command = UUID.randomUUID();
        play.adjust(lobby.id(), owner, command, guest.playerId(), 75, "  Исправление  ");
        play.adjust(lobby.id(), owner, command, guest.playerId(), 75, "Исправление");
        assertThat(play.guestView(lobby.id(), guest.token()).scores()).singleElement().satisfies(score -> assertThat(score.balance()).isEqualTo(75));
        assertThat(play.adjustments(lobby.id(), owner)).singleElement().satisfies(entry -> {
            assertThat(entry.authorId()).isEqualTo(owner);
            assertThat(entry.reason()).isEqualTo("Исправление");
        });
        assertThatExceptionOfType(LobbyException.class).isThrownBy(() -> play.adjust(lobby.id(), owner, command, guest.playerId(), 76, "Исправление"));
        assertThatExceptionOfType(LobbyException.class).isThrownBy(() -> play.adjust(lobby.id(), other, UUID.randomUUID(), guest.playerId(), 1, "Ошибка"));
        assertThatExceptionOfType(LobbyException.class).isThrownBy(() -> play.adjust(lobby.id(), owner, UUID.randomUUID(), guest.playerId(), 0, "Ошибка"));
        play.adjust(lobby.id(), owner, UUID.randomUUID(), guest.playerId(), -10, "Возврат");
        assertThat(play.adjustments(lobby.id(), owner)).hasSize(2);
    }

    @Test
    void concurrentRetriesOfAdjustmentApplyOnce() throws Exception {
        var lobby = openPublishedRoom();
        var guest = lobbies.join(new LobbyModels.JoinRequest(lobby.code(), "Анна", null), UUID.randomUUID(), joinSecret());
        play.start(lobby.id(), owner);
        UUID command = UUID.randomUUID();
        var gate = new CyclicBarrier(2);
        try (var executor = Executors.newFixedThreadPool(2)) {
            var first = executor.submit(() -> { gate.await(10, TimeUnit.SECONDS); return play.adjust(lobby.id(), owner, command, guest.playerId(), 42, "Коррекция"); });
            var second = executor.submit(() -> { gate.await(10, TimeUnit.SECONDS); return play.adjust(lobby.id(), owner, command, guest.playerId(), 42, "Коррекция"); });
            first.get(10, TimeUnit.SECONDS);
            second.get(10, TimeUnit.SECONDS);
        }
        assertThat(play.adjustments(lobby.id(), owner)).hasSize(1);
        assertThat(play.guestView(lobby.id(), guest.token()).scores()).singleElement().satisfies(score -> assertThat(score.balance()).isEqualTo(42));
    }

    @Test
    void hibernateRankSnapshotPreservesTiesAndIsIdempotent() {
        var lobby = openPublishedRoom();
        var request = new LobbyModels.JoinRequest(lobby.code(), "Игрок", null);
        var first = lobbies.join(request, UUID.randomUUID(), joinSecret());
        var second = lobbies.join(request, UUID.randomUUID(), joinSecret());
        var third = lobbies.join(request, UUID.randomUUID(), joinSecret());
        var round = play.start(lobby.id(), owner);
        play.adjust(lobby.id(), owner, UUID.randomUUID(), first.playerId(), 100, "Баллы");
        play.adjust(lobby.id(), owner, UUID.randomUUID(), second.playerId(), 100, "Баллы");
        db.update("DELETE FROM game_round_rank_snapshot WHERE round_id=?", round.roundId());

        var em = org.springframework.orm.jpa.SharedEntityManagerCreator.createSharedEntityManager(entityManagerFactory.getObject());
        var ranks = new com.cards.modules.games.persistence.RankingSnapshotRepository(em);
        var tx = new org.springframework.transaction.support.TransactionTemplate(transactionManager);
        tx.executeWithoutResult(status -> {
            db.queryForObject("SELECT id FROM game_sessions WHERE id=? FOR UPDATE", UUID.class, lobby.id());
            ranks.snapshot(lobby.id(), round.roundId());
            ranks.snapshot(lobby.id(), round.roundId());
        });
        assertThat(db.queryForObject("SELECT leader_rank FROM game_round_rank_snapshot WHERE round_id=? AND player_id=?", Integer.class, round.roundId(), first.playerId())).isEqualTo(1);
        assertThat(db.queryForObject("SELECT leader_rank FROM game_round_rank_snapshot WHERE round_id=? AND player_id=?", Integer.class, round.roundId(), second.playerId())).isEqualTo(1);
        assertThat(db.queryForObject("SELECT leader_rank FROM game_round_rank_snapshot WHERE round_id=? AND player_id=?", Integer.class, round.roundId(), third.playerId())).isEqualTo(3);
        assertThat(db.queryForObject("SELECT trailing_rank FROM game_round_rank_snapshot WHERE round_id=? AND player_id=?", Integer.class, round.roundId(), third.playerId())).isEqualTo(1);
        assertThat(db.queryForObject("SELECT count(*) FROM game_round_rank_snapshot WHERE round_id=?", Integer.class, round.roundId())).isEqualTo(3);
    }

    @Test
    void rankSnapshotAndLeaderDrawAreAtomicAndRepeatable() {
        var lobby = openPublishedRoom();
        var request = new LobbyModels.JoinRequest(lobby.code(), "Игрок", null);
        var first = lobbies.join(request, UUID.randomUUID(), joinSecret());
        var second = lobbies.join(request, UUID.randomUUID(), joinSecret());
        UUID version = db.queryForObject("SELECT event_version_id FROM game_sessions WHERE id=?", UUID.class, lobby.id());
        db.update("UPDATE event_version_dynamic_balance SET enabled=true,reduction_enabled=true,lead_threshold_percent=50,reduction_faces=6 WHERE version_id=?", version);
        var round = play.start(lobby.id(), owner);
        play.adjust(lobby.id(), owner, UUID.randomUUID(), first.playerId(), 100, "Коррекция во время раунда");
        makeRoundReady(lobby.id(), round.roundId());
        assertThat(play.answer(lobby.id(), first.token(), round.roundId(), 1).leaderDraw()).isNull();
        var result = play.answer(lobby.id(), second.token(), round.roundId(), 1);
        assertThat(result.leaderDraw()).isNotNull().satisfies(draw -> {
            assertThat(draw.playerId()).isEqualTo(first.playerId());
            assertThat(draw.applied()).isTrue();
            assertThat(draw.balanceBefore()).isEqualTo(227);
            assertThat(draw.balanceAfter()).isEqualTo(113);
        });
        assertThat(result.scores()).filteredOn(score -> score.id().equals(second.playerId())).singleElement().satisfies(score -> assertThat(score.balance()).isEqualTo(127));
        assertThat(play.answer(lobby.id(), second.token(), round.roundId(), 1).leaderDraw()).isEqualTo(result.leaderDraw());
        assertThat(db.queryForObject("SELECT count(*) FROM game_leader_draws WHERE round_id=?", Integer.class, round.roundId())).isEqualTo(1);
        assertThat(db.queryForObject("SELECT count(*) FROM game_score_entries WHERE round_id=? AND kind='LEADER_DRAW'", Integer.class, round.roundId())).isEqualTo(1);
    }

    @Test
    void leaderDrawRequiresAUniqueLeaderAboveTheThreshold() {
        var lobby = openPublishedRoom();
        var request = new LobbyModels.JoinRequest(lobby.code(), "Игрок", null);
        var first = lobbies.join(request, UUID.randomUUID(), joinSecret());
        var second = lobbies.join(request, UUID.randomUUID(), joinSecret());
        UUID version = db.queryForObject("SELECT event_version_id FROM game_sessions WHERE id=?", UUID.class, lobby.id());
        db.update("UPDATE event_version_dynamic_balance SET enabled=true,reduction_enabled=true,lead_threshold_percent=100,reduction_faces=6 WHERE version_id=?", version);
        var round = play.start(lobby.id(), owner);
        play.adjust(lobby.id(), owner, UUID.randomUUID(), first.playerId(), 200, "Проверка порога");
        play.adjust(lobby.id(), owner, UUID.randomUUID(), second.playerId(), 100, "Проверка порога");
        makeRoundReady(lobby.id(), round.roundId());
        play.answer(lobby.id(), first.token(), round.roundId(), 0);
        var result = play.answer(lobby.id(), second.token(), round.roundId(), 0);
        assertThat(result.leaderDraw()).isNull(); // Exactly 100% is not above the configured threshold.
        assertThat(db.queryForObject("SELECT count(*) FROM game_leader_draws WHERE round_id=?", Integer.class, round.roundId())).isZero();
    }

    @Test
    void leaderDrawSkipsTiesAndNonpositiveSecondPlace() {
        var lobby = openPublishedRoom();
        var request = new LobbyModels.JoinRequest(lobby.code(), "Игрок", null);
        var first = lobbies.join(request, UUID.randomUUID(), joinSecret());
        var second = lobbies.join(request, UUID.randomUUID(), joinSecret());
        UUID version = db.queryForObject("SELECT event_version_id FROM game_sessions WHERE id=?", UUID.class, lobby.id());
        db.update("UPDATE event_version_dynamic_balance SET enabled=true,reduction_enabled=true,lead_threshold_percent=0,reduction_faces=6 WHERE version_id=?", version);
        var round = play.start(lobby.id(), owner);
        play.adjust(lobby.id(), owner, UUID.randomUUID(), first.playerId(), 100, "Проверка второго места");
        new DynamicBalance(db).draw(lobby.id(), round.roundId());
        assertThat(db.queryForObject("SELECT count(*) FROM game_leader_draws WHERE round_id=?", Integer.class, round.roundId())).isZero();
        play.adjust(lobby.id(), owner, UUID.randomUUID(), second.playerId(), 100, "Проверка ничьей");
        new DynamicBalance(db).draw(lobby.id(), round.roundId());
        assertThat(db.queryForObject("SELECT count(*) FROM game_leader_draws WHERE round_id=?", Integer.class, round.roundId())).isZero();
        assertThat(db.queryForObject("SELECT count(*) FROM game_score_entries WHERE round_id=? AND kind='LEADER_DRAW'", Integer.class, round.roundId())).isZero();
    }

    @Test
    void leaderDrawCanRunWithoutRankModifiers() {
        var lobby = openPublishedRoom();
        var request = new LobbyModels.JoinRequest(lobby.code(), "Игрок", null);
        var first = lobbies.join(request, UUID.randomUUID(), joinSecret());
        var second = lobbies.join(request, UUID.randomUUID(), joinSecret());
        UUID version = db.queryForObject("SELECT event_version_id FROM game_sessions WHERE id=?", UUID.class, lobby.id());
        db.update("UPDATE event_version_dynamic_balance SET enabled=false,reduction_enabled=true,lead_threshold_percent=50,reduction_faces=6 WHERE version_id=?", version);
        var round = play.start(lobby.id(), owner);
        play.adjust(lobby.id(), owner, UUID.randomUUID(), first.playerId(), 200, "Проверка кубика");
        play.adjust(lobby.id(), owner, UUID.randomUUID(), second.playerId(), 100, "Проверка кубика");
        makeRoundReady(lobby.id(), round.roundId());
        play.answer(lobby.id(), first.token(), round.roundId(), 0);
        var result = play.answer(lobby.id(), second.token(), round.roundId(), 0);
        assertThat(result.leaderDraw()).isNotNull().satisfies(draw -> {
            assertThat(draw.applied()).isTrue();
            assertThat(draw.balanceBefore()).isEqualTo(200);
            assertThat(draw.balanceAfter()).isEqualTo(100);
        });
    }

    @Test
    void resultExposesServerRecordedNegativeChange() {
        UUID event = UUID.randomUUID();
        var stage = new GameModels.Stage(UUID.randomUUID(), "QUIZ", "Викторина", "astronomy", new GameModels.QuizSettings(30, 100, 0, 25), null);
        games.save(event, owner, new GameModels.SaveRequest("Игра", 0L, List.of(stage)));
        var lobby = lobbies.open(event, owner);
        var guest = lobbies.join(new LobbyModels.JoinRequest(lobby.code(), "Анна", null), UUID.randomUUID(), joinSecret());
        var round = play.start(lobby.id(), owner);
        makeRoundReady(lobby.id(), round.roundId());
        var result = play.answer(lobby.id(), guest.token(), round.roundId(), 0);
        assertThat(result.scores()).singleElement().satisfies(score -> {
            assertThat(score.change()).isEqualTo(-25);
            assertThat(score.balance()).isEqualTo(-25);
        });
        assertThat(play.guestView(lobby.id(), guest.token()).scores()).isEqualTo(result.scores());
    }
}
