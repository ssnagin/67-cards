package com.cards.modules.games.engine;

import com.cards.modules.games.model.play.*;

import com.cards.modules.games.model.LobbyModels;

import com.cards.modules.games.model.GameModels;

import com.cards.modules.games.api.*;

import com.cards.modules.content.access.AccessService;
import com.cards.modules.content.card.CardService;
import com.cards.modules.content.deck.Deck;
import com.cards.modules.content.deck.DeckType;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.annotation.AnnotationTransactionAttributeSource;
import org.springframework.transaction.interceptor.TransactionInterceptor;
import tools.jackson.databind.json.JsonMapper;

import javax.crypto.spec.SecretKeySpec;
import java.sql.Timestamp;
import java.time.Instant;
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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.setup.MockMvcBuilders.standaloneSetup;

/**
 * PostgreSQL-тесты игровых режимов: рулетка, кейс, «Своя игра», викторина, рынок и аукцион, идемпотентность, гонки и HTTP-сценарий.
 */
class LobbyModesPostgresTest extends LobbyPostgresFixture {
    /** Проверяет сценарий: рулетка параллельный ставки не может потратить тот же баланс дважды. */
    @Test
    void rouletteConcurrentBetsCannotSpendSameBalanceTwice() throws Exception {
        var weights = new java.util.ArrayList<>(java.util.Collections.nCopies(37, 1));
        var settings = new GameModels.RouletteSettings(30, 1, 1000, weights, java.util.stream.Stream.of("36", "2", "2", "2", "2").map(java.math.BigDecimal::new).toList());
        var stage = new GameModels.Stage(UUID.randomUUID(), "ROULETTE", "Рулетка", null, null, null, null, null, settings);
        UUID event = UUID.randomUUID(); games.save(event, owner, new GameModels.SaveRequest("Игра", 0L, List.of(stage), 1000));
        var room = lobbies.open(event, owner); var guest = lobbies.join(new LobbyModels.JoinRequest(room.code(), "Анна", null), UUID.randomUUID(), joinSecret());
        var round = play.start(room.id(), owner); makeRoundReady(room.id(), round.roundId());
        var barrier = new CyclicBarrier(2);
      /** Проверяет сценарий: try. */
        try (var pool = Executors.newFixedThreadPool(2)) {
            java.util.concurrent.Callable<Boolean> bet = () -> { barrier.await(); try { play.rouletteBet(room.id(), guest.token(), round.roundId(), UUID.randomUUID(), "RED", null, 700); return true; } catch (LobbyException expected) { return false; } };
            var first = pool.submit(bet); var second = pool.submit(bet);
          /** Проверяет сценарий: проверяет что. */
            assertThat(List.of(first.get(15, TimeUnit.SECONDS), second.get(15, TimeUnit.SECONDS))).containsExactlyInAnyOrder(true, false);
        }
      /** Проверяет сценарий: проверяет что. */
        assertThat(play.rouletteGuest(room.id(), guest.token()).availableBalance()).isEqualTo(300);
    }

    /** Проверяет сценарий: рулетка использует настроенный веса и рассчитывает несколько ставки один раз. */
    @Test
    void rouletteUsesConfiguredWeightsAndSettlesMultipleBetsOnce() {
        var weights = new java.util.ArrayList<>(java.util.Collections.nCopies(37, 0)); weights.set(7, 1);
        var settings = new GameModels.RouletteSettings(30, 1, 1000, weights, java.util.stream.Stream.of("36", "1.50", "2", "2", "2").map(java.math.BigDecimal::new).toList());
        var stage = new GameModels.Stage(UUID.randomUUID(), "ROULETTE", "Рулетка", null, null, null, null, null, settings);
        UUID event = UUID.randomUUID(); games.save(event, owner, new GameModels.SaveRequest("Игра", 0L, List.of(stage), 1000));
        var room = lobbies.open(event, owner);
        var guest = lobbies.join(new LobbyModels.JoinRequest(room.code(), "Анна", null), UUID.randomUUID(), joinSecret());
        var round = play.start(room.id(), owner); makeRoundReady(room.id(), round.roundId());
        UUID command = UUID.randomUUID();
      /** Проверяет сценарий: проверяет что. */
        assertThat(play.rouletteBet(room.id(), guest.token(), round.roundId(), command, "NUMBER", 7, 10).availableBalance()).isEqualTo(990);
      /** Проверяет сценарий: проверяет что. */
        assertThat(play.rouletteBet(room.id(), guest.token(), round.roundId(), command, "NUMBER", 7, 10).bets()).hasSize(1);
      /** Проверяет сценарий: проверяет что Exception Type. */
        assertThatExceptionOfType(LobbyException.class).isThrownBy(() -> play.rouletteBet(room.id(), guest.token(), round.roundId(), command, "NUMBER", 7, 11));
        play.rouletteBet(room.id(), guest.token(), round.roundId(), UUID.randomUUID(), "BLACK", null, 20);
        play.rouletteBet(room.id(), guest.token(), round.roundId(), UUID.randomUUID(), "RED", null, 21);
      /** Проверяет сценарий: проверяет что Exception Type. */
        assertThatExceptionOfType(LobbyException.class).isThrownBy(() -> play.adjust(room.id(), owner, UUID.randomUUID(), guest.playerId(), -950, "Проверка"));
      /** Проверяет сценарий: проверяет что Exception Type. */
        assertThatExceptionOfType(LobbyException.class).isThrownBy(() -> play.rouletteBet(room.id(), guest.token(), round.roundId(), UUID.randomUUID(), "RED", null, 1000));
        db.update("UPDATE game_rounds SET deadline=clock_timestamp()-interval '1 second' WHERE id=?", round.roundId());
        var result = play.rouletteGuest(room.id(), guest.token());
      /** Проверяет сценарий: проверяет что. */
        assertThat(result.result()).isEqualTo(7);
      /** Проверяет сценарий: проверяет что. */
        assertThat(result.phase()).isEqualTo("RESULT");
      /** Проверяет сценарий: проверяет что. */
        assertThat(play.guestView(room.id(), guest.token()).scores()).singleElement().satisfies(score -> assertThat(score.balance()).isEqualTo(1340));
      /** Проверяет сценарий: проверяет что. */
        assertThat(play.rouletteGuest(room.id(), guest.token()).result()).isEqualTo(7);
      /** Проверяет сценарий: проверяет что. */
        assertThat(db.queryForObject("SELECT count(*) FROM game_score_entries WHERE kind='ROULETTE'", Integer.class)).isEqualTo(1);
    }

    /** Проверяет сценарий: кейс авто прокручивает для каждый игрок и записи каждый эффект один раз. */
    @Test
    void caseAutoRollsForEveryPlayerAndRecordsEachEffectOnce() {
        var sectors = List.of(new GameModels.CaseSector(UUID.randomUUID(), "Плюс", 1, "POINTS", 500L, null, null));
        var stage = new GameModels.Stage(UUID.randomUUID(), "CASE", "Кейс", null, null, null, null, null, null, new GameModels.CaseSettings("AUTO", sectors));
        UUID event = UUID.randomUUID(); games.save(event, owner, new GameModels.SaveRequest("Игра", 0L, List.of(stage), 1000));
        var room = lobbies.open(event, owner);
        var anna = lobbies.join(new LobbyModels.JoinRequest(room.code(), "Анна", null), UUID.randomUUID(), joinSecret());
        var boris = lobbies.join(new LobbyModels.JoinRequest(room.code(), "Борис", null), UUID.randomUUID(), joinSecret());
        var round = play.start(room.id(), owner);
      /** Проверяет сценарий: проверяет что. */
        assertThat(round.type()).isEqualTo("CASE"); assertThat(round.phase()).isEqualTo("PREPARING");
      /** Проверяет сценарий: проверяет что. */
        assertThat(play.caseGuest(room.id(), anna.token()).phase()).isEqualTo("PREPARING");
      /** Проверяет сценарий: проверяет что. */
        assertThat(play.caseGuest(room.id(), anna.token()).myResult()).isNull();
      /** Проверяет сценарий: проверяет что Exception Type. */
        assertThatExceptionOfType(LobbyException.class).isThrownBy(() -> play.caseHost(room.id(), other));
      /** Проверяет сценарий: проверяет что Exception Type. */
        assertThatExceptionOfType(LobbyException.class).isThrownBy(() -> play.caseGuest(room.id(), joinSecret()));
      /** Проверяет сценарий: проверяет что Exception Type. */
        assertThatExceptionOfType(LobbyException.class).isThrownBy(() -> play.spinCase(room.id(), owner, round.roundId()));
        db.update("UPDATE game_rounds SET opened_at=clock_timestamp()-interval '1 second' WHERE id=?", round.roundId());
        var guestState = play.caseGuest(room.id(), anna.token());
      /** Проверяет сценарий: проверяет что. */
        assertThat(guestState.phase()).isEqualTo("RESULT");
      /** Проверяет сценарий: проверяет что. */
        assertThat(guestState.results()).isEmpty();
      /** Проверяет сценарий: проверяет что. */
        assertThat(guestState.myResult()).isNotNull().satisfies(result -> {
          /** Проверяет сценарий: проверяет что. */
            assertThat(result.sectorTitle()).isEqualTo("Плюс");
          /** Проверяет сценарий: проверяет что. */
            assertThat(result.change()).isEqualTo(500);
          /** Проверяет сценарий: проверяет что. */
            assertThat(result.balance()).isEqualTo(1500);
        });
      /** Проверяет сценарий: проверяет что. */
        assertThat(play.caseHost(room.id(), owner).results()).hasSize(2).allSatisfy(result -> assertThat(result.change()).isEqualTo(500));
      /** Проверяет сценарий: проверяет что. */
        assertThat(play.caseGuest(room.id(), anna.token()).myResult()).isEqualTo(guestState.myResult());
      /** Проверяет сценарий: проверяет что. */
        assertThat(db.queryForObject("SELECT count(*) FROM game_score_entries WHERE kind='CASE'", Integer.class)).isEqualTo(2);
      /** Проверяет сценарий: проверяет что. */
        assertThat(db.queryForObject("SELECT count(*) FROM game_case_results WHERE round_id=?", Integer.class, round.roundId())).isEqualTo(2);
      /** Проверяет сценарий: проверяет что. */
        assertThat(play.guestView(room.id(), boris.token()).scores()).allSatisfy(score -> assertThat(score.balance()).isEqualTo(1500));
      /** Проверяет сценарий: проверяет что. */
        assertThat(play.next(room.id(), owner, round.roundId()).status()).isEqualTo("FINISHED");
    }

