package com.cards.modules.games.engine;

import com.cards.modules.games.model.play.*;

import com.cards.modules.games.scheduling.PlayDeadlineScheduler;

import com.cards.modules.games.model.LobbyModels;

import com.cards.modules.games.model.GameModels;

import com.cards.modules.games.api.*;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.setup.MockMvcBuilders.standaloneSetup;

class LobbyPostgresTest extends LobbyPostgresFixture {
    @Test
    void deletingGameRequiresOwnerAndRemovesItsLobby() {
        var lobby = openPublishedRoom();
        lobbies.join(new LobbyModels.JoinRequest(lobby.code(), "Анна", null), UUID.randomUUID(), joinSecret());
        var round = play.start(lobby.id(), owner);
        makeRoundReady(lobby.id(), round.roundId());
        UUID event = db.queryForObject("SELECT event_id FROM game_sessions WHERE id=?", UUID.class, lobby.id());
        assertThat(db.queryForObject("SELECT count(*) FROM game_rounds WHERE session_id=?", Integer.class, lobby.id())).isEqualTo(1);
        assertThatExceptionOfType(com.cards.commons.web.NotFoundException.class).isThrownBy(() -> games.delete(event, other));
        assertThat(lobbies.host(lobby.id(), owner)).isNotNull();
        games.delete(event, owner);
        assertThat(db.queryForObject("SELECT count(*) FROM game_sessions WHERE id=?", Integer.class, lobby.id())).isZero();
        assertThat(db.queryForObject("SELECT count(*) FROM session_players WHERE session_id=?", Integer.class, lobby.id())).isZero();
        assertThat(db.queryForObject("SELECT count(*) FROM game_rounds WHERE session_id=?", Integer.class, lobby.id())).isZero();
    }

    @Test
    void gameCommandJoinsJpaTransactionAndRollsBackTogetherWithJdbc() {
        var lobby = openPublishedRoom();
        var guest = lobbies.join(new LobbyModels.JoinRequest(lobby.code(), "Анна", null), UUID.randomUUID(), joinSecret());
        play.start(lobby.id(), owner);
        UUID command = UUID.randomUUID();

        var tx = new org.springframework.transaction.support.TransactionTemplate(transactionManager);
        assertThatExceptionOfType(IllegalStateException.class).isThrownBy(() -> tx.executeWithoutResult(status -> {
            play.adjust(lobby.id(), owner, command, guest.playerId(), 25, "Проверка отката");
            assertThat(db.queryForObject("SELECT count(*) FROM game_manual_adjustments WHERE id=?", Integer.class, command)).isEqualTo(1);
            throw new IllegalStateException("rollback");
        }));
        assertThat(db.queryForObject("SELECT count(*) FROM game_manual_adjustments WHERE id=?", Integer.class, command)).isZero();
        assertThat(db.queryForObject("SELECT count(*) FROM game_score_entries WHERE session_id=? AND player_id=? AND kind='MANUAL'", Integer.class, lobby.id(), guest.playerId())).isZero();
    }

    @Test
    void guestLobbyReadUsesTwoQueries() {
        var lobby = openPublishedRoom();
        var guest = lobbies.join(new LobbyModels.JoinRequest(lobby.code(), "Анна", null), UUID.randomUUID(), joinSecret());
        var counted = org.mockito.Mockito.spy(db);
        var service = new LobbyService(counted, new javax.crypto.spec.SecretKeySpec(randomBytes(), "HmacSHA256"), games);
        org.mockito.Mockito.clearInvocations(counted);
        assertThat(service.guest(lobby.id(), guest.token()).players()).hasSize(1);
        long queries = org.mockito.Mockito.mockingDetails(counted).getInvocations().stream()
            .filter(call -> call.getMethod().getName().equals("query"))
            .filter(call -> {
                var types = call.getMethod().getParameterTypes();
                return (types.length == 3 && types[0] == String.class && types[1] == org.springframework.jdbc.core.RowMapper.class)
                    || (types.length == 3 && types[0] == String.class
                        && types[1] == org.springframework.jdbc.core.ResultSetExtractor.class);
            }).count();
        assertThat(queries).isEqualTo(2);
    }

