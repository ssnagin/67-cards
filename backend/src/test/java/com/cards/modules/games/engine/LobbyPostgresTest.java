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

/**
 * PostgreSQL-тесты лобби и сессий: открытие и закрытие комнат, вход и повторный вход, приглашения, лимит мест, автопереход и восстановление.
 */
class LobbyPostgresTest extends LobbyPostgresFixture {
    /** Проверяет сценарий: удаление игра требует владелец и удаляет свой лобби. */
    @Test
    void deletingGameRequiresOwnerAndRemovesItsLobby() {
        var lobby = openPublishedRoom();
        lobbies.join(new LobbyModels.JoinRequest(lobby.code(), "Анна", null), UUID.randomUUID(), joinSecret());
        var round = play.start(lobby.id(), owner);
      /** Проверяет сценарий: make раунд готов. */
        makeRoundReady(lobby.id(), round.roundId());
        UUID event = db.queryForObject("SELECT event_id FROM game_sessions WHERE id=?", UUID.class, lobby.id());
      /** Проверяет сценарий: проверяет что. */
        assertThat(db.queryForObject("SELECT count(*) FROM game_rounds WHERE session_id=?", Integer.class, lobby.id())).isEqualTo(1);
      /** Проверяет сценарий: проверяет что Exception Type. */
        assertThatExceptionOfType(com.cards.commons.web.NotFoundException.class).isThrownBy(() -> games.delete(event, other));
      /** Проверяет сценарий: проверяет что. */
        assertThat(lobbies.host(lobby.id(), owner)).isNotNull();
        games.delete(event, owner);
      /** Проверяет сценарий: проверяет что. */
        assertThat(db.queryForObject("SELECT count(*) FROM game_sessions WHERE id=?", Integer.class, lobby.id())).isZero();
      /** Проверяет сценарий: проверяет что. */
        assertThat(db.queryForObject("SELECT count(*) FROM session_players WHERE session_id=?", Integer.class, lobby.id())).isZero();
      /** Проверяет сценарий: проверяет что. */
        assertThat(db.queryForObject("SELECT count(*) FROM game_rounds WHERE session_id=?", Integer.class, lobby.id())).isZero();
    }

    /** Проверяет сценарий: игра команда объединяет JPA транзакция и прокручивает назад вместе с JDBC. */
    @Test
    void gameCommandJoinsJpaTransactionAndRollsBackTogetherWithJdbc() {
        var lobby = openPublishedRoom();
        var guest = lobbies.join(new LobbyModels.JoinRequest(lobby.code(), "Анна", null), UUID.randomUUID(), joinSecret());
        play.start(lobby.id(), owner);
        UUID command = UUID.randomUUID();

        var tx = new org.springframework.transaction.support.TransactionTemplate(transactionManager);
      /** Проверяет сценарий: проверяет что Exception Type. */
        assertThatExceptionOfType(IllegalStateException.class).isThrownBy(() -> tx.executeWithoutResult(status -> {
            play.adjust(lobby.id(), owner, command, guest.playerId(), 25, "Проверка отката");
          /** Проверяет сценарий: проверяет что. */
            assertThat(db.queryForObject("SELECT count(*) FROM game_manual_adjustments WHERE id=?", Integer.class, command)).isEqualTo(1);
            /** Проверяет сценарий: Illegal состояние Exception. */
            throw new IllegalStateException("rollback");
        }));
      /** Проверяет сценарий: проверяет что. */
        assertThat(db.queryForObject("SELECT count(*) FROM game_manual_adjustments WHERE id=?", Integer.class, command)).isZero();
      /** Проверяет сценарий: проверяет что. */
        assertThat(db.queryForObject("SELECT count(*) FROM game_score_entries WHERE session_id=? AND player_id=? AND kind='MANUAL'", Integer.class, lobby.id(), guest.playerId())).isZero();
    }