    /** Проверяет сценарий: кейс ведущий режим прокручивает процент из каждый игроки свой баланс и вращает один раз. */
    @Test
    void caseHostModeRollsPercentFromEachPlayersOwnBalanceAndSpinsOnce() {
        var sectors = List.of(
            new GameModels.CaseSector(UUID.randomUUID(), "Десять процентов", 1, "PERCENT", null, 10, 10),
            new GameModels.CaseSector(UUID.randomUUID(), "Штраф", 0, "POINTS", -999L, null, null));
        var stage = new GameModels.Stage(UUID.randomUUID(), "CASE", "Кейс", null, null, null, null, null, null, new GameModels.CaseSettings("HOST", sectors));
        UUID event = UUID.randomUUID(); games.save(event, owner, new GameModels.SaveRequest("Игра", 0L, List.of(stage), 1000));
        var room = lobbies.open(event, owner);
        var anna = lobbies.join(new LobbyModels.JoinRequest(room.code(), "Анна", null), UUID.randomUUID(), joinSecret());
        var boris = lobbies.join(new LobbyModels.JoinRequest(room.code(), "Борис", null), UUID.randomUUID(), joinSecret());
        var started = play.start(room.id(), owner);
      /** Проверяет сценарий: проверяет что. */
        assertThat(started.phase()).isEqualTo("AWAIT_RESULT");
        play.adjust(room.id(), owner, UUID.randomUUID(), boris.playerId(), -600, "Коррекция до кейса");
      /** Проверяет сценарий: проверяет что. */
        assertThat(play.caseHost(room.id(), owner).results()).isEmpty();
        var state = play.spinCase(room.id(), owner, started.roundId());
      /** Проверяет сценарий: проверяет что. */
        assertThat(state.phase()).isEqualTo("RESULT");
      /** Проверяет сценарий: проверяет что. */
        assertThat(state.results()).hasSize(2);
        var annaResult = state.results().stream().filter(result -> result.playerId().equals(anna.playerId())).findFirst().orElseThrow();
        var borisResult = state.results().stream().filter(result -> result.playerId().equals(boris.playerId())).findFirst().orElseThrow();
      /** Проверяет сценарий: проверяет что. */
        assertThat(annaResult.percent()).isEqualTo(10);
      /** Проверяет сценарий: проверяет что. */
        assertThat(annaResult.change()).isEqualTo(100);
      /** Проверяет сценарий: проверяет что. */
        assertThat(annaResult.balance()).isEqualTo(1100);
      /** Проверяет сценарий: проверяет что. */
        assertThat(borisResult.change()).isEqualTo(40);
      /** Проверяет сценарий: проверяет что. */
        assertThat(borisResult.balance()).isEqualTo(440);
      /** Проверяет сценарий: проверяет что. */
        assertThat(play.spinCase(room.id(), owner, started.roundId()).results()).isEqualTo(state.results());
      /** Проверяет сценарий: проверяет что. */
        assertThat(db.queryForObject("SELECT count(*) FROM game_score_entries WHERE kind='CASE'", Integer.class)).isEqualTo(2);
      /** Проверяет сценарий: проверяет что Exception Type. */
        assertThatExceptionOfType(LobbyException.class).isThrownBy(() -> play.spinCase(room.id(), owner, UUID.randomUUID()));
    }

    /** Проверяет сценарий: «Своя игра» доска обеспечивает категория и вопрос владение. */
    @Test
    void jeopardyBoardEnforcesCategoryAndQuestionOwnership() {
        var lobby = openPublishedRoom();
        UUID version = db.queryForObject("SELECT event_version_id FROM game_sessions WHERE id=?", UUID.class, lobby.id());
        UUID stage = db.queryForObject("SELECT id FROM event_version_stages WHERE version_id=?", UUID.class, version);
        UUID question = db.queryForObject("SELECT id FROM event_version_questions WHERE stage_id=?", UUID.class, stage);
        UUID category = UUID.randomUUID();
        db.update("INSERT INTO event_version_jeopardy_categories(id, stage_id, position, title) VALUES (?, ?, 0, ?)", category, stage, "Астрономия");
        db.update("INSERT INTO event_version_jeopardy_questions(stage_id, category_id, question_id, points) VALUES (?, ?, ?, 500)", stage, category, question);
      /** Проверяет сценарий: проверяет что Exception Type. */
        assertThatExceptionOfType(org.springframework.dao.DataIntegrityViolationException.class).isThrownBy(() ->
            db.update("INSERT INTO event_version_jeopardy_categories(id, stage_id, position, title) VALUES (?, ?, 0, ?)", UUID.randomUUID(), stage, "Другая категория"));
        UUID otherStage = UUID.randomUUID();
        UUID otherQuestion = UUID.randomUUID();
        db.update("INSERT INTO event_version_stages(id, version_id, position, title, type, seconds, points) VALUES (?, ?, 1, 'Другой', 'JEOPARDY', 30, 0)", otherStage, version);
        db.update("INSERT INTO event_version_questions(id, stage_id, position, question, answer) VALUES (?, ?, 0, '[]'::jsonb, '[]'::jsonb)", otherQuestion, otherStage);
      /** Проверяет сценарий: проверяет что Exception Type. */
        assertThatExceptionOfType(org.springframework.dao.DataIntegrityViolationException.class).isThrownBy(() ->
            db.update("INSERT INTO event_version_jeopardy_questions(stage_id, category_id, question_id, points) VALUES (?, ?, ?, 100)", otherStage, category, otherQuestion));
    }

    /** Проверяет сценарий: любой правило принимает либо правильный вариант но отклоняет несколько выборы. */
    @Test
    void anyRuleAcceptsEitherCorrectOptionButRejectsMultipleSelections() {
        var lobby = openPublishedRoom();
        var guest = lobbies.join(new LobbyModels.JoinRequest(lobby.code(), "Анна", null), UUID.randomUUID(), joinSecret());
        var round = play.start(lobby.id(), owner);
        UUID question = db.queryForObject("SELECT question_id FROM game_rounds WHERE id=?", UUID.class, round.roundId());
        db.update("UPDATE event_version_options SET correct=true WHERE question_id=?", question);
      /** Проверяет сценарий: make раунд готов. */
        makeRoundReady(lobby.id(), round.roundId());
      /** Проверяет сценарий: проверяет что Exception Type. */
        assertThatExceptionOfType(LobbyException.class).isThrownBy(() -> play.answer(lobby.id(), guest.token(), round.roundId(), List.of(0, 1)));
      /** Проверяет сценарий: проверяет что. */
        assertThat(play.answer(lobby.id(), guest.token(), round.roundId(), List.of(0)).phase()).isEqualTo("RESULT");
      /** Проверяет сценарий: проверяет что. */
        assertThat(db.queryForObject("SELECT correct FROM game_quiz_answers WHERE round_id=?", Boolean.class, round.roundId())).isTrue();
    }

    /** Проверяет сценарий: все ответы должны совпадают. */
    @Test
    void allAnswersMustMatch() {
        var lobby = openPublishedRoom();
        var guest = lobbies.join(new LobbyModels.JoinRequest(lobby.code(), "Анна", null), UUID.randomUUID(), joinSecret());
        var round = play.start(lobby.id(), owner);
        UUID question = db.queryForObject("SELECT question_id FROM game_rounds WHERE id=?", UUID.class, round.roundId());
        db.update("UPDATE event_version_options SET correct=true WHERE question_id=?", question);
        db.update("UPDATE event_version_questions SET answer_rule='ALL' WHERE id=?", question);
      /** Проверяет сценарий: make раунд готов. */
        makeRoundReady(lobby.id(), round.roundId());
        var result = play.answer(lobby.id(), guest.token(), round.roundId(), List.of(1, 0));
      /** Проверяет сценарий: проверяет что. */
        assertThat(result.phase()).isEqualTo("RESULT");
      /** Проверяет сценарий: проверяет что. */
        assertThat(result.correctOptions()).containsExactly(0, 1);
      /** Проверяет сценарий: проверяет что. */
        assertThat(result.chosenOptions()).containsExactly(0, 1);
      /** Проверяет сценарий: проверяет что. */
        assertThat(db.queryForObject("SELECT correct FROM game_quiz_answers WHERE round_id=?", Boolean.class, round.roundId())).isTrue();
      /** Проверяет сценарий: проверяет что. */
        assertThat(play.answer(lobby.id(), guest.token(), round.roundId(), List.of(0, 1)).phase()).isEqualTo("RESULT");
    }

    /** Проверяет сценарий: «Своя игра» голосование и раунд round-robin соблюдают выбор правила. */
    @Test
    void jeopardyVoteAndRoundRobinRespectSelectionRules() {
        var source = question(); source.setId("choice-card");
        var source2 = question(); source2.setId("second-card");
        var access = mock(AccessService.class);
        var cards = mock(CardService.class);
        var deck = new Deck(); deck.setTitle("Космос"); deck.setType(DeckType.QUIZ);
      /** Проверяет сценарий: когда. */
        when(access.getDeckForRead("astronomy", owner)).thenReturn(deck);
      /** Проверяет сценарий: когда. */
        when(cards.list("astronomy", owner)).thenReturn(List.of(source, source2));
        var transaction = new TransactionInterceptor();
        transaction.setTransactionManager(transactionManager);
        transaction.setTransactionAttributeSource(new AnnotationTransactionAttributeSource());
        var gameService = transactional(new GameService(db, cards, access, new JsonMapper()), GameService.class, transaction);
        var lobbyService = transactional(new LobbyService(db, new SecretKeySpec(randomBytes(), "HmacSHA256"), gameService), LobbyService.class, transaction);
        for (String selection : List.of("VOTE", "VOTE_HOST", "ROUND_ROBIN")) {
            UUID event = UUID.randomUUID();
            var category = new GameModels.JeopardyCategory(UUID.randomUUID(), "Космос", "astronomy", List.of(new GameModels.JeopardyPrice("choice-card", 500), new GameModels.JeopardyPrice("second-card", 600)));
            var settings = new GameModels.JeopardySettings(List.of(category), 30, null, "MANUAL", 100, selection.equals("VOTE_HOST") ? "VOTE" : selection, selection.equals("VOTE_HOST") ? "HOST" : "ALL");
            var stage = new GameModels.Stage(UUID.randomUUID(), "JEOPARDY", "Своя игра", null, null, null, settings);
            gameService.save(event, owner, new GameModels.SaveRequest("Игра", 0L, List.of(stage)));
            var lobby = lobbyService.open(event, owner);
            var first = lobbyService.join(new LobbyModels.JoinRequest(lobby.code(), "Анна", null), UUID.randomUUID(), joinSecret());
            var second = lobbyService.join(new LobbyModels.JoinRequest(lobby.code(), "Борис", null), UUID.randomUUID(), joinSecret());
            var board = play.start(lobby.id(), owner);
            var state = play.jeopardyGuest(lobby.id(), first.token());
            UUID questionId = state.categories().getFirst().questions().getFirst().id();
            UUID secondQuestionId = state.categories().getFirst().questions().get(1).id();
          /** Проверяет сценарий: проверяет что Exception Type. */
            assertThatExceptionOfType(LobbyException.class).isThrownBy(() -> play.selectJeopardy(lobby.id(), owner, board.roundId(), questionId));
            if (selection.startsWith("VOTE")) {
              /** Проверяет сценарий: проверяет что. */
                assertThat(play.selectJeopardyPlayer(lobby.id(), first.token(), board.roundId(), questionId).phase()).isEqualTo("BOARD");
              /** Проверяет сценарий: проверяет что. */
                assertThat(play.jeopardyGuest(lobby.id(), first.token()).myVote()).isEqualTo(questionId);
                if (selection.equals("VOTE_HOST")) {
                  /** Проверяет сценарий: проверяет что. */
                    assertThat(play.selectJeopardyPlayer(lobby.id(), second.token(), board.roundId(), secondQuestionId).phase()).isEqualTo("BOARD");
                  /** Проверяет сценарий: проверяет что. */
                    assertThat(play.closeJeopardyVote(lobby.id(), owner, board.roundId()).phase()).isEqualTo("PREPARING");
                  /** Проверяет сценарий: проверяет что. */
                    assertThat(db.queryForObject("SELECT question_id FROM game_rounds WHERE id=?", UUID.class, board.roundId())).isIn(questionId, secondQuestionId);
                } else assertThat(play.selectJeopardyPlayer(lobby.id(), second.token(), board.roundId(), questionId).phase()).isEqualTo("PREPARING");
              /** Проверяет сценарий: проверяет что. */
                assertThat(play.selectJeopardyPlayer(lobby.id(), first.token(), board.roundId(), questionId).phase()).isEqualTo("PREPARING");
            } else {
              /** Проверяет сценарий: проверяет что. */
                assertThat(state.canSelect()).isTrue();
              /** Проверяет сценарий: проверяет что Exception Type. */
                assertThatExceptionOfType(LobbyException.class).isThrownBy(() -> play.selectJeopardyPlayer(lobby.id(), second.token(), board.roundId(), questionId));
                lobbyService.leave(lobby.id(), first.token());
              /** Проверяет сценарий: проверяет что. */
                assertThat(play.jeopardyGuest(lobby.id(), second.token()).canSelect()).isTrue();
              /** Проверяет сценарий: проверяет что. */
                assertThat(play.selectJeopardyPlayer(lobby.id(), second.token(), board.roundId(), questionId).phase()).isEqualTo("PREPARING");
              /** Проверяет сценарий: проверяет что. */
                assertThat(play.selectJeopardyPlayer(lobby.id(), second.token(), board.roundId(), questionId).phase()).isEqualTo("PREPARING");
            }
            lobbyService.close(lobby.id(), owner);
        }
    }