    @Test
    void signedInPlayerUsesProfileAndReconnectsWithoutDuplicate() {
        var lobby = openPublishedRoom();
        var request = new LobbyModels.AccountJoinRequest(lobby.code(), lobby.inviteId().toString());
        var first = lobbies.joinAccount(request, UUID.randomUUID(), joinSecret(), other);
        assertThat(first.session().players()).singleElement().satisfies(player -> assertThat(player.name()).isEqualTo("Игрок"));
        var reconnected = lobbies.joinAccount(request, UUID.randomUUID(), joinSecret(), other);
        assertThat(reconnected.playerId()).isEqualTo(first.playerId());
        assertThat(reconnected.session().players()).hasSize(1);
        assertThatExceptionOfType(LobbyException.class).isThrownBy(() -> lobbies.guest(lobby.id(), first.token()));
        assertThat(lobbies.guest(lobby.id(), reconnected.token()).players()).hasSize(1);
        lobbies.leave(lobby.id(), reconnected.token());
        var returned = lobbies.joinAccount(request, UUID.randomUUID(), joinSecret(), other);
        assertThat(returned.playerId()).isEqualTo(first.playerId());
        assertThat(returned.session().players()).hasSize(1);
    }

    @Test
    void accountReconnectsDuringGameWithoutLosingScore() {
        var lobby = openPublishedRoom();
        var request = new LobbyModels.AccountJoinRequest(lobby.code(), null);
        var first = lobbies.joinAccount(request, UUID.randomUUID(), joinSecret(), other);
        var round = play.start(lobby.id(), owner);
        db.update("INSERT INTO game_score_entries(session_id, player_id, round_id, kind, amount) VALUES (?, ?, ?, 'MANUAL', 42)", lobby.id(), first.playerId(), round.roundId());
        var next = lobbies.joinAccount(request, UUID.randomUUID(), joinSecret(), other);
        assertThat(next.playerId()).isEqualTo(first.playerId());
        assertThat(play.guestView(lobby.id(), next.token()).scores()).singleElement().satisfies(score -> assertThat(score.balance()).isEqualTo(42));
    }

    @Test
    void guestAndAccountsWithSameNameRemainDistinct() {
        var lobby = openPublishedRoom();
        var guest = lobbies.join(new LobbyModels.JoinRequest(lobby.code(), "Игрок", null), UUID.randomUUID(), joinSecret());
        var account = lobbies.joinAccount(new LobbyModels.AccountJoinRequest(lobby.code(), null), UUID.randomUUID(), joinSecret(), other);
        assertThat(account.playerId()).isNotEqualTo(guest.playerId());
        assertThat(account.session().players()).hasSize(2);
    }

    @Test
    void opensOnlyPublishedEventsAndReusesTheCurrentVersionsRoom() {
        UUID eventId = saveDraft();
        UUID version = games.publish(eventId, owner, 1).publishedVersionId();

        var room = lobbies.open(eventId, owner);
        assertThat(room.code()).matches("[0-9]{6}");
        assertThat(room.inviteId()).isNotNull();
        assertThat(room.status()).isEqualTo(LobbyModels.Status.LOBBY);
        assertThat(room.players()).isEmpty();
        assertThat(lobbies.open(eventId, owner)).isEqualTo(room);
        assertThat(lobbies.host(room.id(), owner)).isEqualTo(room);
        assertThat(db.queryForObject("SELECT event_version_id FROM game_sessions WHERE id=?", UUID.class, room.id()))
            .isNotEqualTo(version);

        assertThatExceptionOfType(LobbyException.class).isThrownBy(() -> lobbies.open(eventId, other))
            .satisfies(error -> assertThat(error.status()).isEqualTo(HttpStatus.NOT_FOUND));
        assertThatExceptionOfType(LobbyException.class).isThrownBy(() -> lobbies.host(room.id(), other))
            .satisfies(error -> assertThat(error.status()).isEqualTo(HttpStatus.NOT_FOUND));
    }