    /** Проверяет сценарий: гость лобби чтение использует два запросы. */
    @Test
    void guestLobbyReadUsesTwoQueries() {
        var lobby = openPublishedRoom();
        var guest = lobbies.join(new LobbyModels.JoinRequest(lobby.code(), "Анна", null), UUID.randomUUID(), joinSecret());
        var counted = org.mockito.Mockito.spy(db);
        var service = new LobbyService(counted, new javax.crypto.spec.SecretKeySpec(randomBytes(), "HmacSHA256"), games);
        org.mockito.Mockito.clearInvocations(counted);
      /** Проверяет сценарий: проверяет что. */
        assertThat(service.guest(lobby.id(), guest.token()).players()).hasSize(1);
        long queries = org.mockito.Mockito.mockingDetails(counted).getInvocations().stream()
            .filter(call -> call.getMethod().getName().equals("query"))
            .filter(call -> {
                var types = call.getMethod().getParameterTypes();
              /** Проверяет сценарий: возвращает. */
                return (types.length == 3 && types[0] == String.class && types[1] == org.springframework.jdbc.core.RowMapper.class)
                    || (types.length == 3 && types[0] == String.class
                        && types[1] == org.springframework.jdbc.core.ResultSetExtractor.class);
            }).count();
      /** Проверяет сценарий: проверяет что. */
        assertThat(queries).isEqualTo(2);
    }

    /** Проверяет сценарий: авторизованный в игрок использует профиль и переподключается без повторный. */
    @Test
    void signedInPlayerUsesProfileAndReconnectsWithoutDuplicate() {
        var lobby = openPublishedRoom();
        var request = new LobbyModels.AccountJoinRequest(lobby.code(), lobby.inviteId().toString());
        var first = lobbies.joinAccount(request, UUID.randomUUID(), joinSecret(), other);
      /** Проверяет сценарий: проверяет что. */
        assertThat(first.session().players()).singleElement().satisfies(player -> assertThat(player.name()).isEqualTo("Игрок"));
        var reconnected = lobbies.joinAccount(request, UUID.randomUUID(), joinSecret(), other);
      /** Проверяет сценарий: проверяет что. */
        assertThat(reconnected.playerId()).isEqualTo(first.playerId());
      /** Проверяет сценарий: проверяет что. */
        assertThat(reconnected.session().players()).hasSize(1);
      /** Проверяет сценарий: проверяет что Exception Type. */
        assertThatExceptionOfType(LobbyException.class).isThrownBy(() -> lobbies.guest(lobby.id(), first.token()));
      /** Проверяет сценарий: проверяет что. */
        assertThat(lobbies.guest(lobby.id(), reconnected.token()).players()).hasSize(1);
        lobbies.leave(lobby.id(), reconnected.token());
        var returned = lobbies.joinAccount(request, UUID.randomUUID(), joinSecret(), other);
      /** Проверяет сценарий: проверяет что. */
        assertThat(returned.playerId()).isEqualTo(first.playerId());
      /** Проверяет сценарий: проверяет что. */
        assertThat(returned.session().players()).hasSize(1);
    }

    /** Проверяет сценарий: аккаунт переподключается во время игра без потеря баллы. */
    @Test
    void accountReconnectsDuringGameWithoutLosingScore() {
        var lobby = openPublishedRoom();
        var request = new LobbyModels.AccountJoinRequest(lobby.code(), null);
        var first = lobbies.joinAccount(request, UUID.randomUUID(), joinSecret(), other);
        var round = play.start(lobby.id(), owner);
        db.update("INSERT INTO game_score_entries(session_id, player_id, round_id, kind, amount) VALUES (?, ?, ?, 'MANUAL', 42)", lobby.id(), first.playerId(), round.roundId());
        var next = lobbies.joinAccount(request, UUID.randomUUID(), joinSecret(), other);
      /** Проверяет сценарий: проверяет что. */
        assertThat(next.playerId()).isEqualTo(first.playerId());
      /** Проверяет сценарий: проверяет что. */
        assertThat(play.guestView(lobby.id(), next.token()).scores()).singleElement().satisfies(score -> assertThat(score.balance()).isEqualTo(42));
    }