    /** Проверяет сценарий: «Своя игра» выбор принимает только первый готов игрок и баллы один раз. */
    @Test
    void jeopardyChoiceAcceptsOnlyFirstReadyPlayerAndScoresOnce() {
        UUID event = UUID.randomUUID();
        var source = question();
        source.setId("choice-card");
        var category = new GameModels.JeopardyCategory(UUID.randomUUID(), "Космос", "astronomy", List.of(new GameModels.JeopardyPrice("choice-card", 500)));
        // The setup mock returns an equivalent card, so provide this test's source explicitly.
        var access = mock(AccessService.class);
        var cards = mock(CardService.class);
        var deck = new Deck(); deck.setTitle("Космос"); deck.setType(DeckType.QUIZ);
      /** Проверяет сценарий: когда. */
        when(access.getDeckForRead("astronomy", owner)).thenReturn(deck);
      /** Проверяет сценарий: когда. */
        when(cards.list("astronomy", owner)).thenReturn(List.of(source));
        var transaction = new TransactionInterceptor();
        transaction.setTransactionManager(transactionManager);
        transaction.setTransactionAttributeSource(new AnnotationTransactionAttributeSource());
        var gameService = transactional(new GameService(db, cards, access, new JsonMapper()), GameService.class, transaction);
        var lobbyService = transactional(new LobbyService(db, new SecretKeySpec(randomBytes(), "HmacSHA256"), gameService), LobbyService.class, transaction);
        var stage = new GameModels.Stage(UUID.randomUUID(), "JEOPARDY", "Своя игра", null, null, null, new GameModels.JeopardySettings(List.of(category), 30, null, "CHOICE", 100));
        gameService.save(event, owner, new GameModels.SaveRequest("Игра", 0L, List.of(stage)));
        var lobby = lobbyService.open(event, owner);
        var first = lobbyService.join(new LobbyModels.JoinRequest(lobby.code(), "Анна", null), UUID.randomUUID(), joinSecret());
        var second = lobbyService.join(new LobbyModels.JoinRequest(lobby.code(), "Борис", null), UUID.randomUUID(), joinSecret());
        var board = play.start(lobby.id(), owner);
        UUID questionId = play.jeopardyHost(lobby.id(), owner).categories().getFirst().questions().getFirst().id();
        play.selectJeopardy(lobby.id(), owner, board.roundId(), questionId);
      /** Проверяет сценарий: make раунд готов. */
        makeRoundReady(lobby.id(), board.roundId());
        play.readyJeopardy(lobby.id(), first.token(), board.roundId());
        play.readyJeopardy(lobby.id(), second.token(), board.roundId());
      /** Проверяет сценарий: проверяет что. */
        assertThat(play.jeopardyDisplay(lobby.id(), owner).answer()).isNull();
      /** Проверяет сценарий: проверяет что. */
        assertThat(play.jeopardyDisplay(lobby.id(), owner).correctOption()).isNull();
      /** Проверяет сценарий: проверяет что Exception Type. */
        assertThatExceptionOfType(LobbyException.class).isThrownBy(() -> play.jeopardyDisplay(lobby.id(), other));
      /** Проверяет сценарий: проверяет что. */
        assertThat(play.jeopardyGuest(lobby.id(), first.token()).canAnswer()).isFalse();
      /** Проверяет сценарий: проверяет что. */
        assertThat(play.guestView(lobby.id(), first.token()).options()).isEmpty();
      /** Проверяет сценарий: проверяет что Exception Type. */
        assertThatExceptionOfType(LobbyException.class).isThrownBy(() -> play.answerJeopardy(lobby.id(), first.token(), board.roundId(), 0));
      /** Проверяет сценарий: проверяет что. */
        assertThat(play.judgeJeopardy(lobby.id(), owner, board.roundId(), false, first.playerId(), true).phase()).isEqualTo("OPEN");
      /** Проверяет сценарий: проверяет что. */
        assertThat(play.jeopardyHost(lobby.id(), owner).respondentId()).isEqualTo(second.playerId());
      /** Проверяет сценарий: проверяет что. */
        assertThat(play.judgeJeopardy(lobby.id(), owner, board.roundId(), true, second.playerId(), true).phase()).isEqualTo("RESULT");
      /** Проверяет сценарий: проверяет что. */
        assertThat(db.queryForObject("SELECT count(*) FROM game_score_entries WHERE kind='JEOPARDY'", Integer.class)).isEqualTo(2);
    }

    /** Проверяет сценарий: «Своя игра» все ответы передаёт в следующий игрок после неполный ответ. */
    @Test
    void jeopardyAllAnswersPassesToNextPlayerAfterIncompleteAnswer() {
        UUID event = UUID.randomUUID();
        var source = question();
        source.setId("choice-card");
        source.setCorrectOptions(List.of(0, 1));
        source.setAnswerRule("ALL");
        var category = new GameModels.JeopardyCategory(UUID.randomUUID(), "Космос", "astronomy", List.of(new GameModels.JeopardyPrice("choice-card", 500)));
        // The setup mock returns an equivalent card, so provide this test's source explicitly.
        var access = mock(AccessService.class);
        var cards = mock(CardService.class);
        var deck = new Deck(); deck.setTitle("Космос"); deck.setType(DeckType.QUIZ);
      /** Проверяет сценарий: когда. */
        when(access.getDeckForRead("astronomy", owner)).thenReturn(deck);
      /** Проверяет сценарий: когда. */
        when(cards.list("astronomy", owner)).thenReturn(List.of(source));
        var transaction = new TransactionInterceptor();
        transaction.setTransactionManager(transactionManager);
        transaction.setTransactionAttributeSource(new AnnotationTransactionAttributeSource());
        var gameService = transactional(new GameService(db, cards, access, new JsonMapper()), GameService.class, transaction);
        var lobbyService = transactional(new LobbyService(db, new SecretKeySpec(randomBytes(), "HmacSHA256"), gameService), LobbyService.class, transaction);
        var stage = new GameModels.Stage(UUID.randomUUID(), "JEOPARDY", "Своя игра", null, null, null, new GameModels.JeopardySettings(List.of(category), 30, null, "CHOICE", 100));
        gameService.save(event, owner, new GameModels.SaveRequest("Игра", 0L, List.of(stage)));
        var lobby = lobbyService.open(event, owner);
        var first = lobbyService.join(new LobbyModels.JoinRequest(lobby.code(), "Анна", null), UUID.randomUUID(), joinSecret());
        var second = lobbyService.join(new LobbyModels.JoinRequest(lobby.code(), "Борис", null), UUID.randomUUID(), joinSecret());
        var board = play.start(lobby.id(), owner);
        UUID questionId = play.jeopardyHost(lobby.id(), owner).categories().getFirst().questions().getFirst().id();
        play.selectJeopardy(lobby.id(), owner, board.roundId(), questionId);
      /** Проверяет сценарий: make раунд готов. */
        makeRoundReady(lobby.id(), board.roundId());
        play.readyJeopardy(lobby.id(), first.token(), board.roundId());
        play.readyJeopardy(lobby.id(), second.token(), board.roundId());
      /** Проверяет сценарий: проверяет что. */
        assertThat(play.jeopardyDisplay(lobby.id(), owner).answer()).isNull();
      /** Проверяет сценарий: проверяет что. */
        assertThat(play.jeopardyDisplay(lobby.id(), owner).correctOption()).isNull();
      /** Проверяет сценарий: проверяет что Exception Type. */
        assertThatExceptionOfType(LobbyException.class).isThrownBy(() -> play.jeopardyDisplay(lobby.id(), other));
      /** Проверяет сценарий: проверяет что. */
        assertThat(play.jeopardyGuest(lobby.id(), first.token()).canAnswer()).isFalse();
      /** Проверяет сценарий: проверяет что Exception Type. */
        assertThatExceptionOfType(LobbyException.class).isThrownBy(() -> play.answerJeopardy(lobby.id(), first.token(), board.roundId(), List.of(0, 1)));
        lobbies.leave(lobby.id(), first.token());
      /** Проверяет сценарий: проверяет что. */
        assertThat(play.jeopardyHost(lobby.id(), owner).respondentId()).isEqualTo(second.playerId());
      /** Проверяет сценарий: проверяет что. */
        assertThat(play.judgeJeopardy(lobby.id(), owner, board.roundId(), true, second.playerId(), true).phase()).isEqualTo("RESULT");
      /** Проверяет сценарий: проверяет что. */
        assertThat(db.queryForObject("SELECT count(*) FROM game_score_entries WHERE kind='JEOPARDY'", Integer.class)).isEqualTo(1);
    }