    @Test
    void replaysTheSameJoinAndScopesTheTokenToOneRoom() throws Exception {
        var room = openPublishedRoom();
        UUID requestId = UUID.randomUUID();
        String secret = joinSecret();
        var request = new LobbyModels.JoinRequest(room.code(), "  Анна  ", null);
        var accepted = lobbies.join(request, requestId, secret);
        assertThat(lobbies.join(request, requestId, secret)).isEqualTo(accepted);
        assertThat(accepted.session().players()).containsExactly(new LobbyModels.Player(accepted.playerId(), "Анна"));
        assertThat(lobbies.guest(room.id(), accepted.token())).isEqualTo(accepted.session());
        assertThat(db.queryForObject("SELECT token_hash FROM session_players WHERE id=?", byte[].class, accepted.playerId()))
            .isEqualTo(MessageDigest.getInstance("SHA-256").digest(accepted.token().getBytes(StandardCharsets.UTF_8)));

        assertThatExceptionOfType(LobbyException.class).isThrownBy(() -> lobbies.join(request, requestId, joinSecret()))
            .satisfies(error -> assertThat(error.status()).isEqualTo(HttpStatus.CONFLICT));
        assertThatExceptionOfType(LobbyException.class).isThrownBy(() -> lobbies.guest(room.id(), secret))
            .satisfies(error -> assertThat(error.status()).isEqualTo(HttpStatus.UNAUTHORIZED));
        lobbies.close(room.id(), owner);
        var another = openPublishedRoom();
        assertThatExceptionOfType(LobbyException.class).isThrownBy(() -> lobbies.guest(another.id(), accepted.token()))
            .satisfies(error -> assertThat(error.status()).isEqualTo(HttpStatus.UNAUTHORIZED));
    }

    @Test
    void rejectsAnInvitationFromAnotherRoom() {
        var room = openPublishedRoom();
        lobbies.close(room.id(), owner);
        var another = openPublishedRoom();
        var mismatched = new LobbyModels.JoinRequest(another.code(), "Игрок", room.inviteId().toString());
        assertThatExceptionOfType(LobbyException.class).isThrownBy(() -> lobbies.join(mismatched, UUID.randomUUID(), joinSecret()))
            .satisfies(error -> assertThat(error.status()).isEqualTo(HttpStatus.NOT_FOUND));
        assertThat(lobbies.host(another.id(), owner).players()).isEmpty();
        var valid = new LobbyModels.JoinRequest(another.code(), "Игрок", another.inviteId().toString());
        assertThat(lobbies.join(valid, UUID.randomUUID(), joinSecret()).session().id()).isEqualTo(another.id());
    }

    @Test
    void closesRoomAndAllowsAnotherEvent() {
        var room = openPublishedRoom();
        var player = lobbies.join(new LobbyModels.JoinRequest(room.code(), "Игрок", null), UUID.randomUUID(), joinSecret());
        UUID another = saveDraft();
        games.publish(another, owner, 1);
        assertThatExceptionOfType(LobbyException.class).isThrownBy(() -> lobbies.open(another, owner))
            .satisfies(error -> assertThat(error.status()).isEqualTo(HttpStatus.CONFLICT));
        assertThat(lobbies.active(owner)).hasSize(1);
        assertThatExceptionOfType(LobbyException.class).isThrownBy(() -> lobbies.close(room.id(), other))
            .satisfies(error -> assertThat(error.status()).isEqualTo(HttpStatus.NOT_FOUND));
        assertThat(lobbies.close(room.id(), owner).status()).isEqualTo(LobbyModels.Status.CLOSED);
        assertThat(lobbies.close(room.id(), owner).status()).isEqualTo(LobbyModels.Status.CLOSED);
        assertThat(lobbies.guest(room.id(), player.token()).status()).isEqualTo(LobbyModels.Status.CLOSED);
        assertThat(lobbies.guest(room.id(), player.token()).players()).isEmpty();
        assertThatExceptionOfType(LobbyException.class).isThrownBy(() -> lobbies.join(new LobbyModels.JoinRequest(room.code(), "Игрок", null), UUID.randomUUID(), joinSecret()))
            .satisfies(error -> assertThat(error.status()).isEqualTo(HttpStatus.NOT_FOUND));
        assertThat(lobbies.active(owner)).isEmpty();
        assertThat(lobbies.open(another, owner).status()).isEqualTo(LobbyModels.Status.LOBBY);
    }

    @Test
    void concurrentOpensForDifferentEventsCreateOnlyOneRoom() throws Exception {
        UUID first = saveDraft();
        UUID second = saveDraft();
        games.publish(first, owner, 1);
        games.publish(second, owner, 1);
        var gate = new CyclicBarrier(2);
        try (var executor = Executors.newFixedThreadPool(2)) {
            var left = executor.submit(() -> tryOpenTogether(gate, first));
            var right = executor.submit(() -> tryOpenTogether(gate, second));
            assertThat(List.of(left.get(15, TimeUnit.SECONDS), right.get(15, TimeUnit.SECONDS)))
                .containsExactlyInAnyOrder(HttpStatus.OK, HttpStatus.CONFLICT);
        }
        assertThat(lobbies.active(owner)).hasSize(1);
    }