    /** Проверяет сценарий: гость и аккаунты с тот же имя остаются различный. */
    @Test
    void guestAndAccountsWithSameNameRemainDistinct() {
        var lobby = openPublishedRoom();
        var guest = lobbies.join(new LobbyModels.JoinRequest(lobby.code(), "Игрок", null), UUID.randomUUID(), joinSecret());
        var account = lobbies.joinAccount(new LobbyModels.AccountJoinRequest(lobby.code(), null), UUID.randomUUID(), joinSecret(), other);
      /** Проверяет сценарий: проверяет что. */
        assertThat(account.playerId()).isNotEqualTo(guest.playerId());
      /** Проверяет сценарий: проверяет что. */
        assertThat(account.session().players()).hasSize(2);
    }

    /** Проверяет сценарий: открывает только опубликованный события и переиспользует текущий версии комната. */
    @Test
    void opensOnlyPublishedEventsAndReusesTheCurrentVersionsRoom() {
        UUID eventId = saveDraft();
        UUID version = games.publish(eventId, owner, 1).publishedVersionId();

        var room = lobbies.open(eventId, owner);
      /** Проверяет сценарий: проверяет что. */
        assertThat(room.code()).matches("[0-9]{6}");
      /** Проверяет сценарий: проверяет что. */
        assertThat(room.inviteId()).isNotNull();
      /** Проверяет сценарий: проверяет что. */
        assertThat(room.status()).isEqualTo(LobbyModels.Status.LOBBY);
      /** Проверяет сценарий: проверяет что. */
        assertThat(room.players()).isEmpty();
      /** Проверяет сценарий: проверяет что. */
        assertThat(lobbies.open(eventId, owner)).isEqualTo(room);
      /** Проверяет сценарий: проверяет что. */
        assertThat(lobbies.host(room.id(), owner)).isEqualTo(room);
      /** Проверяет сценарий: проверяет что. */
        assertThat(db.queryForObject("SELECT event_version_id FROM game_sessions WHERE id=?", UUID.class, room.id()))
            .isNotEqualTo(version);

      /** Проверяет сценарий: проверяет что Exception Type. */
        assertThatExceptionOfType(LobbyException.class).isThrownBy(() -> lobbies.open(eventId, other))
            .satisfies(error -> assertThat(error.status()).isEqualTo(HttpStatus.NOT_FOUND));
      /** Проверяет сценарий: проверяет что Exception Type. */
        assertThatExceptionOfType(LobbyException.class).isThrownBy(() -> lobbies.host(room.id(), other))
            .satisfies(error -> assertThat(error.status()).isEqualTo(HttpStatus.NOT_FOUND));
    }

    /** Проверяет сценарий: повторяет тот же вход и ограничивает областью токен в один комната. */
    @Test
    void replaysTheSameJoinAndScopesTheTokenToOneRoom() throws Exception {
        var room = openPublishedRoom();
        UUID requestId = UUID.randomUUID();
        String secret = joinSecret();
        var request = new LobbyModels.JoinRequest(room.code(), "  Анна  ", null);
        var accepted = lobbies.join(request, requestId, secret);
      /** Проверяет сценарий: проверяет что. */
        assertThat(lobbies.join(request, requestId, secret)).isEqualTo(accepted);
      /** Проверяет сценарий: проверяет что. */
        assertThat(accepted.session().players()).containsExactly(new LobbyModels.Player(accepted.playerId(), "Анна"));
      /** Проверяет сценарий: проверяет что. */
        assertThat(lobbies.guest(room.id(), accepted.token())).isEqualTo(accepted.session());
      /** Проверяет сценарий: проверяет что. */
        assertThat(db.queryForObject("SELECT token_hash FROM session_players WHERE id=?", byte[].class, accepted.playerId()))
            .isEqualTo(MessageDigest.getInstance("SHA-256").digest(accepted.token().getBytes(StandardCharsets.UTF_8)));

      /** Проверяет сценарий: проверяет что Exception Type. */
        assertThatExceptionOfType(LobbyException.class).isThrownBy(() -> lobbies.join(request, requestId, joinSecret()))
            .satisfies(error -> assertThat(error.status()).isEqualTo(HttpStatus.CONFLICT));
      /** Проверяет сценарий: проверяет что Exception Type. */
        assertThatExceptionOfType(LobbyException.class).isThrownBy(() -> lobbies.guest(room.id(), secret))
            .satisfies(error -> assertThat(error.status()).isEqualTo(HttpStatus.UNAUTHORIZED));
        lobbies.close(room.id(), owner);
        var another = openPublishedRoom();
      /** Проверяет сценарий: проверяет что Exception Type. */
        assertThatExceptionOfType(LobbyException.class).isThrownBy(() -> lobbies.guest(another.id(), accepted.token()))
            .satisfies(error -> assertThat(error.status()).isEqualTo(HttpStatus.UNAUTHORIZED));
    }