    /** Проверяет сценарий: «Своя игра» раунд выбирает нажатия и баллы один раз. */
    @Test
    void jeopardyRoundChoosesBuzzesAndScoresOnce() {
        var lobby = openPublishedRoom();
        var guest = lobbies.join(new LobbyModels.JoinRequest(lobby.code(), "Анна", null), UUID.randomUUID(), joinSecret());
        UUID version = db.queryForObject("SELECT event_version_id FROM game_sessions WHERE id=?", UUID.class, lobby.id());
        UUID stage = db.queryForObject("SELECT id FROM event_version_stages WHERE version_id=?", UUID.class, version);
        UUID question = db.queryForObject("SELECT id FROM event_version_questions WHERE stage_id=?", UUID.class, stage);
        UUID category = UUID.randomUUID();
        db.update("UPDATE event_version_stages SET type='JEOPARDY' WHERE id=?", stage);
        db.update("INSERT INTO event_version_jeopardy_categories(id, stage_id, position, title) VALUES (?, ?, 0, 'Космос')", category, stage);
        db.update("INSERT INTO event_version_jeopardy_questions(stage_id, category_id, question_id, points) VALUES (?, ?, ?, 500)", stage, category, question);
        UUID secondQuestion = UUID.randomUUID();
        db.update("INSERT INTO event_version_questions(id,stage_id,position,question,answer) SELECT ?, stage_id, 1, question, answer FROM event_version_questions WHERE id=?", secondQuestion, question);
        db.update("INSERT INTO event_version_jeopardy_questions(stage_id, category_id, question_id, points) VALUES (?, ?, ?, 300)", stage, category, secondQuestion);
        var board = play.start(lobby.id(), owner);
      /** Проверяет сценарий: проверяет что. */
        assertThat(board.phase()).isEqualTo("BOARD");
      /** Проверяет сценарий: проверяет что. */
        assertThat(play.jeopardyGuest(lobby.id(), guest.token()).answer()).isNull();
        play.selectJeopardy(lobby.id(), owner, board.roundId(), question);
      /** Проверяет сценарий: make раунд готов. */
        makeRoundReady(lobby.id(), board.roundId());
      /** Проверяет сценарий: проверяет что. */
        assertThat(play.jeopardyGuest(lobby.id(), guest.token()).answer()).isNull();
      /** Проверяет сценарий: проверяет что. */
        assertThat(play.jeopardyHost(lobby.id(), owner).answer()).isNotNull();
      /** Проверяет сценарий: проверяет что. */
        assertThat(play.jeopardyHost(lobby.id(), owner).correctOption()).isEqualTo(1);
      /** Проверяет сценарий: проверяет что. */
        assertThat(play.jeopardyGuest(lobby.id(), guest.token()).correctOption()).isNull();
      /** Проверяет сценарий: проверяет что. */
        assertThat(play.jeopardyGuest(lobby.id(), guest.token()).answer()).isNull();
      /** Проверяет сценарий: проверяет что Exception Type. */
        assertThatExceptionOfType(LobbyException.class).isThrownBy(() -> play.answer(lobby.id(), guest.token(), board.roundId(), 1));
      /** Проверяет сценарий: проверяет что Exception Type. */
        assertThatExceptionOfType(LobbyException.class).isThrownBy(() -> play.bet(lobby.id(), guest.token(), board.roundId(), 0, 1, 0));
      /** Проверяет сценарий: проверяет что. */
        assertThat(play.readyJeopardy(lobby.id(), guest.token(), board.roundId()).position()).isEqualTo(1);
        var result = play.judgeJeopardy(lobby.id(), owner, board.roundId(), true);
      /** Проверяет сценарий: проверяет что. */
        assertThat(result.phase()).isEqualTo("RESULT");
      /** Проверяет сценарий: проверяет что. */
        assertThat(play.jeopardyGuest(lobby.id(), guest.token()).answer()).isNotNull();
        play.judgeJeopardy(lobby.id(), owner, board.roundId(), true);
      /** Проверяет сценарий: проверяет что. */
        assertThat(result.scores()).singleElement().satisfies(score -> assertThat(score.balance()).isEqualTo(500));
        var next = play.next(lobby.id(), owner, board.roundId());
      /** Проверяет сценарий: проверяет что. */
        assertThat(next.phase()).isEqualTo("BOARD");
        play.selectJeopardy(lobby.id(), owner, next.roundId(), secondQuestion);
      /** Проверяет сценарий: make раунд готов. */
        makeRoundReady(lobby.id(), next.roundId());
        play.closeRound(lobby.id(), owner, next.roundId());
      /** Проверяет сценарий: проверяет что. */
        assertThat(play.judgeJeopardy(lobby.id(), owner, next.roundId(), false).scores()).singleElement().satisfies(score -> assertThat(score.balance()).isEqualTo(500));
      /** Проверяет сценарий: проверяет что. */
        assertThat(play.next(lobby.id(), owner, next.roundId()).status()).isEqualTo("FINISHED");
    }

    /** Проверяет сценарий: закрытая «Своя игра» ведущий чтение делает не переход раунд. */
    @Test
    void closedJeopardyHostReadDoesNotAdvanceTheRound() {
        var lobby = openPublishedRoom();
        lobbies.join(new LobbyModels.JoinRequest(lobby.code(), "Анна", null), UUID.randomUUID(), joinSecret());
        var round = play.start(lobby.id(), owner);
        db.update("UPDATE event_version_stages SET type='JEOPARDY' WHERE id=(SELECT stage_id FROM game_rounds WHERE id=?)", round.roundId());
        lobbies.close(lobby.id(), owner);
        db.update("UPDATE game_rounds SET opened_at=clock_timestamp()-interval '31 seconds', deadline=clock_timestamp()-interval '1 second' WHERE id=?", round.roundId());
      /** Проверяет сценарий: проверяет что. */
        assertThat(play.jeopardyHost(lobby.id(), owner).phase()).isEqualTo("PREPARING");
      /** Проверяет сценарий: проверяет что. */
        assertThat(db.queryForObject("SELECT phase FROM game_rounds WHERE id=?", String.class, round.roundId())).isEqualTo("PREPARING");
    }

    /** Проверяет сценарий: «Своя игра» использует опубликованный время и неверный ответ штраф. */
    @Test
    void jeopardyUsesPublishedTimeAndWrongAnswerPenalty() {
        var lobby = openPublishedRoom();
        var guest = lobbies.join(new LobbyModels.JoinRequest(lobby.code(), "Анна", null), UUID.randomUUID(), joinSecret());
        UUID version = db.queryForObject("SELECT event_version_id FROM game_sessions WHERE id=?", UUID.class, lobby.id());
        UUID stage = db.queryForObject("SELECT id FROM event_version_stages WHERE version_id=?", UUID.class, version);
        UUID question = db.queryForObject("SELECT id FROM event_version_questions WHERE stage_id=?", UUID.class, stage);
        UUID category = UUID.randomUUID();
        db.update("UPDATE event_version_stages SET type='JEOPARDY', seconds=17 WHERE id=?", stage);
        db.update("INSERT INTO event_version_jeopardy_settings(stage_id, wrong_penalty) VALUES (?, 35)", stage);
        db.update("INSERT INTO event_version_jeopardy_categories(id, stage_id, position, title) VALUES (?, ?, 0, 'Космос')", category, stage);
        db.update("INSERT INTO event_version_jeopardy_questions(stage_id, category_id, question_id, points) VALUES (?, ?, ?, 500)", stage, category, question);
        UUID secondQuestion = UUID.randomUUID();
        db.update("INSERT INTO event_version_questions(id,stage_id,position,question,answer) SELECT ?, stage_id, 1, question, answer FROM event_version_questions WHERE id=?", secondQuestion, question);
        db.update("INSERT INTO event_version_jeopardy_questions(stage_id, category_id, question_id, points) VALUES (?, ?, ?, 300)", stage, category, secondQuestion);
        var board = play.start(lobby.id(), owner);
        var selected = play.selectJeopardy(lobby.id(), owner, board.roundId(), question);
      /** Проверяет сценарий: проверяет что. */
        assertThat(java.time.Duration.between(selected.opensAt(), selected.deadline()).toSeconds()).isEqualTo(17);
      /** Проверяет сценарий: make раунд готов. */
        makeRoundReady(lobby.id(), board.roundId());
        play.readyJeopardy(lobby.id(), guest.token(), board.roundId());
      /** Проверяет сценарий: проверяет что. */
        assertThat(play.judgeJeopardy(lobby.id(), owner, board.roundId(), false).scores()).singleElement().satisfies(score -> assertThat(score.balance()).isEqualTo(-35));
        // Exercise compatibility for older snapshots without an explicit penalty.
        db.update("UPDATE event_version_jeopardy_settings SET wrong_penalty=NULL WHERE stage_id=?", stage);
        var next = play.next(lobby.id(), owner, board.roundId());
        play.selectJeopardy(lobby.id(), owner, next.roundId(), secondQuestion);
      /** Проверяет сценарий: make раунд готов. */
        makeRoundReady(lobby.id(), next.roundId());
        play.readyJeopardy(lobby.id(), guest.token(), next.roundId());
      /** Проверяет сценарий: проверяет что. */
        assertThat(play.judgeJeopardy(lobby.id(), owner, next.roundId(), false).scores()).singleElement().satisfies(score -> assertThat(score.balance()).isEqualTo(-335));
    }

    /** Проверяет сценарий: готовность нажатия являются упорядоченный и повторы возвращает тот же квитанция. */
    @Test
    void readinessPressesAreOrderedAndRetriesReturnTheSameReceipt() throws Exception {
        var lobby = openPublishedRoom();
        var request = new LobbyModels.JoinRequest(lobby.code(), "Игрок", null);
        var first = lobbies.join(request, UUID.randomUUID(), joinSecret());
        var second = lobbies.join(request, UUID.randomUUID(), joinSecret());
        var round = play.start(lobby.id(), owner);
      /** Проверяет сценарий: make раунд готов. */
        makeRoundReady(lobby.id(), round.roundId());
        db.update("UPDATE event_version_stages SET type='JEOPARDY' WHERE id=(SELECT stage_id FROM game_rounds WHERE id=?)", round.roundId());
        var gate = new CyclicBarrier(2);
      /** Проверяет сценарий: try. */
        try (var executor = Executors.newFixedThreadPool(2)) {
            var a = executor.submit(() -> { gate.await(10, TimeUnit.SECONDS); return buzzer.press(lobby.id(), first.token(), round.roundId()); });
            var b = executor.submit(() -> { gate.await(10, TimeUnit.SECONDS); return buzzer.press(lobby.id(), second.token(), round.roundId()); });
            var receiptA = a.get(10, TimeUnit.SECONDS);
            var receiptB = b.get(10, TimeUnit.SECONDS);
          /** Проверяет сценарий: проверяет что. */
            assertThat(List.of(receiptA.position(), receiptB.position())).containsExactlyInAnyOrder(1, 2);
            db.update("UPDATE game_rounds SET phase='RESULT' WHERE id=?", round.roundId());
          /** Проверяет сценарий: проверяет что. */
            assertThat(buzzer.press(lobby.id(), first.token(), round.roundId())).isEqualTo(receiptA);
          /** Проверяет сценарий: проверяет что Exception Type. */
            assertThatExceptionOfType(LobbyException.class).isThrownBy(() -> buzzer.press(lobby.id(), "bad-token", round.roundId()));
        }
      /** Проверяет сценарий: проверяет что. */
        assertThat(db.queryForObject("SELECT count(*) FROM game_jeopardy_presses WHERE round_id=?", Integer.class, round.roundId())).isEqualTo(2);
    }