    private HttpStatus tryOpenTogether(CyclicBarrier gate, UUID event) throws Exception {
        gate.await(10, TimeUnit.SECONDS);
        try { lobbies.open(event, owner); return HttpStatus.OK; }
        catch (LobbyException failure) { return failure.status(); }
    }

    @Test
    void hostCanRemovePlayerWithoutReplayingJoinOrLosingSeat() {
        var room = openPublishedRoom();
        var request = new LobbyModels.JoinRequest(room.code(), "Игрок", null);
        var id = UUID.randomUUID();
        var secret = joinSecret();
        var player = lobbies.join(request, id, secret);
        var second = lobbies.join(request, UUID.randomUUID(), joinSecret());
        assertThatExceptionOfType(LobbyException.class).isThrownBy(() -> lobbies.kick(room.id(), player.playerId(), other))
            .satisfies(failure -> assertThat(failure.status()).isEqualTo(HttpStatus.NOT_FOUND));
        assertThat(lobbies.kick(room.id(), player.playerId(), owner).players()).hasSize(1);
        assertThat(lobbies.kick(room.id(), player.playerId(), owner).players()).hasSize(1);
        assertThat(lobbies.guest(room.id(), player.token()).status()).isEqualTo(LobbyModels.Status.KICKED);
        assertThatExceptionOfType(LobbyException.class).isThrownBy(() -> lobbies.join(request, id, secret))
            .satisfies(failure -> assertThat(failure.status()).isEqualTo(HttpStatus.GONE));
        var replacement = lobbies.join(request, UUID.randomUUID(), joinSecret());
        assertThat(replacement.session().players()).extracting(LobbyModels.Player::id)
            .containsExactly(replacement.playerId(), second.playerId());
    }

    @Test
    void openingASecondRoomCreatesNewSnapshotEvenWithoutEditingTheDraft() {
        UUID eventId = saveDraft();
        var first = lobbies.open(eventId, owner);
        UUID firstVersion = db.queryForObject("SELECT event_version_id FROM game_sessions WHERE id=?", UUID.class, first.id());
        lobbies.close(first.id(), owner);
        var second = lobbies.open(eventId, owner);
        UUID secondVersion = db.queryForObject("SELECT event_version_id FROM game_sessions WHERE id=?", UUID.class, second.id());
        assertThat(secondVersion).isNotEqualTo(firstVersion);
        assertThat(db.queryForObject("SELECT count(*) FROM event_versions WHERE event_id=?", Integer.class, eventId)).isEqualTo(2);
    }

    @Test
    void replacesOldRoomOnlyWhenExplicitlyConfirmed() {
        UUID firstEvent = saveDraft();
        var old = lobbies.open(firstEvent, owner);
        UUID empty = UUID.randomUUID();
        games.save(empty, owner, new GameModels.SaveRequest("Пустая игра", 0L, List.of()));
        assertThatExceptionOfType(IllegalArgumentException.class).isThrownBy(() -> lobbies.open(empty, owner, true));
        assertThat(lobbies.host(old.id(), owner).status()).isEqualTo(LobbyModels.Status.LOBBY);
        UUID secondEvent = saveDraft();
        assertThatExceptionOfType(LobbyException.class).isThrownBy(() -> lobbies.open(secondEvent, owner));
        assertThat(lobbies.host(old.id(), owner).status()).isEqualTo(LobbyModels.Status.LOBBY);
        var replacement = lobbies.open(secondEvent, owner, true);
        assertThat(replacement.id()).isNotEqualTo(old.id());
        assertThat(lobbies.host(old.id(), owner).status()).isEqualTo(LobbyModels.Status.CLOSED);
        assertThat(lobbies.active(owner)).hasSize(1);
    }

    @Test
    void roomCopiesPublishedTransitionAndKeepsItsOwnOverride() {
        UUID event = UUID.randomUUID();
        var stage = new GameModels.Stage(UUID.randomUUID(), "QUIZ", "Астрономия", "astronomy");
        games.save(event, owner, new GameModels.SaveRequest("Игра", 0L, List.of(stage), 0, new GameModels.TransitionSettings(true, 23)));
        var lobby = lobbies.open(event, owner);
        assertThat(play.autoAdvance(lobby.id(), owner, null, false)).isEqualTo(new AutoAdvance(23, 23));
        assertThat(play.autoAdvance(lobby.id(), owner, null, true)).isEqualTo(new AutoAdvance(null, 23));
        assertThat(play.autoAdvance(lobby.id(), owner, null, 31, true)).isEqualTo(new AutoAdvance(null, 31));
        assertThat(lobbies.open(event, owner).id()).isEqualTo(lobby.id());
        assertThat(play.autoAdvance(lobby.id(), owner, null, false)).isEqualTo(new AutoAdvance(null, 31));
        assertThat(games.get(event, owner).transition()).isEqualTo(new GameModels.TransitionSettings(true, 23));
    }