    /** Проверяет сценарий: отклоняет один приглашение из другой комната. */
    @Test
    void rejectsAnInvitationFromAnotherRoom() {
        var room = openPublishedRoom();
        lobbies.close(room.id(), owner);
        var another = openPublishedRoom();
        var mismatched = new LobbyModels.JoinRequest(another.code(), "Игрок", room.inviteId().toString());
      /** Проверяет сценарий: проверяет что Exception Type. */
        assertThatExceptionOfType(LobbyException.class).isThrownBy(() -> lobbies.join(mismatched, UUID.randomUUID(), joinSecret()))
            .satisfies(error -> assertThat(error.status()).isEqualTo(HttpStatus.NOT_FOUND));
      /** Проверяет сценарий: проверяет что. */
        assertThat(lobbies.host(another.id(), owner).players()).isEmpty();
        var valid = new LobbyModels.JoinRequest(another.code(), "Игрок", another.inviteId().toString());
      /** Проверяет сценарий: проверяет что. */
        assertThat(lobbies.join(valid, UUID.randomUUID(), joinSecret()).session().id()).isEqualTo(another.id());
    }

    /** Проверяет сценарий: закрывает комната и разрешает другой событие. */
    @Test
    void closesRoomAndAllowsAnotherEvent() {
        var room = openPublishedRoom();
        var player = lobbies.join(new LobbyModels.JoinRequest(room.code(), "Игрок", null), UUID.randomUUID(), joinSecret());
        UUID another = saveDraft();
        games.publish(another, owner, 1);
      /** Проверяет сценарий: проверяет что Exception Type. */
        assertThatExceptionOfType(LobbyException.class).isThrownBy(() -> lobbies.open(another, owner))
            .satisfies(error -> assertThat(error.status()).isEqualTo(HttpStatus.CONFLICT));
      /** Проверяет сценарий: проверяет что. */
        assertThat(lobbies.active(owner)).hasSize(1);
      /** Проверяет сценарий: проверяет что Exception Type. */
        assertThatExceptionOfType(LobbyException.class).isThrownBy(() -> lobbies.close(room.id(), other))
            .satisfies(error -> assertThat(error.status()).isEqualTo(HttpStatus.NOT_FOUND));
      /** Проверяет сценарий: проверяет что. */
        assertThat(lobbies.close(room.id(), owner).status()).isEqualTo(LobbyModels.Status.CLOSED);
      /** Проверяет сценарий: проверяет что. */
        assertThat(lobbies.close(room.id(), owner).status()).isEqualTo(LobbyModels.Status.CLOSED);
      /** Проверяет сценарий: проверяет что. */
        assertThat(lobbies.guest(room.id(), player.token()).status()).isEqualTo(LobbyModels.Status.CLOSED);
      /** Проверяет сценарий: проверяет что. */
        assertThat(lobbies.guest(room.id(), player.token()).players()).isEmpty();
      /** Проверяет сценарий: проверяет что Exception Type. */
        assertThatExceptionOfType(LobbyException.class).isThrownBy(() -> lobbies.join(new LobbyModels.JoinRequest(room.code(), "Игрок", null), UUID.randomUUID(), joinSecret()))
            .satisfies(error -> assertThat(error.status()).isEqualTo(HttpStatus.NOT_FOUND));
      /** Проверяет сценарий: проверяет что. */
        assertThat(lobbies.active(owner)).isEmpty();
      /** Проверяет сценарий: проверяет что. */
        assertThat(lobbies.open(another, owner).status()).isEqualTo(LobbyModels.Status.LOBBY);
    }