    /** Проверяет сценарий: викторина скрывает ответ и начисляет один раз между повторы. */
    @Test
    void quizHidesAnswerAndAwardsOnceAcrossRetries() {
        var lobby = openPublishedRoom();
        var request = new LobbyModels.JoinRequest(lobby.code(), "Игрок", null);
        var a = lobbies.join(request, UUID.randomUUID(), joinSecret());
        var b = lobbies.join(request, UUID.randomUUID(), joinSecret());
        var start = play.start(lobby.id(), owner);
        UUID answerImage = UUID.randomUUID();
        db.update("UPDATE event_version_questions SET image_id=?, source_deck_id=? WHERE id=(SELECT question_id FROM game_rounds WHERE id=?)", answerImage, "0123456789abcdef01234567", start.roundId());
      /** Проверяет сценарий: проверяет что. */
        assertThat(start.status()).isEqualTo("RUNNING");
      /** Проверяет сценарий: проверяет что. */
        assertThat(start.phase()).isEqualTo("PREPARING");
        var aView = play.guestView(lobby.id(), a.token());
        var bView = play.guestView(lobby.id(), b.token());
      /** Проверяет сценарий: проверяет что Exception Type. */
        assertThatExceptionOfType(LobbyException.class).isThrownBy(() -> play.guestView(lobby.id(), joinSecret()))
            .satisfies(failure -> assertThat(failure.status()).isEqualTo(HttpStatus.UNAUTHORIZED));
      /** Проверяет сценарий: проверяет что. */
        assertThat(aView.correctOption()).isNull();
      /** Проверяет сценарий: проверяет что. */
        assertThat(aView.opensAt()).isEqualTo(bView.opensAt()).isEqualTo(start.opensAt());
      /** Проверяет сценарий: проверяет что. */
        assertThat(aView.question()).isNull();
      /** Проверяет сценарий: проверяет что. */
        assertThat(aView.options()).isEmpty();
      /** Проверяет сценарий: проверяет что. */
        assertThat(bView.question()).isNull();
      /** Проверяет сценарий: проверяет что. */
        assertThat(bView.options()).isEmpty();
      /** Проверяет сценарий: проверяет что Exception Type. */
        assertThatExceptionOfType(LobbyException.class).isThrownBy(() -> play.answer(lobby.id(), a.token(), start.roundId(), 1));
      /** Проверяет сценарий: проверяет что Exception Type. */
        assertThatExceptionOfType(LobbyException.class).isThrownBy(() -> play.answer(lobby.id(), b.token(), start.roundId(), 1));
      /** Проверяет сценарий: make раунд готов. */
        makeRoundReady(lobby.id(), start.roundId());
      /** Проверяет сценарий: проверяет что. */
        assertThat(play.guestView(lobby.id(), a.token()).image()).isNull();
      /** Проверяет сценарий: проверяет что Exception Type. */
        assertThatExceptionOfType(LobbyException.class).isThrownBy(() -> play.hostView(lobby.id(), other));
        var first = play.answer(lobby.id(), a.token(), start.roundId(), 1);
      /** Проверяет сценарий: проверяет что. */
        assertThat(first.chosenOption()).isEqualTo(1);
      /** Проверяет сценарий: проверяет что. */
        assertThat(first.scores()).allMatch(score -> score.change() == 0);
      /** Проверяет сценарий: проверяет что. */
        assertThat(first.correctOption()).isNull();
      /** Проверяет сценарий: проверяет что Exception Type. */
        assertThatExceptionOfType(LobbyException.class).isThrownBy(() -> play.answer(lobby.id(), a.token(), start.roundId(), 0));
        var revealed = play.answer(lobby.id(), b.token(), start.roundId(), 0);
      /** Проверяет сценарий: проверяет что. */
        assertThat(revealed.scores()).filteredOn(score -> score.id().equals(a.playerId())).singleElement().satisfies(score -> assertThat(score.change()).isEqualTo(100));
      /** Проверяет сценарий: проверяет что. */
        assertThat(revealed.image()).isEqualTo(new ImageRef("decks/0123456789abcdef01234567", answerImage));
      /** Проверяет сценарий: проверяет что. */
        assertThat(revealed.correctOption()).isEqualTo(1);
      /** Проверяет сценарий: проверяет что. */
        assertThat(revealed.phase()).isEqualTo("RESULT");
      /** Проверяет сценарий: проверяет что. */
        assertThat(play.answer(lobby.id(), a.token(), start.roundId(), 1).phase()).isEqualTo("RESULT");
      /** Проверяет сценарий: проверяет что. */
        assertThat(db.queryForObject("SELECT count(*) FROM game_score_entries WHERE kind='QUIZ'", Integer.class)).isEqualTo(2);
      /** Проверяет сценарий: проверяет что. */
        assertThat(db.queryForObject("SELECT sum(amount) FROM game_score_entries WHERE player_id=?", Long.class, a.playerId())).isEqualTo(100L);
      /** Проверяет сценарий: проверяет что. */
        assertThat(play.next(lobby.id(), owner, start.roundId()).status()).isEqualTo("FINISHED");
      /** Проверяет сценарий: проверяет что. */
        assertThat(play.next(lobby.id(), owner, start.roundId()).status()).isEqualTo("FINISHED");
    }

    /** Проверяет сценарий: рынок видео требует ведущий старт и раскрывает только после воспроизведение. */
    @Test
    void marketVideoRequiresHostStartAndRevealsOnlyAfterPlayback() {
        UUID event = UUID.randomUUID();
        games.save(event, owner, new GameModels.SaveRequest("Игра", 0L, List.of(), 100));
        UUID video = UUID.randomUUID();
        db.update("INSERT INTO market_video_assets(id,event_id,duration_ms,size_bytes) VALUES (?,?,?,?)", video, event, 10000, 123);
        var config = new GameModels.MarketSettings("Что произойдёт?", "Да", "Нет", 60, 1, 100, true, true, "NONE", 0, "NONE", 0, null, 1, video);
        games.save(event, owner, new GameModels.SaveRequest("Игра", 1L, List.of(new GameModels.Stage(UUID.randomUUID(), "MARKET", "Прогноз", null, null, config)), 100));
        var lobby = lobbies.open(event, owner);
        var guest = lobbies.join(new LobbyModels.JoinRequest(lobby.code(), "Игрок", null), UUID.randomUUID(), joinSecret());
        var round = play.start(lobby.id(), owner);
      /** Проверяет сценарий: make раунд готов. */
        makeRoundReady(lobby.id(), round.roundId());
        play.bet(lobby.id(), guest.token(), round.roundId(), 1, 40, 0);
      /** Проверяет сценарий: проверяет что Exception Type. */
        assertThatExceptionOfType(com.cards.commons.web.NotFoundException.class).isThrownBy(() -> play.marketVideo(lobby.id(), owner, video));
      /** Проверяет сценарий: проверяет что Exception Type. */
        assertThatExceptionOfType(LobbyException.class).isThrownBy(() -> play.startMarketVideo(lobby.id(), owner, round.roundId()));
        play.closeRound(lobby.id(), owner, round.roundId());
      /** Проверяет сценарий: проверяет что Exception Type. */
        assertThatExceptionOfType(LobbyException.class).isThrownBy(() -> play.revealPresetMarket(lobby.id(), owner, round.roundId()));
      /** Проверяет сценарий: проверяет что Exception Type. */
        assertThatExceptionOfType(LobbyException.class).isThrownBy(() -> play.startMarketVideo(lobby.id(), other, round.roundId()));
      /** Проверяет сценарий: проверяет что. */
        assertThat(play.startMarketVideo(lobby.id(), owner, round.roundId()).marketVideoStarted()).isTrue();
      /** Проверяет сценарий: проверяет что. */
        assertThat(play.marketVideo(lobby.id(), owner, video).videoId()).isEqualTo(video);
      /** Проверяет сценарий: проверяет что. */
        assertThat(play.guestView(lobby.id(), guest.token()).marketVideoId()).isNull();
      /** Проверяет сценарий: проверяет что. */
        assertThat(play.guestView(lobby.id(), guest.token()).correctOption()).isNull();
      /** Проверяет сценарий: проверяет что Exception Type. */
        assertThatExceptionOfType(LobbyException.class).isThrownBy(() -> play.finishMarketVideo(lobby.id(), owner, round.roundId(), false));
        db.update("UPDATE game_market_reveals SET started_at=clock_timestamp()-interval '11 seconds' WHERE round_id=?", round.roundId());
      /** Проверяет сценарий: проверяет что. */
        assertThat(play.finishMarketVideo(lobby.id(), owner, round.roundId(), false).correctOption()).isEqualTo(1);
      /** Проверяет сценарий: проверяет что. */
        assertThat(play.finishMarketVideo(lobby.id(), owner, round.roundId(), false).correctOption()).isEqualTo(1);
      /** Проверяет сценарий: проверяет что. */
        assertThat(db.queryForObject("SELECT count(*) FROM game_score_entries WHERE kind='MARKET'", Integer.class)).isEqualTo(1);
    }