    @Test
    void lobbyTransitionSettingsSurviveReloadWhenDisabled() throws Exception {
        var lobby = openPublishedRoom();
        var user = mock(com.cards.commons.security.CurrentUserId.class);
        when(user.getCurrentUserId()).thenReturn(owner);
        var mvc = standaloneSetup(new PlayController(play, user)).setControllerAdvice(new com.cards.commons.web.GlobalExceptionHandler()).build();
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put("/api/sessions/{id}/auto-advance", lobby.id())
                .contentType(org.springframework.http.MediaType.APPLICATION_JSON).content("{\"seconds\":null,\"delay\":31}"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.delay").value(31));
        mvc.perform(get("/api/sessions/{id}/auto-advance", lobby.id()))
            .andExpect(status().isOk()).andExpect(jsonPath("$.seconds").doesNotExist()).andExpect(jsonPath("$.delay").value(31));
    }

    @Test
    void automaticAdvanceCanBeInterruptedAndResumesAfterDelay() {
        var lobby = openPublishedRoom();
        var guest = lobbies.join(new LobbyModels.JoinRequest(lobby.code(), "Анна", null), UUID.randomUUID(), joinSecret());
        play.autoAdvance(lobby.id(), owner, 5, true);
        var round = play.start(lobby.id(), owner);
        makeRoundReady(lobby.id(), round.roundId());
        assertThat(play.answer(lobby.id(), guest.token(), round.roundId(), 1).phase()).isEqualTo("RESULT");
        db.update("UPDATE game_rounds SET result_at=clock_timestamp()-interval '10 seconds' WHERE id=?", round.roundId());
        play.autoAdvance(lobby.id(), owner, null, true);
        play.settleTimed(lobby.id());
        assertThat(play.hostView(lobby.id(), owner).status()).isEqualTo("RUNNING");
        play.autoAdvance(lobby.id(), owner, 5, true);
        play.settleTimed(lobby.id());
        assertThat(play.hostView(lobby.id(), owner).status()).isEqualTo("RUNNING");
        db.update("UPDATE game_rounds SET result_at=clock_timestamp()-interval '10 seconds' WHERE id=?", round.roundId());
        new PlayDeadlineScheduler(db, play).processDueRounds();
        assertThat(play.hostView(lobby.id(), owner).status()).isEqualTo("FINISHED");
    }

    @Test
    void explicitDepartureRemovesOnlyThatPlayerAndAllowsSeatReuse() {
        var lobby = openPublishedRoom();
        var request = new LobbyModels.JoinRequest(lobby.code(), "Игрок", null);
        UUID requestId = UUID.randomUUID();
        String secret = joinSecret();
        var first = lobbies.join(request, requestId, secret);
        var second = lobbies.join(request, UUID.randomUUID(), joinSecret());

        lobbies.leave(lobby.id(), first.token());
        lobbies.leave(lobby.id(), first.token()); // A lost response can be retried.
        assertThat(lobbies.host(lobby.id(), owner).players()).extracting(LobbyModels.Player::id)
            .containsExactly(second.playerId());
        assertThatExceptionOfType(LobbyException.class).isThrownBy(() -> lobbies.guest(lobby.id(), first.token()));
        assertThatExceptionOfType(LobbyException.class).isThrownBy(() -> lobbies.join(request, requestId, secret));
        var third = lobbies.join(request, UUID.randomUUID(), joinSecret());
        assertThat(lobbies.host(lobby.id(), owner).players()).extracting(LobbyModels.Player::id)
            .containsExactly(third.playerId(), second.playerId());
    }

    @Test
    void playerCanLeaveDuringGameWithoutBlockingOtherAnswers() {
        var lobby = openPublishedRoom();
        var request = new LobbyModels.JoinRequest(lobby.code(), "Игрок", null);
        var first = lobbies.join(request, UUID.randomUUID(), joinSecret());
        var second = lobbies.join(request, UUID.randomUUID(), joinSecret());
        var round = play.start(lobby.id(), owner);
        makeRoundReady(lobby.id(), round.roundId());
        lobbies.leave(lobby.id(), first.token());
        assertThat(lobbies.guest(lobby.id(), second.token()).players()).extracting(LobbyModels.Player::id)
            .containsExactly(second.playerId());
        assertThatExceptionOfType(LobbyException.class).isThrownBy(() -> play.answer(lobby.id(), first.token(), round.roundId(), 0));
        assertThat(play.answer(lobby.id(), second.token(), round.roundId(), 1).phase()).isEqualTo("RESULT");
    }

    @Test
    void stateReadsDoNotWaitForTheSessionRowLock() throws Exception {
        var lobby = openPublishedRoom();
        var guest = lobbies.join(new LobbyModels.JoinRequest(lobby.code(), "Анна", null), UUID.randomUUID(), joinSecret());
        play.start(lobby.id(), owner);
        try (var connection = db.getDataSource().getConnection()) {
            connection.setAutoCommit(false);
            try (var statement = connection.prepareStatement("SELECT status FROM game_sessions WHERE id=? FOR UPDATE")) {
                statement.setObject(1, lobby.id());
                try (var rows = statement.executeQuery()) { assertThat(rows.next()).isTrue(); }
            }
            try (var executor = Executors.newSingleThreadExecutor()) {
                long started = System.nanoTime();
                var hostFuture = executor.submit(() -> play.hostView(lobby.id(), owner));
                var guestFuture = executor.submit(() -> play.guestView(lobby.id(), guest.token()));
                assertThat(hostFuture.get(2, TimeUnit.SECONDS).type()).isEqualTo("QUIZ");
                assertThat(guestFuture.get(2, TimeUnit.SECONDS).type()).isEqualTo("QUIZ");
                long elapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started);
                assertThat(elapsedMs).isLessThan(1000);
            } finally {
                connection.rollback();
            }
        }
    }