    /** Проверяет сценарий: параллельный открывает для разные события создаёт только один комната. */
    @Test
    void concurrentOpensForDifferentEventsCreateOnlyOneRoom() throws Exception {
        UUID first = saveDraft();
        UUID second = saveDraft();
        games.publish(first, owner, 1);
        games.publish(second, owner, 1);
        var gate = new CyclicBarrier(2);
      /** Проверяет сценарий: try. */
        try (var executor = Executors.newFixedThreadPool(2)) {
            var left = executor.submit(() -> tryOpenTogether(gate, first));
            var right = executor.submit(() -> tryOpenTogether(gate, second));
          /** Проверяет сценарий: проверяет что. */
            assertThat(List.of(left.get(15, TimeUnit.SECONDS), right.get(15, TimeUnit.SECONDS)))
                .containsExactlyInAnyOrder(HttpStatus.OK, HttpStatus.CONFLICT);
        }
      /** Проверяет сценарий: проверяет что. */
        assertThat(lobbies.active(owner)).hasSize(1);
    }

    /** Проверяет сценарий: try открывает вместе. */
    private HttpStatus tryOpenTogether(CyclicBarrier gate, UUID event) throws Exception {
        gate.await(10, TimeUnit.SECONDS);
        try { lobbies.open(event, owner); return HttpStatus.OK; }
        catch (LobbyException failure) { return failure.status(); }
    }

    /** Проверяет сценарий: ведущий может удаляет игрок без повтор вход или потеря место. */
    @Test
    void hostCanRemovePlayerWithoutReplayingJoinOrLosingSeat() {
        var room = openPublishedRoom();
        var request = new LobbyModels.JoinRequest(room.code(), "Игрок", null);
        var id = UUID.randomUUID();
        var secret = joinSecret();
        var player = lobbies.join(request, id, secret);
        var second = lobbies.join(request, UUID.randomUUID(), joinSecret());
      /** Проверяет сценарий: проверяет что Exception Type. */
        assertThatExceptionOfType(LobbyException.class).isThrownBy(() -> lobbies.kick(room.id(), player.playerId(), other))
            .satisfies(failure -> assertThat(failure.status()).isEqualTo(HttpStatus.NOT_FOUND));
      /** Проверяет сценарий: проверяет что. */
        assertThat(lobbies.kick(room.id(), player.playerId(), owner).players()).hasSize(1);
      /** Проверяет сценарий: проверяет что. */
        assertThat(lobbies.kick(room.id(), player.playerId(), owner).players()).hasSize(1);
      /** Проверяет сценарий: проверяет что. */
        assertThat(lobbies.guest(room.id(), player.token()).status()).isEqualTo(LobbyModels.Status.KICKED);
      /** Проверяет сценарий: проверяет что Exception Type. */
        assertThatExceptionOfType(LobbyException.class).isThrownBy(() -> lobbies.join(request, id, secret))
            .satisfies(failure -> assertThat(failure.status()).isEqualTo(HttpStatus.GONE));
        var replacement = lobbies.join(request, UUID.randomUUID(), joinSecret());
      /** Проверяет сценарий: проверяет что. */
        assertThat(replacement.session().players()).extracting(LobbyModels.Player::id)
            .containsExactly(replacement.playerId(), second.playerId());
    }

    /** Проверяет сценарий: открытие один второй комната создаёт новый снимок даже без редактирование черновик. */
    @Test
    void openingASecondRoomCreatesNewSnapshotEvenWithoutEditingTheDraft() {
        UUID eventId = saveDraft();
        var first = lobbies.open(eventId, owner);
        UUID firstVersion = db.queryForObject("SELECT event_version_id FROM game_sessions WHERE id=?", UUID.class, first.id());
        lobbies.close(first.id(), owner);
        var second = lobbies.open(eventId, owner);
        UUID secondVersion = db.queryForObject("SELECT event_version_id FROM game_sessions WHERE id=?", UUID.class, second.id());
      /** Проверяет сценарий: проверяет что. */
        assertThat(secondVersion).isNotEqualTo(firstVersion);
      /** Проверяет сценарий: проверяет что. */
        assertThat(db.queryForObject("SELECT count(*) FROM event_versions WHERE event_id=?", Integer.class, eventId)).isEqualTo(2);
    }