    /** Проверяет сценарий: заранее заданный рынок исход остаётся скрытый и может только быть раскрыт по ведущий один раз. */
    @Test
    void presetMarketOutcomeStaysHiddenAndCanOnlyBeRevealedByHostOnce() {
        UUID event = UUID.randomUUID();
        var config = new GameModels.MarketSettings("Что произойдёт?", "Да", "Нет", 60, 1, 100, true, true, "NONE", 0, "NONE", 0, null, 1);
        games.save(event, owner, new GameModels.SaveRequest("Игра", 0L, List.of(new GameModels.Stage(UUID.randomUUID(), "MARKET", "Прогноз", null, null, config)), 100));
        var lobby = lobbies.open(event, owner);
        var guest = lobbies.join(new LobbyModels.JoinRequest(lobby.code(), "Игрок", null), UUID.randomUUID(), joinSecret());
        var round = play.start(lobby.id(), owner);
      /** Проверяет сценарий: make раунд готов. */
        makeRoundReady(lobby.id(), round.roundId());
        play.bet(lobby.id(), guest.token(), round.roundId(), 1, 40, 0);
      /** Проверяет сценарий: проверяет что. */
        assertThat(play.guestView(lobby.id(), guest.token()).correctOption()).isNull();
      /** Проверяет сценарий: проверяет что Exception Type. */
        assertThatExceptionOfType(LobbyException.class).isThrownBy(() -> play.revealPresetMarket(lobby.id(), owner, round.roundId()));
        play.closeRound(lobby.id(), owner, round.roundId());
      /** Проверяет сценарий: проверяет что Exception Type. */
        assertThatExceptionOfType(LobbyException.class).isThrownBy(() -> play.resolve(lobby.id(), owner, round.roundId(), 0));
      /** Проверяет сценарий: проверяет что Exception Type. */
        assertThatExceptionOfType(LobbyException.class).isThrownBy(() -> play.finishMarketVideo(lobby.id(), owner, round.roundId(), true));
      /** Проверяет сценарий: проверяет что Exception Type. */
        assertThatExceptionOfType(LobbyException.class).isThrownBy(() -> play.revealPresetMarket(lobby.id(), other, round.roundId()));
      /** Проверяет сценарий: проверяет что. */
        assertThat(play.guestView(lobby.id(), guest.token()).correctOption()).isNull();
      /** Проверяет сценарий: проверяет что. */
        assertThat(play.revealPresetMarket(lobby.id(), owner, round.roundId()).correctOption()).isEqualTo(1);
      /** Проверяет сценарий: проверяет что. */
        assertThat(play.revealPresetMarket(lobby.id(), owner, round.roundId()).correctOption()).isEqualTo(1);
      /** Проверяет сценарий: проверяет что. */
        assertThat(db.queryForObject("SELECT count(*) FROM game_score_entries WHERE kind='MARKET'", Integer.class)).isEqualTo(1);
    }

    /** Проверяет сценарий: рынок резервирует балансы и рассчитывает банк только один раз. */
    @Test
    void marketReservesBalancesAndSettlesPoolOnlyOnce() {
        UUID event = UUID.randomUUID();
        UUID imageId = UUID.randomUUID();
        var config = new GameModels.MarketSettings("Утонет ли Губка Боб?", "Да", "Нет", 60, 1, 100, true, true, "NONE", 0, "PENALTY", 5, imageId);
        var stage = new GameModels.Stage(UUID.randomUUID(), "MARKET", "Прогноз", null, null, config);
        games.save(event, owner, new GameModels.SaveRequest("Игра", 0L, List.of(stage), 100));
        var lobby = lobbies.open(event, owner);
        var request = new LobbyModels.JoinRequest(lobby.code(), "Игрок", null);
        var a = lobbies.join(request, UUID.randomUUID(), joinSecret());
        var b = lobbies.join(request, UUID.randomUUID(), joinSecret());
        var round = play.start(lobby.id(), owner);
      /** Проверяет сценарий: проверяет что. */
        assertThat(round.image()).isNull();
      /** Проверяет сценарий: make раунд готов. */
        makeRoundReady(lobby.id(), round.roundId());
      /** Проверяет сценарий: проверяет что. */
        assertThat(play.guestView(lobby.id(), a.token()).image()).isEqualTo(new ImageRef("events/" + event, imageId));
      /** Проверяет сценарий: проверяет что. */
        assertThat(play.hostView(lobby.id(), owner).marketStats()).isEqualTo(new MarketStats(0, 0, 0, 0, true));
      /** Проверяет сценарий: проверяет что. */
        assertThat(play.bet(lobby.id(), a.token(), round.roundId(), 0, 40, 0).availableBalance()).isEqualTo(60L);
        // A host correction cannot invalidate a previously accepted market reservation.
      /** Проверяет сценарий: проверяет что Exception Type. */
        assertThatExceptionOfType(LobbyException.class).isThrownBy(() -> play.adjust(lobby.id(), owner, UUID.randomUUID(), a.playerId(), -61, "Коррекция"));
      /** Проверяет сценарий: проверяет что. */
        assertThat(play.adjustments(lobby.id(), owner)).isEmpty();
      /** Проверяет сценарий: проверяет что. */
        assertThat(play.bet(lobby.id(), a.token(), round.roundId(), 0, 0, 1).availableBalance()).isEqualTo(100L);
        play.bet(lobby.id(), a.token(), round.roundId(), 0, 40, 2);
      /** Проверяет сценарий: проверяет что Exception Type. */
        assertThatExceptionOfType(LobbyException.class).isThrownBy(() -> play.bet(lobby.id(), a.token(), round.roundId(), 0, 0, 1));
        play.bet(lobby.id(), a.token(), round.roundId(), 0, 50, 3);
        play.bet(lobby.id(), a.token(), round.roundId(), 0, 40, 4);
        play.bet(lobby.id(), b.token(), round.roundId(), 1, 60, 0);
      /** Проверяет сценарий: проверяет что. */
        assertThat(play.hostView(lobby.id(), owner).marketStats()).isEqualTo(new MarketStats(1, 1, 40, 60, true));
      /** Проверяет сценарий: проверяет что. */
        assertThat(play.guestView(lobby.id(), a.token()).marketStats()).isEqualTo(new MarketStats(1, 1, 40, 60, true));
        play.bet(lobby.id(), b.token(), round.roundId(), 0, 10, 0);
      /** Проверяет сценарий: проверяет что. */
        assertThat(play.hostView(lobby.id(), owner).marketStats()).isEqualTo(new MarketStats(2, 1, 50, 60, true));
        play.bet(lobby.id(), b.token(), round.roundId(), 0, 0, 1);
        db.update("UPDATE event_version_market_settings SET show_pool=false");
      /** Проверяет сценарий: проверяет что. */
        assertThat(play.hostView(lobby.id(), owner).marketStats()).isEqualTo(new MarketStats(1, 1, 40, 60, false));
      /** Проверяет сценарий: проверяет что. */
        assertThat(play.hostView(lobby.id(), owner).pool()).isEqualTo(100L);
      /** Проверяет сценарий: проверяет что. */
        assertThat(play.guestView(lobby.id(), a.token()).marketStats()).isNull();
      /** Проверяет сценарий: проверяет что. */
        assertThat(play.guestView(lobby.id(), a.token()).pool()).isNull();
        db.update("UPDATE event_version_market_settings SET show_pool=true");
      /** Проверяет сценарий: проверяет что Exception Type. */
        assertThatExceptionOfType(LobbyException.class).isThrownBy(() -> play.bet(lobby.id(), a.token(), round.roundId(), 1, 61, 0));
      /** Проверяет сценарий: проверяет что. */
        assertThat(play.closeRound(lobby.id(), owner, round.roundId()).phase()).isEqualTo("AWAIT_RESULT");
      /** Проверяет сценарий: проверяет что. */
        assertThat(play.bet(lobby.id(), a.token(), round.roundId(), 0, 40, 0).phase()).isEqualTo("AWAIT_RESULT");
        var result = play.resolve(lobby.id(), owner, round.roundId(), 0);
      /** Проверяет сценарий: проверяет что. */
        assertThat(result.phase()).isEqualTo("RESULT");
      /** Проверяет сценарий: проверяет что. */
        assertThat(result.correctOption()).isZero();
      /** Проверяет сценарий: проверяет что. */
        assertThat(play.resolve(lobby.id(), owner, round.roundId(), 0).phase()).isEqualTo("RESULT");
      /** Проверяет сценарий: проверяет что. */
        assertThat(play.guestView(lobby.id(), a.token()).availableBalance()).isEqualTo(160L);
      /** Проверяет сценарий: проверяет что. */
        assertThat(db.queryForObject("SELECT sum(amount) FROM game_score_entries WHERE player_id=?", Long.class, a.playerId())).isEqualTo(160L);
      /** Проверяет сценарий: проверяет что. */
        assertThat(db.queryForObject("SELECT sum(amount) FROM game_score_entries WHERE player_id=?", Long.class, b.playerId())).isEqualTo(40L);
      /** Проверяет сценарий: проверяет что. */
        assertThat(db.queryForObject("SELECT count(*) FROM game_score_entries WHERE kind='MARKET'", Integer.class)).isEqualTo(2);
    }

    /** Проверяет сценарий: аукцион событие. */
    private UUID auctionEvent(GameModels.AuctionSettings settings) {
        /** Проверяет сценарий: аукцион событие. */
        return auctionEvent(settings, 100);
    }

    /** Проверяет сценарий: аукцион событие. */
    private UUID auctionEvent(GameModels.AuctionSettings settings, int initialBalance) {
        UUID event = UUID.randomUUID();
        var stage = new GameModels.Stage(UUID.randomUUID(), "AUCTION", "Аукцион", null, null, null, null, settings);
        games.save(event, owner, new GameModels.SaveRequest("Аукцион", 0L, List.of(stage), initialBalance));
        games.publish(event, owner, 1);
        return event;
    }