    @Test
    void closedSessionNeverSettlesOrAcceptsNewCommands() {
        var lobby = openPublishedRoom();
        var guest = lobbies.join(new LobbyModels.JoinRequest(lobby.code(), "Анна", null), UUID.randomUUID(), joinSecret());
        var round = play.start(lobby.id(), owner);
        lobbies.close(lobby.id(), owner);
        db.update("UPDATE game_rounds SET opened_at=clock_timestamp()-interval '31 seconds', deadline=clock_timestamp()-interval '1 second' WHERE id=?", round.roundId());
        assertThat(play.hostView(lobby.id(), owner).status()).isEqualTo("CLOSED");
        assertThat(db.queryForObject("SELECT phase FROM game_rounds WHERE id=?", String.class, round.roundId())).isEqualTo("PREPARING");
        assertThatExceptionOfType(LobbyException.class).isThrownBy(() -> play.answer(lobby.id(), guest.token(), round.roundId(), 1));
        assertThatExceptionOfType(LobbyException.class).isThrownBy(() -> play.guestView(lobby.id(), guest.token()));
    }

    @Test
    void acceptsOnlyOneOfTwoRequestsForTheThirtiethSeat() throws Exception {
        var room = openPublishedRoom();
        var request = new LobbyModels.JoinRequest(room.code(), "Игрок", null);
        UUID firstId = UUID.randomUUID();
        String firstSecret = joinSecret();
        var first = lobbies.join(request, firstId, firstSecret);
        for (int seat = 2; seat <= 29; seat++) {
            lobbies.join(request, UUID.randomUUID(), joinSecret());
        }

        var gate = new CyclicBarrier(2);
        try (var executor = Executors.newFixedThreadPool(2)) {
            var left = executor.submit(() -> tryJoinTogether(gate, request));
            var right = executor.submit(() -> tryJoinTogether(gate, request));
            assertThat(List.of(left.get(15, TimeUnit.SECONDS), right.get(15, TimeUnit.SECONDS)))
                .containsExactlyInAnyOrder(HttpStatus.OK, HttpStatus.CONFLICT);
        }
        var players = lobbies.host(room.id(), owner).players();
        assertThat(players).hasSize(30).extracting(LobbyModels.Player::id).doesNotHaveDuplicates();
        assertThat(lobbies.join(request, firstId, firstSecret).playerId()).isEqualTo(first.playerId());
    }

    private HttpStatus tryJoinTogether(CyclicBarrier gate, LobbyModels.JoinRequest request) throws Exception {
        gate.await(10, TimeUnit.SECONDS);
        try {
            lobbies.join(request, UUID.randomUUID(), joinSecret());
            return HttpStatus.OK;
        } catch (LobbyException failure) {
            return failure.status();
        }
    }
}