    /** Проверяет сценарий: заменяет старый комната только когда явно подтверждённый. */
    @Test
    void replacesOldRoomOnlyWhenExplicitlyConfirmed() {
        UUID firstEvent = saveDraft();
        var old = lobbies.open(firstEvent, owner);
        UUID empty = UUID.randomUUID();
        games.save(empty, owner, new GameModels.SaveRequest("Пустая игра", 0L, List.of()));
      /** Проверяет сценарий: проверяет что Exception Type. */
        assertThatExceptionOfType(IllegalArgumentException.class).isThrownBy(() -> lobbies.open(empty, owner, true));
      /** Проверяет сценарий: проверяет что. */
        assertThat(lobbies.host(old.id(), owner).status()).isEqualTo(LobbyModels.Status.LOBBY);
        UUID secondEvent = saveDraft();
      /** Проверяет сценарий: проверяет что Exception Type. */
        assertThatExceptionOfType(LobbyException.class).isThrownBy(() -> lobbies.open(secondEvent, owner));
      /** Проверяет сценарий: проверяет что. */
        assertThat(lobbies.host(old.id(), owner).status()).isEqualTo(LobbyModels.Status.LOBBY);
        var replacement = lobbies.open(secondEvent, owner, true);
      /** Проверяет сценарий: проверяет что. */
        assertThat(replacement.id()).isNotEqualTo(old.id());
      /** Проверяет сценарий: проверяет что. */
        assertThat(lobbies.host(old.id(), owner).status()).isEqualTo(LobbyModels.Status.CLOSED);
      /** Проверяет сценарий: проверяет что. */
        assertThat(lobbies.active(owner)).hasSize(1);
    }

    /** Проверяет сценарий: комната копирует опубликованный переход и сохраняет свой свой переопределение. */
    @Test
    void roomCopiesPublishedTransitionAndKeepsItsOwnOverride() {
        UUID event = UUID.randomUUID();
        var stage = new GameModels.Stage(UUID.randomUUID(), "QUIZ", "Астрономия", "astronomy");
        games.save(event, owner, new GameModels.SaveRequest("Игра", 0L, List.of(stage), 0, new GameModels.TransitionSettings(true, 23)));
        var lobby = lobbies.open(event, owner);
      /** Проверяет сценарий: проверяет что. */
        assertThat(play.autoAdvance(lobby.id(), owner, null, false)).isEqualTo(new AutoAdvance(23, 23));
      /** Проверяет сценарий: проверяет что. */
        assertThat(play.autoAdvance(lobby.id(), owner, null, true)).isEqualTo(new AutoAdvance(null, 23));
      /** Проверяет сценарий: проверяет что. */
        assertThat(play.autoAdvance(lobby.id(), owner, null, 31, true)).isEqualTo(new AutoAdvance(null, 31));
      /** Проверяет сценарий: проверяет что. */
        assertThat(lobbies.open(event, owner).id()).isEqualTo(lobby.id());
      /** Проверяет сценарий: проверяет что. */
        assertThat(play.autoAdvance(lobby.id(), owner, null, false)).isEqualTo(new AutoAdvance(null, 31));
      /** Проверяет сценарий: проверяет что. */
        assertThat(games.get(event, owner).transition()).isEqualTo(new GameModels.TransitionSettings(true, 23));
    }