    /** Проверяет сценарий: по таймеру аукцион валидирует ставки расширяет только около дедлайн и списывает один раз. */
    @Test
    void timedAuctionValidatesBidsExtendsOnlyNearDeadlineAndChargesOnce() {
        UUID imageId = UUID.randomUUID();
        var lot = new GameModels.AuctionLot(UUID.randomUUID(), "Лот", "Описание", "Награда", 50, imageId);
        var settings = new GameModels.AuctionSettings(60, 10, 15, "TIMED", "LINEAR", "HIGHEST_BID", "SKIP", List.of(lot));
        UUID event = auctionEvent(settings);
        var lobby = lobbies.open(event, owner);
        var a = lobbies.join(new LobbyModels.JoinRequest(lobby.code(), "Анна", null), UUID.randomUUID(), joinSecret());
        var b = lobbies.join(new LobbyModels.JoinRequest(lobby.code(), "Борис", null), UUID.randomUUID(), joinSecret());
        var started = play.start(lobby.id(), owner);
      /** Проверяет сценарий: проверяет что. */
        assertThat(started.type()).isEqualTo("AUCTION");
      /** Проверяет сценарий: проверяет что. */
        assertThat(started.phase()).isEqualTo("PREPARING");
      /** Проверяет сценарий: проверяет что. */
        assertThat(play.guestView(lobby.id(), a.token()).image()).isEqualTo(new ImageRef("events/" + event, imageId));
        var ready = play.auctionHost(lobby.id(), owner);
        db.update("UPDATE game_rounds SET deadline=clock_timestamp()+(deadline-opened_at), opened_at=clock_timestamp()-interval '1 millisecond' WHERE id=?", started.roundId());
        ready = play.auctionHost(lobby.id(), owner);
      /** Проверяет сценарий: проверяет что. */
        assertThat(ready.phase()).isEqualTo("OPEN");
      /** Проверяет сценарий: проверяет что. */
        assertThat(ready.lot().imageId()).isEqualTo(imageId);
      /** Проверяет сценарий: проверяет что. */
        assertThat(ready.minimumBid()).isEqualTo(50);
      /** Проверяет сценарий: проверяет что. */
        assertThat(ready.deadline()).isNotNull();
        Instant firstDeadline = ready.deadline();

        UUID firstCommand = UUID.randomUUID();
      /** Проверяет сценарий: проверяет что Exception Type. */
        assertThatExceptionOfType(LobbyException.class).isThrownBy(() -> play.auctionBid(lobby.id(), a.token(), started.roundId(), UUID.randomUUID(), 49));
      /** Проверяет сценарий: проверяет что Exception Type. */
        assertThatExceptionOfType(LobbyException.class).isThrownBy(() -> play.auctionBid(lobby.id(), a.token(), started.roundId(), UUID.randomUUID(), 101));
        var first = play.auctionBid(lobby.id(), a.token(), started.roundId(), firstCommand, 50);
      /** Проверяет сценарий: проверяет что. */
        assertThat(first.leaderId()).isEqualTo(a.playerId());
      /** Проверяет сценарий: проверяет что. */
        assertThat(first.minimumBid()).isEqualTo(60);
      /** Проверяет сценарий: проверяет что. */
        assertThat(first.balance()).isEqualTo(100);
      /** Проверяет сценарий: проверяет что. */
        assertThat(first.myBid()).isEqualTo(50);
        // Early bids do not move a deadline that is farther away than the extension window.
      /** Проверяет сценарий: проверяет что. */
        assertThat(first.deadline()).isEqualTo(firstDeadline);
      /** Проверяет сценарий: проверяет что. */
        assertThat(play.auctionBid(lobby.id(), a.token(), started.roundId(), firstCommand, 50).bids()).isEmpty();
      /** Проверяет сценарий: проверяет что Exception Type. */
        assertThatExceptionOfType(LobbyException.class).isThrownBy(() -> play.auctionBid(lobby.id(), a.token(), started.roundId(), firstCommand, 60));
      /** Проверяет сценарий: проверяет что Exception Type. */
        assertThatExceptionOfType(LobbyException.class).isThrownBy(() -> play.adjust(lobby.id(), owner, UUID.randomUUID(), a.playerId(), -51, "Коррекция"));
      /** Проверяет сценарий: проверяет что. */
        assertThat(play.adjust(lobby.id(), owner, UUID.randomUUID(), a.playerId(), -1, "Коррекция").scores()).hasSize(2);

        // Move the lot into the last 15 seconds: the next bid extends it to a full window from now.
        db.update("UPDATE game_rounds SET deadline=clock_timestamp()+interval '5 seconds' WHERE id=?", started.roundId());
        Instant beforeBid = db.queryForObject("SELECT clock_timestamp()", Timestamp.class).toInstant();
        var second = play.auctionBid(lobby.id(), b.token(), started.roundId(), UUID.randomUUID(), 60);
      /** Проверяет сценарий: проверяет что. */
        assertThat(second.leaderId()).isEqualTo(b.playerId());
      /** Проверяет сценарий: проверяет что. */
        assertThat(second.minimumBid()).isEqualTo(70);
      /** Проверяет сценарий: проверяет что. */
        assertThat(second.deadline()).isAfter(beforeBid.plusSeconds(13));
      /** Проверяет сценарий: проверяет что. */
        assertThat(second.deadline()).isAfter(beforeBid.plusSeconds(5));
        // The leader may raise their own bid.
      /** Проверяет сценарий: проверяет что. */
        assertThat(play.auctionBid(lobby.id(), a.token(), started.roundId(), UUID.randomUUID(), 70).leaderId()).isEqualTo(a.playerId());
        var top = play.auctionBid(lobby.id(), b.token(), started.roundId(), UUID.randomUUID(), 80);
      /** Проверяет сценарий: проверяет что. */
        assertThat(top.leaderName()).isEqualTo("Борис");

        var result = play.auctionClose(lobby.id(), owner, started.roundId());
      /** Проверяет сценарий: проверяет что. */
        assertThat(result.phase()).isEqualTo("RESULT");
      /** Проверяет сценарий: проверяет что. */
        assertThat(result.winnerId()).isEqualTo(b.playerId());
      /** Проверяет сценарий: проверяет что. */
        assertThat(result.winningBid()).isEqualTo(80L);
      /** Проверяет сценарий: проверяет что. */
        assertThat(db.queryForObject("SELECT sum(amount) FROM game_score_entries WHERE player_id=? AND kind='AUCTION'", Long.class, b.playerId())).isEqualTo(-80L);
      /** Проверяет сценарий: проверяет что. */
        assertThat(db.queryForObject("SELECT sum(amount) FROM game_score_entries WHERE player_id=?", Long.class, a.playerId())).isEqualTo(99L);
        // Repeating close neither changes the winner nor charges again.
        var repeated = play.auctionClose(lobby.id(), owner, started.roundId());
      /** Проверяет сценарий: проверяет что. */
        assertThat(repeated.winnerId()).isEqualTo(b.playerId());
      /** Проверяет сценарий: проверяет что. */
        assertThat(db.queryForObject("SELECT count(*) FROM game_score_entries WHERE kind='AUCTION'", Integer.class)).isEqualTo(1);
      /** Проверяет сценарий: проверяет что. */
        assertThat(play.next(lobby.id(), owner, started.roundId()).status()).isEqualTo("FINISHED");
      /** Проверяет сценарий: проверяет что. */
        assertThat(db.queryForObject("SELECT count(*) FROM game_auction_bids WHERE round_id=?", Integer.class, started.roundId())).isEqualTo(4);
    }

    /** Проверяет сценарий: ведущий закрытая аукцион имеет нет таймер и наибольшая ставка всегда побеждает. */
    @Test
    void hostClosedAuctionHasNoTimerAndTheHighestBidAlwaysWins() {
        var lot = new GameModels.AuctionLot(UUID.randomUUID(), "Лот", "", "Приз", 100);
        var settings = new GameModels.AuctionSettings(60, 10, 15, "HOST", "EXPONENTIAL", "HIGHEST_BID", "SKIP", List.of(lot));
        UUID event = auctionEvent(settings, 500);
        var lobby = lobbies.open(event, owner);
        var a = lobbies.join(new LobbyModels.JoinRequest(lobby.code(), "Анна", null), UUID.randomUUID(), joinSecret());
        var b = lobbies.join(new LobbyModels.JoinRequest(lobby.code(), "Борис", null), UUID.randomUUID(), joinSecret());
        var started = play.start(lobby.id(), owner);
        db.update("UPDATE game_rounds SET opened_at=clock_timestamp()-interval '1 millisecond' WHERE id=?", started.roundId());
        var ready = play.auctionHost(lobby.id(), owner);
      /** Проверяет сценарий: проверяет что. */
        assertThat(ready.phase()).isEqualTo("OPEN");
      /** Проверяет сценарий: проверяет что. */
        assertThat(ready.closeMode()).isEqualTo("HOST");
      /** Проверяет сценарий: проверяет что. */
        assertThat(ready.deadline()).isNull();
      /** Проверяет сценарий: проверяет что. */
        assertThat(ready.minimumBid()).isEqualTo(100);
      /** Проверяет сценарий: проверяет что. */
        assertThat(play.auctionBid(lobby.id(), a.token(), started.roundId(), UUID.randomUUID(), 100).minimumBid()).isEqualTo(110);
      /** Проверяет сценарий: проверяет что. */
        assertThat(play.auctionBid(lobby.id(), b.token(), started.roundId(), UUID.randomUUID(), 110).minimumBid()).isEqualTo(130);
      /** Проверяет сценарий: проверяет что. */
        assertThat(play.auctionBid(lobby.id(), b.token(), started.roundId(), UUID.randomUUID(), 130).minimumBid()).isEqualTo(170);
      /** Проверяет сценарий: проверяет что Exception Type. */
        assertThatExceptionOfType(LobbyException.class).isThrownBy(() -> play.auctionBid(lobby.id(), a.token(), started.roundId(), UUID.randomUUID(), 169));
        play.auctionBid(lobby.id(), a.token(), started.roundId(), UUID.randomUUID(), 170);
        var hostState = play.auctionHost(lobby.id(), owner);
      /** Проверяет сценарий: проверяет что. */
        assertThat(hostState.currentBid()).isEqualTo(170L);
      /** Проверяет сценарий: проверяет что. */
        assertThat(hostState.bids()).hasSize(4);
        // The generic round endpoint cannot close an auction behind the host's back.
      /** Проверяет сценарий: проверяет что Exception Type. */
        assertThatExceptionOfType(LobbyException.class).isThrownBy(() -> play.closeRound(lobby.id(), owner, started.roundId()));
        var resolved = play.auctionClose(lobby.id(), owner, started.roundId());
      /** Проверяет сценарий: проверяет что. */
        assertThat(resolved.winnerId()).isEqualTo(a.playerId());
      /** Проверяет сценарий: проверяет что. */
        assertThat(resolved.winningBid()).isEqualTo(170L);
      /** Проверяет сценарий: проверяет что. */
        assertThat(db.queryForObject("SELECT sum(amount) FROM game_score_entries WHERE player_id=?", Long.class, a.playerId())).isEqualTo(330L);
      /** Проверяет сценарий: проверяет что. */
        assertThat(db.queryForObject("SELECT sum(amount) FROM game_score_entries WHERE player_id=?", Long.class, b.playerId())).isEqualTo(500L);
        var repeated = play.auctionClose(lobby.id(), owner, started.roundId());
      /** Проверяет сценарий: проверяет что. */
        assertThat(repeated.winnerId()).isEqualTo(a.playerId());
      /** Проверяет сценарий: проверяет что. */
        assertThat(db.queryForObject("SELECT count(*) FROM game_score_entries WHERE kind='AUCTION'", Integer.class)).isEqualTo(1);
    }