    /** Проверяет сценарий: лобби переход настройки сохраняются перезагрузка когда выключенный. */
    @Test
    void lobbyTransitionSettingsSurviveReloadWhenDisabled() throws Exception {
        var lobby = openPublishedRoom();
        var user = mock(com.cards.commons.security.CurrentUserId.class);
      /** Проверяет сценарий: когда. */
        when(user.getCurrentUserId()).thenReturn(owner);
        var mvc = standaloneSetup(new PlayController(play, user)).setControllerAdvice(new com.cards.commons.web.GlobalExceptionHandler()).build();
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put("/api/sessions/{id}/auto-advance", lobby.id())
                .contentType(org.springframework.http.MediaType.APPLICATION_JSON).content("{\"seconds\":null,\"delay\":31}"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.delay").value(31));
        mvc.perform(get("/api/sessions/{id}/auto-advance", lobby.id()))
            .andExpect(status().isOk()).andExpect(jsonPath("$.seconds").doesNotExist()).andExpect(jsonPath("$.delay").value(31));
    }

    /** Проверяет сценарий: автоматический переход может быть прерванный и возобновляет после задержка. */
    @Test
    void automaticAdvanceCanBeInterruptedAndResumesAfterDelay() {
        var lobby = openPublishedRoom();
        var guest = lobbies.join(new LobbyModels.JoinRequest(lobby.code(), "Анна", null), UUID.randomUUID(), joinSecret());
        play.autoAdvance(lobby.id(), owner, 5, true);
        var round = play.start(lobby.id(), owner);
      /** Проверяет сценарий: make раунд готов. */
        makeRoundReady(lobby.id(), round.roundId());
      /** Проверяет сценарий: проверяет что. */
        assertThat(play.answer(lobby.id(), guest.token(), round.roundId(), 1).phase()).isEqualTo("RESULT");
        db.update("UPDATE game_rounds SET result_at=clock_timestamp()-interval '10 seconds' WHERE id=?", round.roundId());
        play.autoAdvance(lobby.id(), owner, null, true);
        play.settleTimed(lobby.id());
      /** Проверяет сценарий: проверяет что. */
        assertThat(play.hostView(lobby.id(), owner).status()).isEqualTo("RUNNING");
        play.autoAdvance(lobby.id(), owner, 5, true);
        play.settleTimed(lobby.id());
      /** Проверяет сценарий: проверяет что. */
        assertThat(play.hostView(lobby.id(), owner).status()).isEqualTo("RUNNING");
        db.update("UPDATE game_rounds SET result_at=clock_timestamp()-interval '10 seconds' WHERE id=?", round.roundId());
        /** Проверяет сценарий: игра дедлайн Scheduler. */
        new PlayDeadlineScheduler(db, play).processDueRounds();
      /** Проверяет сценарий: проверяет что. */
        assertThat(play.hostView(lobby.id(), owner).status()).isEqualTo("FINISHED");
    }

    /** Проверяет сценарий: явный выход удаляет только что игрок и разрешает место повторное использование. */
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
      /** Проверяет сценарий: проверяет что. */
        assertThat(lobbies.host(lobby.id(), owner).players()).extracting(LobbyModels.Player::id)
            .containsExactly(second.playerId());
      /** Проверяет сценарий: проверяет что Exception Type. */
        assertThatExceptionOfType(LobbyException.class).isThrownBy(() -> lobbies.guest(lobby.id(), first.token()));
      /** Проверяет сценарий: проверяет что Exception Type. */
        assertThatExceptionOfType(LobbyException.class).isThrownBy(() -> lobbies.join(request, requestId, secret));
        var third = lobbies.join(request, UUID.randomUUID(), joinSecret());
      /** Проверяет сценарий: проверяет что. */
        assertThat(lobbies.host(lobby.id(), owner).players()).extracting(LobbyModels.Player::id)
            .containsExactly(third.playerId(), second.playerId());
    }

    /** Проверяет сценарий: игрок может выход во время игра без блокирующий другой ответы. */
    @Test
    void playerCanLeaveDuringGameWithoutBlockingOtherAnswers() {
        var lobby = openPublishedRoom();
        var request = new LobbyModels.JoinRequest(lobby.code(), "Игрок", null);
        var first = lobbies.join(request, UUID.randomUUID(), joinSecret());
        var second = lobbies.join(request, UUID.randomUUID(), joinSecret());
        var round = play.start(lobby.id(), owner);
      /** Проверяет сценарий: make раунд готов. */
        makeRoundReady(lobby.id(), round.roundId());
        lobbies.leave(lobby.id(), first.token());
      /** Проверяет сценарий: проверяет что. */
        assertThat(lobbies.guest(lobby.id(), second.token()).players()).extracting(LobbyModels.Player::id)
            .containsExactly(second.playerId());
      /** Проверяет сценарий: проверяет что Exception Type. */
        assertThatExceptionOfType(LobbyException.class).isThrownBy(() -> play.answer(lobby.id(), first.token(), round.roundId(), 0));
      /** Проверяет сценарий: проверяет что. */
        assertThat(play.answer(lobby.id(), second.token(), round.roundId(), 1).phase()).isEqualTo("RESULT");
    }