    /** Проверяет сценарий: аукцион без ставки пропускает лот и переходит в следующий один. */
    @Test
    void auctionWithoutBidsSkipsLotAndMovesToTheNextOne() {
        var first = new GameModels.AuctionLot(UUID.randomUUID(), "Первый", "", "Приз", 10);
        var second = new GameModels.AuctionLot(UUID.randomUUID(), "Второй", "", "Приз", 20);
        var settings = new GameModels.AuctionSettings(60, 10, 0, "TIMED", "LINEAR", "HIGHEST_BID", "SKIP", List.of(first, second));
        UUID event = auctionEvent(settings);
        var lobby = lobbies.open(event, owner);
        var guest = lobbies.join(new LobbyModels.JoinRequest(lobby.code(), "Анна", null), UUID.randomUUID(), joinSecret());
        var started = play.start(lobby.id(), owner);
        db.update("UPDATE game_rounds SET opened_at=clock_timestamp()-interval '1 millisecond' WHERE id=?", started.roundId());
        play.auctionHost(lobby.id(), owner);
        var firstResult = play.auctionClose(lobby.id(), owner, started.roundId());
      /** Проверяет сценарий: проверяет что. */
        assertThat(firstResult.phase()).isEqualTo("RESULT");
      /** Проверяет сценарий: проверяет что. */
        assertThat(firstResult.winnerId()).isNull();
      /** Проверяет сценарий: проверяет что. */
        assertThat(db.queryForObject("SELECT count(*) FROM game_score_entries WHERE kind='AUCTION'", Integer.class)).isZero();
        var secondRound = play.next(lobby.id(), owner, started.roundId());
      /** Проверяет сценарий: проверяет что. */
        assertThat(secondRound.roundId()).isNotEqualTo(started.roundId());
      /** Проверяет сценарий: проверяет что. */
        assertThat(secondRound.phase()).isEqualTo("PREPARING");
        db.update("UPDATE game_rounds SET opened_at=clock_timestamp()-interval '1 millisecond' WHERE id=?", secondRound.roundId());
        var secondState = play.auctionGuest(lobby.id(), guest.token());
      /** Проверяет сценарий: проверяет что. */
        assertThat(secondState.lot().title()).isEqualTo("Второй");
        // Expiry closes a timed lot without bids automatically on the next read.
        db.update("UPDATE game_rounds SET deadline=clock_timestamp()-interval '1 second' WHERE id=?", secondRound.roundId());
        var expired = play.auctionHost(lobby.id(), owner);
      /** Проверяет сценарий: проверяет что. */
        assertThat(expired.phase()).isEqualTo("RESULT");
      /** Проверяет сценарий: проверяет что. */
        assertThat(expired.winnerId()).isNull();
      /** Проверяет сценарий: проверяет что. */
        assertThat(play.next(lobby.id(), owner, secondRound.roundId()).status()).isEqualTo("FINISHED");
    }

    /** Проверяет сценарий: одновременный разные ответы принимает только один. */
    @Test
    void simultaneousDifferentAnswersAcceptOnlyOne() throws Exception {
        var lobby = openPublishedRoom();
        var request = new LobbyModels.JoinRequest(lobby.code(), "Игрок", null);
        var a = lobbies.join(request, UUID.randomUUID(), joinSecret());
        lobbies.join(request, UUID.randomUUID(), joinSecret());
        var round = play.start(lobby.id(), owner);
      /** Проверяет сценарий: make раунд готов. */
        makeRoundReady(lobby.id(), round.roundId());
        var gate = new CyclicBarrier(2);
      /** Проверяет сценарий: try. */
        try (var executor = Executors.newFixedThreadPool(2)) {
            var first = executor.submit(() -> tryAnswerTogether(gate, lobby.id(), a.token(), round.roundId(), 0));
            var second = executor.submit(() -> tryAnswerTogether(gate, lobby.id(), a.token(), round.roundId(), 1));
          /** Проверяет сценарий: проверяет что. */
            assertThat(List.of(first.get(15, TimeUnit.SECONDS), second.get(15, TimeUnit.SECONDS))).containsExactlyInAnyOrder(HttpStatus.OK, HttpStatus.CONFLICT);
        }
      /** Проверяет сценарий: проверяет что. */
        assertThat(db.queryForObject("SELECT count(*) FROM game_quiz_answers WHERE round_id=?", Integer.class, round.roundId())).isEqualTo(1);
    }

    /** Проверяет сценарий: try ответ вместе. */
    private HttpStatus tryAnswerTogether(CyclicBarrier gate, UUID session, String token, UUID round, int option) throws Exception {
        gate.await(10, TimeUnit.SECONDS);
        try { play.answer(session, token, round, option); return HttpStatus.OK; }
        catch (LobbyException failure) { return failure.status(); }
    }

    /** Проверяет сценарий: викторина и рынок переход в порядок и сохраняет между читает. */
    @Test
    void quizAndMarketAdvanceInOrderAndPersistAcrossReads() {
        UUID event = UUID.randomUUID();
        var quiz = new GameModels.Stage(UUID.randomUUID(), "QUIZ", "Астрономия", "astronomy", new GameModels.QuizSettings(30, 500, 200, 0), null);
        var config = new GameModels.MarketSettings("Произойдёт событие?", "Да", "Нет", 60, 1, 1000, true, true, "NONE", 0, "NONE", 0);
        var market = new GameModels.Stage(UUID.randomUUID(), "MARKET", "Прогноз", null, null, config);
        games.save(event, owner, new GameModels.SaveRequest("Игра", 0L, List.of(quiz, market), 100));
        var lobby = lobbies.open(event, owner);
        var guest = lobbies.join(new LobbyModels.JoinRequest(lobby.code(), "Анна", null), UUID.randomUUID(), joinSecret());
        var first = play.start(lobby.id(), owner);
      /** Проверяет сценарий: make раунд готов. */
        makeRoundReady(lobby.id(), first.roundId());
      /** Проверяет сценарий: проверяет что. */
        assertThat(first.type()).isEqualTo("QUIZ");
      /** Проверяет сценарий: проверяет что. */
        assertThat(play.answer(lobby.id(), guest.token(), first.roundId(), 1).phase()).isEqualTo("RESULT");
        var second = play.next(lobby.id(), owner, first.roundId());
      /** Проверяет сценарий: make раунд готов. */
        makeRoundReady(lobby.id(), second.roundId());
      /** Проверяет сценарий: проверяет что. */
        assertThat(second.type()).isEqualTo("MARKET");
      /** Проверяет сценарий: проверяет что. */
        assertThat(play.next(lobby.id(), owner, first.roundId()).roundId()).isEqualTo(second.roundId());
      /** Проверяет сценарий: проверяет что. */
        assertThat(play.guestView(lobby.id(), guest.token()).roundId()).isEqualTo(second.roundId());
        play.bet(lobby.id(), guest.token(), second.roundId(), 0, 100, 0);
        play.closeRound(lobby.id(), owner, second.roundId());
        play.resolve(lobby.id(), owner, second.roundId(), 0);
      /** Проверяет сценарий: проверяет что. */
        assertThat(play.next(lobby.id(), owner, second.roundId()).status()).isEqualTo("FINISHED");
      /** Проверяет сценарий: проверяет что. */
        assertThat(play.guestView(lobby.id(), guest.token()).scores()).hasSize(1);
    }

    /** Проверяет сценарий: истёкший вопрос закрывает на чтение и отклоняет поздний ответ. */
    @Test
    void expiredQuestionClosesOnReadAndRejectsLateAnswer() {
        var lobby = openPublishedRoom();
        var guest = lobbies.join(new LobbyModels.JoinRequest(lobby.code(), "Анна", null), UUID.randomUUID(), joinSecret());
        var round = play.start(lobby.id(), owner);
        db.update("UPDATE game_rounds SET opened_at=clock_timestamp()-interval '31 seconds', deadline=clock_timestamp()-interval '1 second' WHERE id=?", round.roundId());
      /** Проверяет сценарий: проверяет что. */
        assertThat(play.guestView(lobby.id(), guest.token()).phase()).isEqualTo("RESULT");
      /** Проверяет сценарий: проверяет что Exception Type. */
        assertThatExceptionOfType(LobbyException.class).isThrownBy(() -> play.answer(lobby.id(), guest.token(), round.roundId(), 1));
      /** Проверяет сценарий: проверяет что. */
        assertThat(db.queryForObject("SELECT count(*) FROM game_quiz_answers WHERE round_id=?", Integer.class, round.roundId())).isZero();
    }

    /** Проверяет сценарий: ведущий и гость может игра один викторина через HTTP. */
    @Test
    void hostAndGuestCanPlayAQuizThroughHttp() throws Exception {
        var lobby = openPublishedRoom();
        var guest = lobbies.join(new LobbyModels.JoinRequest(lobby.code(), "Анна", null), UUID.randomUUID(), joinSecret());
        var user = mock(com.cards.commons.security.CurrentUserId.class);
      /** Проверяет сценарий: когда. */
        when(user.getCurrentUserId()).thenReturn(owner);
        var mvc = standaloneSetup(new PlayController(play, user)).setControllerAdvice(new com.cards.commons.web.GlobalExceptionHandler()).build();
        mvc.perform(post("/api/sessions/{id}/game/start", lobby.id())).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("RUNNING"));
        var game = play.hostView(lobby.id(), owner);
      /** Проверяет сценарий: make раунд готов. */
        makeRoundReady(lobby.id(), game.roundId());
        mvc.perform(get("/api/lobby/{id}/game", lobby.id()).header("X-Player-Token", guest.token()))
            .andExpect(status().isOk()).andExpect(jsonPath("$.round.stage.correctOption").doesNotExist());
        mvc.perform(post("/api/lobby/{id}/game/answer", lobby.id()).header("X-Player-Token", guest.token())
            .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
            .content("{\"roundId\":\"" + game.roundId() + "\",\"option\":1}"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.round.phase").value("RESULT")).andExpect(jsonPath("$.round.stage.correctOption").value(1));
    }

    /** Проверяет сценарий: измеряет параллельный готовность регистрация. */
    @Test
    void measuresConcurrentReadinessRegistration() throws Exception {
        var lobby = openPublishedRoom();
        var players = new java.util.ArrayList<LobbyModels.JoinResult>();
        for (int i = 0; i < 30; i++) {
            players.add(lobbies.join(new LobbyModels.JoinRequest(lobby.code(), "Игрок " + i, null), UUID.randomUUID(), joinSecret()));
        }
        var round = play.start(lobby.id(), owner);
        db.update("UPDATE event_version_stages SET type='JEOPARDY' WHERE id=(SELECT stage_id FROM game_rounds WHERE id=?)", round.roundId());
      /** Проверяет сценарий: make раунд готов. */
        makeRoundReady(lobby.id(), round.roundId());
        var gate = new CyclicBarrier(players.size());
        var durations = new java.util.ArrayList<Long>();
        var positions = new java.util.HashSet<Integer>();
      /** Проверяет сценарий: try. */
        try (var executor = Executors.newFixedThreadPool(players.size())) {
            var tasks = players.stream().map(player -> executor.submit(() -> {
                gate.await(10, TimeUnit.SECONDS);
                long started = System.nanoTime();
                var receipt = buzzer.press(lobby.id(), player.token(), round.roundId());
                return new long[] {receipt.position(), System.nanoTime() - started};
            })).toList();
            for (var task : tasks) {
                var result = task.get(30, TimeUnit.SECONDS);
                positions.add((int) result[0]);
                durations.add(result[1]);
            }
        }
        durations.sort(Long::compareTo);
      /** Проверяет сценарий: проверяет что. */
        assertThat(positions).hasSize(30).contains(1, 30);
        System.out.printf("Readiness service latency for 30 simultaneous presses: p50=%.2f ms p95=%.2f ms max=%.2f ms%n",
            durations.get(14) / 1_000_000.0, durations.get(28) / 1_000_000.0, durations.get(29) / 1_000_000.0);
    }
}