    /** Проверяет сценарий: состояние читает делает не ожидание для сессия строка блокировка. */
    @Test
    void stateReadsDoNotWaitForTheSessionRowLock() throws Exception {
        var lobby = openPublishedRoom();
        var guest = lobbies.join(new LobbyModels.JoinRequest(lobby.code(), "Анна", null), UUID.randomUUID(), joinSecret());
        play.start(lobby.id(), owner);
      /** Проверяет сценарий: try. */
        try (var connection = db.getDataSource().getConnection()) {
            connection.setAutoCommit(false);
          /** Проверяет сценарий: try. */
            try (var statement = connection.prepareStatement("SELECT status FROM game_sessions WHERE id=? FOR UPDATE")) {
                statement.setObject(1, lobby.id());
              /** Проверяет сценарий: try. */
                try (var rows = statement.executeQuery()) { assertThat(rows.next()).isTrue(); }
            }
          /** Проверяет сценарий: try. */
            try (var executor = Executors.newSingleThreadExecutor()) {
                long started = System.nanoTime();
                var hostFuture = executor.submit(() -> play.hostView(lobby.id(), owner));
                var guestFuture = executor.submit(() -> play.guestView(lobby.id(), guest.token()));
              /** Проверяет сценарий: проверяет что. */
                assertThat(hostFuture.get(2, TimeUnit.SECONDS).type()).isEqualTo("QUIZ");
              /** Проверяет сценарий: проверяет что. */
                assertThat(guestFuture.get(2, TimeUnit.SECONDS).type()).isEqualTo("QUIZ");
                long elapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started);
              /** Проверяет сценарий: проверяет что. */
                assertThat(elapsedMs).isLessThan(1000);
            } finally {
                connection.rollback();
            }
        }
    }

    /** Проверяет сценарий: закрытая сессия никогда рассчитывает или принимает новый команды. */
    @Test
    void closedSessionNeverSettlesOrAcceptsNewCommands() {
        var lobby = openPublishedRoom();
        var guest = lobbies.join(new LobbyModels.JoinRequest(lobby.code(), "Анна", null), UUID.randomUUID(), joinSecret());
        var round = play.start(lobby.id(), owner);
        lobbies.close(lobby.id(), owner);
        db.update("UPDATE game_rounds SET opened_at=clock_timestamp()-interval '31 seconds', deadline=clock_timestamp()-interval '1 second' WHERE id=?", round.roundId());
      /** Проверяет сценарий: проверяет что. */
        assertThat(play.hostView(lobby.id(), owner).status()).isEqualTo("CLOSED");
      /** Проверяет сценарий: проверяет что. */
        assertThat(db.queryForObject("SELECT phase FROM game_rounds WHERE id=?", String.class, round.roundId())).isEqualTo("PREPARING");
      /** Проверяет сценарий: проверяет что Exception Type. */
        assertThatExceptionOfType(LobbyException.class).isThrownBy(() -> play.answer(lobby.id(), guest.token(), round.roundId(), 1));
      /** Проверяет сценарий: проверяет что Exception Type. */
        assertThatExceptionOfType(LobbyException.class).isThrownBy(() -> play.guestView(lobby.id(), guest.token()));
    }

    /** Проверяет сценарий: принимает только один два запросы для 30-е место. */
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
      /** Проверяет сценарий: try. */
        try (var executor = Executors.newFixedThreadPool(2)) {
            var left = executor.submit(() -> tryJoinTogether(gate, request));
            var right = executor.submit(() -> tryJoinTogether(gate, request));
          /** Проверяет сценарий: проверяет что. */
            assertThat(List.of(left.get(15, TimeUnit.SECONDS), right.get(15, TimeUnit.SECONDS)))
                .containsExactlyInAnyOrder(HttpStatus.OK, HttpStatus.CONFLICT);
        }
        var players = lobbies.host(room.id(), owner).players();
      /** Проверяет сценарий: проверяет что. */
        assertThat(players).hasSize(30).extracting(LobbyModels.Player::id).doesNotHaveDuplicates();
      /** Проверяет сценарий: проверяет что. */
        assertThat(lobbies.join(request, firstId, firstSecret).playerId()).isEqualTo(first.playerId());
    }

    /** Проверяет сценарий: try вход вместе. */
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
