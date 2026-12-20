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

class LobbyModesPostgresTest extends LobbyPostgresFixture {
    @Test
    void rouletteConcurrentBetsCannotSpendSameBalanceTwice() throws Exception {
        var weights = new java.util.ArrayList<>(java.util.Collections.nCopies(37, 1));
        var settings = new GameModels.RouletteSettings(30, 1, 1000, weights, java.util.stream.Stream.of("36", "2", "2", "2", "2").map(java.math.BigDecimal::new).toList());
        var stage = new GameModels.Stage(UUID.randomUUID(), "ROULETTE", "Рулетка", null, null, null, null, null, settings);
        UUID event = UUID.randomUUID(); games.save(event, owner, new GameModels.SaveRequest("Игра", 0L, List.of(stage), 1000));
        var room = lobbies.open(event, owner); var guest = lobbies.join(new LobbyModels.JoinRequest(room.code(), "Анна", null), UUID.randomUUID(), joinSecret());
        var round = play.start(room.id(), owner); makeRoundReady(room.id(), round.roundId());
        var barrier = new CyclicBarrier(2);
        try (var pool = Executors.newFixedThreadPool(2)) {
            java.util.concurrent.Callable<Boolean> bet = () -> { barrier.await(); try { play.rouletteBet(room.id(), guest.token(), round.roundId(), UUID.randomUUID(), "RED", null, 700); return true; } catch (LobbyException expected) { return false; } };
            var first = pool.submit(bet); var second = pool.submit(bet);
            assertThat(List.of(first.get(15, TimeUnit.SECONDS), second.get(15, TimeUnit.SECONDS))).containsExactlyInAnyOrder(true, false);
        }
        assertThat(play.rouletteGuest(room.id(), guest.token()).availableBalance()).isEqualTo(300);
    }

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
        assertThat(play.rouletteBet(room.id(), guest.token(), round.roundId(), command, "NUMBER", 7, 10).availableBalance()).isEqualTo(990);
        assertThat(play.rouletteBet(room.id(), guest.token(), round.roundId(), command, "NUMBER", 7, 10).bets()).hasSize(1);
        assertThatExceptionOfType(LobbyException.class).isThrownBy(() -> play.rouletteBet(room.id(), guest.token(), round.roundId(), command, "NUMBER", 7, 11));
        play.rouletteBet(room.id(), guest.token(), round.roundId(), UUID.randomUUID(), "BLACK", null, 20);
        play.rouletteBet(room.id(), guest.token(), round.roundId(), UUID.randomUUID(), "RED", null, 21);
        assertThatExceptionOfType(LobbyException.class).isThrownBy(() -> play.adjust(room.id(), owner, UUID.randomUUID(), guest.playerId(), -950, "Проверка"));
        assertThatExceptionOfType(LobbyException.class).isThrownBy(() -> play.rouletteBet(room.id(), guest.token(), round.roundId(), UUID.randomUUID(), "RED", null, 1000));
        db.update("UPDATE game_rounds SET deadline=clock_timestamp()-interval '1 second' WHERE id=?", round.roundId());
        var result = play.rouletteGuest(room.id(), guest.token());
        assertThat(result.result()).isEqualTo(7);
        assertThat(result.phase()).isEqualTo("RESULT");
        assertThat(play.guestView(room.id(), guest.token()).scores()).singleElement().satisfies(score -> assertThat(score.balance()).isEqualTo(1340));
        assertThat(play.rouletteGuest(room.id(), guest.token()).result()).isEqualTo(7);
        assertThat(db.queryForObject("SELECT count(*) FROM game_score_entries WHERE kind='ROULETTE'", Integer.class)).isEqualTo(1);
    }

    @Test
    void caseAutoRollsForEveryPlayerAndRecordsEachEffectOnce() {
        var sectors = List.of(new GameModels.CaseSector(UUID.randomUUID(), "Плюс", 1, "POINTS", 500L, null, null));
        var stage = new GameModels.Stage(UUID.randomUUID(), "CASE", "Кейс", null, null, null, null, null, null, new GameModels.CaseSettings("AUTO", sectors));
        UUID event = UUID.randomUUID(); games.save(event, owner, new GameModels.SaveRequest("Игра", 0L, List.of(stage), 1000));
        var room = lobbies.open(event, owner);
        var anna = lobbies.join(new LobbyModels.JoinRequest(room.code(), "Анна", null), UUID.randomUUID(), joinSecret());
        var boris = lobbies.join(new LobbyModels.JoinRequest(room.code(), "Борис", null), UUID.randomUUID(), joinSecret());
        var round = play.start(room.id(), owner);
        assertThat(round.type()).isEqualTo("CASE"); assertThat(round.phase()).isEqualTo("PREPARING");
        assertThat(play.caseGuest(room.id(), anna.token()).phase()).isEqualTo("PREPARING");
        assertThat(play.caseGuest(room.id(), anna.token()).myResult()).isNull();
        assertThatExceptionOfType(LobbyException.class).isThrownBy(() -> play.caseHost(room.id(), other));
        assertThatExceptionOfType(LobbyException.class).isThrownBy(() -> play.caseGuest(room.id(), joinSecret()));
        assertThatExceptionOfType(LobbyException.class).isThrownBy(() -> play.spinCase(room.id(), owner, round.roundId()));
        db.update("UPDATE game_rounds SET opened_at=clock_timestamp()-interval '1 second' WHERE id=?", round.roundId());
        var guestState = play.caseGuest(room.id(), anna.token());
        assertThat(guestState.phase()).isEqualTo("RESULT");
        assertThat(guestState.results()).isEmpty();
        assertThat(guestState.myResult()).isNotNull().satisfies(result -> {
            assertThat(result.sectorTitle()).isEqualTo("Плюс");
            assertThat(result.change()).isEqualTo(500);
            assertThat(result.balance()).isEqualTo(1500);
        });
        assertThat(play.caseHost(room.id(), owner).results()).hasSize(2).allSatisfy(result -> assertThat(result.change()).isEqualTo(500));
        assertThat(play.caseGuest(room.id(), anna.token()).myResult()).isEqualTo(guestState.myResult());
        assertThat(db.queryForObject("SELECT count(*) FROM game_score_entries WHERE kind='CASE'", Integer.class)).isEqualTo(2);
        assertThat(db.queryForObject("SELECT count(*) FROM game_case_results WHERE round_id=?", Integer.class, round.roundId())).isEqualTo(2);
        assertThat(play.guestView(room.id(), boris.token()).scores()).allSatisfy(score -> assertThat(score.balance()).isEqualTo(1500));
        assertThat(play.next(room.id(), owner, round.roundId()).status()).isEqualTo("FINISHED");
    }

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
        assertThat(started.phase()).isEqualTo("AWAIT_RESULT");
        play.adjust(room.id(), owner, UUID.randomUUID(), boris.playerId(), -600, "Коррекция до кейса");
        assertThat(play.caseHost(room.id(), owner).results()).isEmpty();
        var state = play.spinCase(room.id(), owner, started.roundId());
        assertThat(state.phase()).isEqualTo("RESULT");
        assertThat(state.results()).hasSize(2);
        var annaResult = state.results().stream().filter(result -> result.playerId().equals(anna.playerId())).findFirst().orElseThrow();
        var borisResult = state.results().stream().filter(result -> result.playerId().equals(boris.playerId())).findFirst().orElseThrow();
        assertThat(annaResult.percent()).isEqualTo(10);
        assertThat(annaResult.change()).isEqualTo(100);
        assertThat(annaResult.balance()).isEqualTo(1100);
        assertThat(borisResult.change()).isEqualTo(40);
        assertThat(borisResult.balance()).isEqualTo(440);
        assertThat(play.spinCase(room.id(), owner, started.roundId()).results()).isEqualTo(state.results());
        assertThat(db.queryForObject("SELECT count(*) FROM game_score_entries WHERE kind='CASE'", Integer.class)).isEqualTo(2);
        assertThatExceptionOfType(LobbyException.class).isThrownBy(() -> play.spinCase(room.id(), owner, UUID.randomUUID()));
    }

    @Test
    void jeopardyBoardEnforcesCategoryAndQuestionOwnership() {
        var lobby = openPublishedRoom();
        UUID version = db.queryForObject("SELECT event_version_id FROM game_sessions WHERE id=?", UUID.class, lobby.id());
        UUID stage = db.queryForObject("SELECT id FROM event_version_stages WHERE version_id=?", UUID.class, version);
        UUID question = db.queryForObject("SELECT id FROM event_version_questions WHERE stage_id=?", UUID.class, stage);
        UUID category = UUID.randomUUID();
        db.update("INSERT INTO event_version_jeopardy_categories(id, stage_id, position, title) VALUES (?, ?, 0, ?)", category, stage, "Астрономия");
        db.update("INSERT INTO event_version_jeopardy_questions(stage_id, category_id, question_id, points) VALUES (?, ?, ?, 500)", stage, category, question);
        assertThatExceptionOfType(org.springframework.dao.DataIntegrityViolationException.class).isThrownBy(() ->
            db.update("INSERT INTO event_version_jeopardy_categories(id, stage_id, position, title) VALUES (?, ?, 0, ?)", UUID.randomUUID(), stage, "Другая категория"));
        UUID otherStage = UUID.randomUUID();
        UUID otherQuestion = UUID.randomUUID();
        db.update("INSERT INTO event_version_stages(id, version_id, position, title, type, seconds, points) VALUES (?, ?, 1, 'Другой', 'JEOPARDY', 30, 0)", otherStage, version);
        db.update("INSERT INTO event_version_questions(id, stage_id, position, question, answer) VALUES (?, ?, 0, '[]'::jsonb, '[]'::jsonb)", otherQuestion, otherStage);
        assertThatExceptionOfType(org.springframework.dao.DataIntegrityViolationException.class).isThrownBy(() ->
            db.update("INSERT INTO event_version_jeopardy_questions(stage_id, category_id, question_id, points) VALUES (?, ?, ?, 100)", otherStage, category, otherQuestion));
    }

    @Test
    void anyRuleAcceptsEitherCorrectOptionButRejectsMultipleSelections() {
        var lobby = openPublishedRoom();
        var guest = lobbies.join(new LobbyModels.JoinRequest(lobby.code(), "Анна", null), UUID.randomUUID(), joinSecret());
        var round = play.start(lobby.id(), owner);
        UUID question = db.queryForObject("SELECT question_id FROM game_rounds WHERE id=?", UUID.class, round.roundId());
        db.update("UPDATE event_version_options SET correct=true WHERE question_id=?", question);
        makeRoundReady(lobby.id(), round.roundId());
        assertThatExceptionOfType(LobbyException.class).isThrownBy(() -> play.answer(lobby.id(), guest.token(), round.roundId(), List.of(0, 1)));
        assertThat(play.answer(lobby.id(), guest.token(), round.roundId(), List.of(0)).phase()).isEqualTo("RESULT");
        assertThat(db.queryForObject("SELECT correct FROM game_quiz_answers WHERE round_id=?", Boolean.class, round.roundId())).isTrue();
    }

    @Test
    void allAnswersMustMatch() {
        var lobby = openPublishedRoom();
        var guest = lobbies.join(new LobbyModels.JoinRequest(lobby.code(), "Анна", null), UUID.randomUUID(), joinSecret());
        var round = play.start(lobby.id(), owner);
        UUID question = db.queryForObject("SELECT question_id FROM game_rounds WHERE id=?", UUID.class, round.roundId());
        db.update("UPDATE event_version_options SET correct=true WHERE question_id=?", question);
        db.update("UPDATE event_version_questions SET answer_rule='ALL' WHERE id=?", question);
        makeRoundReady(lobby.id(), round.roundId());
        var result = play.answer(lobby.id(), guest.token(), round.roundId(), List.of(1, 0));
        assertThat(result.phase()).isEqualTo("RESULT");
        assertThat(result.correctOptions()).containsExactly(0, 1);
        assertThat(result.chosenOptions()).containsExactly(0, 1);
        assertThat(db.queryForObject("SELECT correct FROM game_quiz_answers WHERE round_id=?", Boolean.class, round.roundId())).isTrue();
        assertThat(play.answer(lobby.id(), guest.token(), round.roundId(), List.of(0, 1)).phase()).isEqualTo("RESULT");
    }

    @Test
    void jeopardyVoteAndRoundRobinRespectSelectionRules() {
        var source = question(); source.setId("choice-card");
        var source2 = question(); source2.setId("second-card");
        var access = mock(AccessService.class);
        var cards = mock(CardService.class);
        var deck = new Deck(); deck.setTitle("Космос"); deck.setType(DeckType.QUIZ);
        when(access.getDeckForRead("astronomy", owner)).thenReturn(deck);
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
            assertThatExceptionOfType(LobbyException.class).isThrownBy(() -> play.selectJeopardy(lobby.id(), owner, board.roundId(), questionId));
            if (selection.startsWith("VOTE")) {
                assertThat(play.selectJeopardyPlayer(lobby.id(), first.token(), board.roundId(), questionId).phase()).isEqualTo("BOARD");
                assertThat(play.jeopardyGuest(lobby.id(), first.token()).myVote()).isEqualTo(questionId);
                if (selection.equals("VOTE_HOST")) {
                    assertThat(play.selectJeopardyPlayer(lobby.id(), second.token(), board.roundId(), secondQuestionId).phase()).isEqualTo("BOARD");
                    assertThat(play.closeJeopardyVote(lobby.id(), owner, board.roundId()).phase()).isEqualTo("PREPARING");
                    assertThat(db.queryForObject("SELECT question_id FROM game_rounds WHERE id=?", UUID.class, board.roundId())).isIn(questionId, secondQuestionId);
                } else assertThat(play.selectJeopardyPlayer(lobby.id(), second.token(), board.roundId(), questionId).phase()).isEqualTo("PREPARING");
                assertThat(play.selectJeopardyPlayer(lobby.id(), first.token(), board.roundId(), questionId).phase()).isEqualTo("PREPARING");
            } else {
                assertThat(state.canSelect()).isTrue();
                assertThatExceptionOfType(LobbyException.class).isThrownBy(() -> play.selectJeopardyPlayer(lobby.id(), second.token(), board.roundId(), questionId));
                lobbyService.leave(lobby.id(), first.token());
                assertThat(play.jeopardyGuest(lobby.id(), second.token()).canSelect()).isTrue();
                assertThat(play.selectJeopardyPlayer(lobby.id(), second.token(), board.roundId(), questionId).phase()).isEqualTo("PREPARING");
                assertThat(play.selectJeopardyPlayer(lobby.id(), second.token(), board.roundId(), questionId).phase()).isEqualTo("PREPARING");
            }
            lobbyService.close(lobby.id(), owner);
        }
    }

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
        when(access.getDeckForRead("astronomy", owner)).thenReturn(deck);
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
        makeRoundReady(lobby.id(), board.roundId());
        play.readyJeopardy(lobby.id(), first.token(), board.roundId());
        play.readyJeopardy(lobby.id(), second.token(), board.roundId());
        assertThat(play.jeopardyDisplay(lobby.id(), owner).answer()).isNull();
        assertThat(play.jeopardyDisplay(lobby.id(), owner).correctOption()).isNull();
        assertThatExceptionOfType(LobbyException.class).isThrownBy(() -> play.jeopardyDisplay(lobby.id(), other));
        assertThat(play.jeopardyGuest(lobby.id(), first.token()).canAnswer()).isFalse();
        assertThat(play.guestView(lobby.id(), first.token()).options()).isEmpty();
        assertThatExceptionOfType(LobbyException.class).isThrownBy(() -> play.answerJeopardy(lobby.id(), first.token(), board.roundId(), 0));
        assertThat(play.judgeJeopardy(lobby.id(), owner, board.roundId(), false, first.playerId(), true).phase()).isEqualTo("OPEN");
        assertThat(play.jeopardyHost(lobby.id(), owner).respondentId()).isEqualTo(second.playerId());
        assertThat(play.judgeJeopardy(lobby.id(), owner, board.roundId(), true, second.playerId(), true).phase()).isEqualTo("RESULT");
        assertThat(db.queryForObject("SELECT count(*) FROM game_score_entries WHERE kind='JEOPARDY'", Integer.class)).isEqualTo(2);
    }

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
        when(access.getDeckForRead("astronomy", owner)).thenReturn(deck);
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
        makeRoundReady(lobby.id(), board.roundId());
        play.readyJeopardy(lobby.id(), first.token(), board.roundId());
        play.readyJeopardy(lobby.id(), second.token(), board.roundId());
        assertThat(play.jeopardyDisplay(lobby.id(), owner).answer()).isNull();
        assertThat(play.jeopardyDisplay(lobby.id(), owner).correctOption()).isNull();
        assertThatExceptionOfType(LobbyException.class).isThrownBy(() -> play.jeopardyDisplay(lobby.id(), other));
        assertThat(play.jeopardyGuest(lobby.id(), first.token()).canAnswer()).isFalse();
        assertThatExceptionOfType(LobbyException.class).isThrownBy(() -> play.answerJeopardy(lobby.id(), first.token(), board.roundId(), List.of(0, 1)));
        lobbies.leave(lobby.id(), first.token());
        assertThat(play.jeopardyHost(lobby.id(), owner).respondentId()).isEqualTo(second.playerId());
        assertThat(play.judgeJeopardy(lobby.id(), owner, board.roundId(), true, second.playerId(), true).phase()).isEqualTo("RESULT");
        assertThat(db.queryForObject("SELECT count(*) FROM game_score_entries WHERE kind='JEOPARDY'", Integer.class)).isEqualTo(1);
    }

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
        assertThat(board.phase()).isEqualTo("BOARD");
        assertThat(play.jeopardyGuest(lobby.id(), guest.token()).answer()).isNull();
        play.selectJeopardy(lobby.id(), owner, board.roundId(), question);
        makeRoundReady(lobby.id(), board.roundId());
        assertThat(play.jeopardyGuest(lobby.id(), guest.token()).answer()).isNull();
        assertThat(play.jeopardyHost(lobby.id(), owner).answer()).isNotNull();
        assertThat(play.jeopardyHost(lobby.id(), owner).correctOption()).isEqualTo(1);
        assertThat(play.jeopardyGuest(lobby.id(), guest.token()).correctOption()).isNull();
        assertThat(play.jeopardyGuest(lobby.id(), guest.token()).answer()).isNull();
        assertThatExceptionOfType(LobbyException.class).isThrownBy(() -> play.answer(lobby.id(), guest.token(), board.roundId(), 1));
        assertThatExceptionOfType(LobbyException.class).isThrownBy(() -> play.bet(lobby.id(), guest.token(), board.roundId(), 0, 1, 0));
        assertThat(play.readyJeopardy(lobby.id(), guest.token(), board.roundId()).position()).isEqualTo(1);
        var result = play.judgeJeopardy(lobby.id(), owner, board.roundId(), true);
        assertThat(result.phase()).isEqualTo("RESULT");
        assertThat(play.jeopardyGuest(lobby.id(), guest.token()).answer()).isNotNull();
        play.judgeJeopardy(lobby.id(), owner, board.roundId(), true);
        assertThat(result.scores()).singleElement().satisfies(score -> assertThat(score.balance()).isEqualTo(500));
        var next = play.next(lobby.id(), owner, board.roundId());
        assertThat(next.phase()).isEqualTo("BOARD");
        play.selectJeopardy(lobby.id(), owner, next.roundId(), secondQuestion);
        makeRoundReady(lobby.id(), next.roundId());
        play.closeRound(lobby.id(), owner, next.roundId());
        assertThat(play.judgeJeopardy(lobby.id(), owner, next.roundId(), false).scores()).singleElement().satisfies(score -> assertThat(score.balance()).isEqualTo(500));
        assertThat(play.next(lobby.id(), owner, next.roundId()).status()).isEqualTo("FINISHED");
    }

    @Test
    void closedJeopardyHostReadDoesNotAdvanceTheRound() {
        var lobby = openPublishedRoom();
        lobbies.join(new LobbyModels.JoinRequest(lobby.code(), "Анна", null), UUID.randomUUID(), joinSecret());
        var round = play.start(lobby.id(), owner);
        db.update("UPDATE event_version_stages SET type='JEOPARDY' WHERE id=(SELECT stage_id FROM game_rounds WHERE id=?)", round.roundId());
        lobbies.close(lobby.id(), owner);
        db.update("UPDATE game_rounds SET opened_at=clock_timestamp()-interval '31 seconds', deadline=clock_timestamp()-interval '1 second' WHERE id=?", round.roundId());
        assertThat(play.jeopardyHost(lobby.id(), owner).phase()).isEqualTo("PREPARING");
        assertThat(db.queryForObject("SELECT phase FROM game_rounds WHERE id=?", String.class, round.roundId())).isEqualTo("PREPARING");
    }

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
        assertThat(java.time.Duration.between(selected.opensAt(), selected.deadline()).toSeconds()).isEqualTo(17);
        makeRoundReady(lobby.id(), board.roundId());
        play.readyJeopardy(lobby.id(), guest.token(), board.roundId());
        assertThat(play.judgeJeopardy(lobby.id(), owner, board.roundId(), false).scores()).singleElement().satisfies(score -> assertThat(score.balance()).isEqualTo(-35));
        // Exercise compatibility for older snapshots without an explicit penalty.
        db.update("UPDATE event_version_jeopardy_settings SET wrong_penalty=NULL WHERE stage_id=?", stage);
        var next = play.next(lobby.id(), owner, board.roundId());
        play.selectJeopardy(lobby.id(), owner, next.roundId(), secondQuestion);
        makeRoundReady(lobby.id(), next.roundId());
        play.readyJeopardy(lobby.id(), guest.token(), next.roundId());
        assertThat(play.judgeJeopardy(lobby.id(), owner, next.roundId(), false).scores()).singleElement().satisfies(score -> assertThat(score.balance()).isEqualTo(-335));
    }

    @Test
    void readinessPressesAreOrderedAndRetriesReturnTheSameReceipt() throws Exception {
        var lobby = openPublishedRoom();
        var request = new LobbyModels.JoinRequest(lobby.code(), "Игрок", null);
        var first = lobbies.join(request, UUID.randomUUID(), joinSecret());
        var second = lobbies.join(request, UUID.randomUUID(), joinSecret());
        var round = play.start(lobby.id(), owner);
        makeRoundReady(lobby.id(), round.roundId());
        db.update("UPDATE event_version_stages SET type='JEOPARDY' WHERE id=(SELECT stage_id FROM game_rounds WHERE id=?)", round.roundId());
        var gate = new CyclicBarrier(2);
        try (var executor = Executors.newFixedThreadPool(2)) {
            var a = executor.submit(() -> { gate.await(10, TimeUnit.SECONDS); return buzzer.press(lobby.id(), first.token(), round.roundId()); });
            var b = executor.submit(() -> { gate.await(10, TimeUnit.SECONDS); return buzzer.press(lobby.id(), second.token(), round.roundId()); });
            var receiptA = a.get(10, TimeUnit.SECONDS);
            var receiptB = b.get(10, TimeUnit.SECONDS);
            assertThat(List.of(receiptA.position(), receiptB.position())).containsExactlyInAnyOrder(1, 2);
            db.update("UPDATE game_rounds SET phase='RESULT' WHERE id=?", round.roundId());
            assertThat(buzzer.press(lobby.id(), first.token(), round.roundId())).isEqualTo(receiptA);
            assertThatExceptionOfType(LobbyException.class).isThrownBy(() -> buzzer.press(lobby.id(), "bad-token", round.roundId()));
        }
        assertThat(db.queryForObject("SELECT count(*) FROM game_jeopardy_presses WHERE round_id=?", Integer.class, round.roundId())).isEqualTo(2);
    }

    @Test
    void quizHidesAnswerAndAwardsOnceAcrossRetries() {
        var lobby = openPublishedRoom();
        var request = new LobbyModels.JoinRequest(lobby.code(), "Игрок", null);
        var a = lobbies.join(request, UUID.randomUUID(), joinSecret());
        var b = lobbies.join(request, UUID.randomUUID(), joinSecret());
        var start = play.start(lobby.id(), owner);
        UUID answerImage = UUID.randomUUID();
        db.update("UPDATE event_version_questions SET image_id=?, source_deck_id=? WHERE id=(SELECT question_id FROM game_rounds WHERE id=?)", answerImage, "0123456789abcdef01234567", start.roundId());
        assertThat(start.status()).isEqualTo("RUNNING");
        assertThat(start.phase()).isEqualTo("PREPARING");
        var aView = play.guestView(lobby.id(), a.token());
        var bView = play.guestView(lobby.id(), b.token());
        assertThatExceptionOfType(LobbyException.class).isThrownBy(() -> play.guestView(lobby.id(), joinSecret()))
            .satisfies(failure -> assertThat(failure.status()).isEqualTo(HttpStatus.UNAUTHORIZED));
        assertThat(aView.correctOption()).isNull();
        assertThat(aView.opensAt()).isEqualTo(bView.opensAt()).isEqualTo(start.opensAt());
        assertThat(aView.question()).isNull();
        assertThat(aView.options()).isEmpty();
        assertThat(bView.question()).isNull();
        assertThat(bView.options()).isEmpty();
        assertThatExceptionOfType(LobbyException.class).isThrownBy(() -> play.answer(lobby.id(), a.token(), start.roundId(), 1));
        assertThatExceptionOfType(LobbyException.class).isThrownBy(() -> play.answer(lobby.id(), b.token(), start.roundId(), 1));
        makeRoundReady(lobby.id(), start.roundId());
        assertThat(play.guestView(lobby.id(), a.token()).image()).isNull();
        assertThatExceptionOfType(LobbyException.class).isThrownBy(() -> play.hostView(lobby.id(), other));
        var first = play.answer(lobby.id(), a.token(), start.roundId(), 1);
        assertThat(first.chosenOption()).isEqualTo(1);
        assertThat(first.scores()).allMatch(score -> score.change() == 0);
        assertThat(first.correctOption()).isNull();
        assertThatExceptionOfType(LobbyException.class).isThrownBy(() -> play.answer(lobby.id(), a.token(), start.roundId(), 0));
        var revealed = play.answer(lobby.id(), b.token(), start.roundId(), 0);
        assertThat(revealed.scores()).filteredOn(score -> score.id().equals(a.playerId())).singleElement().satisfies(score -> assertThat(score.change()).isEqualTo(100));
        assertThat(revealed.image()).isEqualTo(new ImageRef("decks/0123456789abcdef01234567", answerImage));
        assertThat(revealed.correctOption()).isEqualTo(1);
        assertThat(revealed.phase()).isEqualTo("RESULT");
        assertThat(play.answer(lobby.id(), a.token(), start.roundId(), 1).phase()).isEqualTo("RESULT");
        assertThat(db.queryForObject("SELECT count(*) FROM game_score_entries WHERE kind='QUIZ'", Integer.class)).isEqualTo(2);
        assertThat(db.queryForObject("SELECT sum(amount) FROM game_score_entries WHERE player_id=?", Long.class, a.playerId())).isEqualTo(100L);
        assertThat(play.next(lobby.id(), owner, start.roundId()).status()).isEqualTo("FINISHED");
        assertThat(play.next(lobby.id(), owner, start.roundId()).status()).isEqualTo("FINISHED");
    }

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
        makeRoundReady(lobby.id(), round.roundId());
        play.bet(lobby.id(), guest.token(), round.roundId(), 1, 40, 0);
        assertThatExceptionOfType(com.cards.commons.web.NotFoundException.class).isThrownBy(() -> play.marketVideo(lobby.id(), owner, video));
        assertThatExceptionOfType(LobbyException.class).isThrownBy(() -> play.startMarketVideo(lobby.id(), owner, round.roundId()));
        play.closeRound(lobby.id(), owner, round.roundId());
        assertThatExceptionOfType(LobbyException.class).isThrownBy(() -> play.revealPresetMarket(lobby.id(), owner, round.roundId()));
        assertThatExceptionOfType(LobbyException.class).isThrownBy(() -> play.startMarketVideo(lobby.id(), other, round.roundId()));
        assertThat(play.startMarketVideo(lobby.id(), owner, round.roundId()).marketVideoStarted()).isTrue();
        assertThat(play.marketVideo(lobby.id(), owner, video).videoId()).isEqualTo(video);
        assertThat(play.guestView(lobby.id(), guest.token()).marketVideoId()).isNull();
        assertThat(play.guestView(lobby.id(), guest.token()).correctOption()).isNull();
        assertThatExceptionOfType(LobbyException.class).isThrownBy(() -> play.finishMarketVideo(lobby.id(), owner, round.roundId(), false));
        db.update("UPDATE game_market_reveals SET started_at=clock_timestamp()-interval '11 seconds' WHERE round_id=?", round.roundId());
        assertThat(play.finishMarketVideo(lobby.id(), owner, round.roundId(), false).correctOption()).isEqualTo(1);
        assertThat(play.finishMarketVideo(lobby.id(), owner, round.roundId(), false).correctOption()).isEqualTo(1);
        assertThat(db.queryForObject("SELECT count(*) FROM game_score_entries WHERE kind='MARKET'", Integer.class)).isEqualTo(1);
    }

    @Test
    void presetMarketOutcomeStaysHiddenAndCanOnlyBeRevealedByHostOnce() {
        UUID event = UUID.randomUUID();
        var config = new GameModels.MarketSettings("Что произойдёт?", "Да", "Нет", 60, 1, 100, true, true, "NONE", 0, "NONE", 0, null, 1);
        games.save(event, owner, new GameModels.SaveRequest("Игра", 0L, List.of(new GameModels.Stage(UUID.randomUUID(), "MARKET", "Прогноз", null, null, config)), 100));
        var lobby = lobbies.open(event, owner);
        var guest = lobbies.join(new LobbyModels.JoinRequest(lobby.code(), "Игрок", null), UUID.randomUUID(), joinSecret());
        var round = play.start(lobby.id(), owner);
        makeRoundReady(lobby.id(), round.roundId());
        play.bet(lobby.id(), guest.token(), round.roundId(), 1, 40, 0);
        assertThat(play.guestView(lobby.id(), guest.token()).correctOption()).isNull();
        assertThatExceptionOfType(LobbyException.class).isThrownBy(() -> play.revealPresetMarket(lobby.id(), owner, round.roundId()));
        play.closeRound(lobby.id(), owner, round.roundId());
        assertThatExceptionOfType(LobbyException.class).isThrownBy(() -> play.resolve(lobby.id(), owner, round.roundId(), 0));
        assertThatExceptionOfType(LobbyException.class).isThrownBy(() -> play.finishMarketVideo(lobby.id(), owner, round.roundId(), true));
        assertThatExceptionOfType(LobbyException.class).isThrownBy(() -> play.revealPresetMarket(lobby.id(), other, round.roundId()));
        assertThat(play.guestView(lobby.id(), guest.token()).correctOption()).isNull();
        assertThat(play.revealPresetMarket(lobby.id(), owner, round.roundId()).correctOption()).isEqualTo(1);
        assertThat(play.revealPresetMarket(lobby.id(), owner, round.roundId()).correctOption()).isEqualTo(1);
        assertThat(db.queryForObject("SELECT count(*) FROM game_score_entries WHERE kind='MARKET'", Integer.class)).isEqualTo(1);
    }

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
        assertThat(round.image()).isNull();
        makeRoundReady(lobby.id(), round.roundId());
        assertThat(play.guestView(lobby.id(), a.token()).image()).isEqualTo(new ImageRef("events/" + event, imageId));
        assertThat(play.hostView(lobby.id(), owner).marketStats()).isEqualTo(new MarketStats(0, 0, 0, 0, true));
        assertThat(play.bet(lobby.id(), a.token(), round.roundId(), 0, 40, 0).availableBalance()).isEqualTo(60L);
        // A host correction cannot invalidate a previously accepted market reservation.
        assertThatExceptionOfType(LobbyException.class).isThrownBy(() -> play.adjust(lobby.id(), owner, UUID.randomUUID(), a.playerId(), -61, "Коррекция"));
        assertThat(play.adjustments(lobby.id(), owner)).isEmpty();
        assertThat(play.bet(lobby.id(), a.token(), round.roundId(), 0, 0, 1).availableBalance()).isEqualTo(100L);
        play.bet(lobby.id(), a.token(), round.roundId(), 0, 40, 2);
        assertThatExceptionOfType(LobbyException.class).isThrownBy(() -> play.bet(lobby.id(), a.token(), round.roundId(), 0, 0, 1));
        play.bet(lobby.id(), a.token(), round.roundId(), 0, 50, 3);
        play.bet(lobby.id(), a.token(), round.roundId(), 0, 40, 4);
        play.bet(lobby.id(), b.token(), round.roundId(), 1, 60, 0);
        assertThat(play.hostView(lobby.id(), owner).marketStats()).isEqualTo(new MarketStats(1, 1, 40, 60, true));
        assertThat(play.guestView(lobby.id(), a.token()).marketStats()).isEqualTo(new MarketStats(1, 1, 40, 60, true));
        play.bet(lobby.id(), b.token(), round.roundId(), 0, 10, 0);
        assertThat(play.hostView(lobby.id(), owner).marketStats()).isEqualTo(new MarketStats(2, 1, 50, 60, true));
        play.bet(lobby.id(), b.token(), round.roundId(), 0, 0, 1);
        db.update("UPDATE event_version_market_settings SET show_pool=false");
        assertThat(play.hostView(lobby.id(), owner).marketStats()).isEqualTo(new MarketStats(1, 1, 40, 60, false));
        assertThat(play.hostView(lobby.id(), owner).pool()).isEqualTo(100L);
        assertThat(play.guestView(lobby.id(), a.token()).marketStats()).isNull();
        assertThat(play.guestView(lobby.id(), a.token()).pool()).isNull();
        db.update("UPDATE event_version_market_settings SET show_pool=true");
        assertThatExceptionOfType(LobbyException.class).isThrownBy(() -> play.bet(lobby.id(), a.token(), round.roundId(), 1, 61, 0));
        assertThat(play.closeRound(lobby.id(), owner, round.roundId()).phase()).isEqualTo("AWAIT_RESULT");
        assertThat(play.bet(lobby.id(), a.token(), round.roundId(), 0, 40, 0).phase()).isEqualTo("AWAIT_RESULT");
        var result = play.resolve(lobby.id(), owner, round.roundId(), 0);
        assertThat(result.phase()).isEqualTo("RESULT");
        assertThat(result.correctOption()).isZero();
        assertThat(play.resolve(lobby.id(), owner, round.roundId(), 0).phase()).isEqualTo("RESULT");
        assertThat(play.guestView(lobby.id(), a.token()).availableBalance()).isEqualTo(160L);
        assertThat(db.queryForObject("SELECT sum(amount) FROM game_score_entries WHERE player_id=?", Long.class, a.playerId())).isEqualTo(160L);
        assertThat(db.queryForObject("SELECT sum(amount) FROM game_score_entries WHERE player_id=?", Long.class, b.playerId())).isEqualTo(40L);
        assertThat(db.queryForObject("SELECT count(*) FROM game_score_entries WHERE kind='MARKET'", Integer.class)).isEqualTo(2);
    }

    private UUID auctionEvent(GameModels.AuctionSettings settings) {
        return auctionEvent(settings, 100);
    }

    private UUID auctionEvent(GameModels.AuctionSettings settings, int initialBalance) {
        UUID event = UUID.randomUUID();
        var stage = new GameModels.Stage(UUID.randomUUID(), "AUCTION", "Аукцион", null, null, null, null, settings);
        games.save(event, owner, new GameModels.SaveRequest("Аукцион", 0L, List.of(stage), initialBalance));
        games.publish(event, owner, 1);
        return event;
    }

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
        assertThat(started.type()).isEqualTo("AUCTION");
        assertThat(started.phase()).isEqualTo("PREPARING");
        assertThat(play.guestView(lobby.id(), a.token()).image()).isEqualTo(new ImageRef("events/" + event, imageId));
        var ready = play.auctionHost(lobby.id(), owner);
        db.update("UPDATE game_rounds SET deadline=clock_timestamp()+(deadline-opened_at), opened_at=clock_timestamp()-interval '1 millisecond' WHERE id=?", started.roundId());
        ready = play.auctionHost(lobby.id(), owner);
        assertThat(ready.phase()).isEqualTo("OPEN");
        assertThat(ready.lot().imageId()).isEqualTo(imageId);
        assertThat(ready.minimumBid()).isEqualTo(50);
        assertThat(ready.deadline()).isNotNull();
        Instant firstDeadline = ready.deadline();

        UUID firstCommand = UUID.randomUUID();
        assertThatExceptionOfType(LobbyException.class).isThrownBy(() -> play.auctionBid(lobby.id(), a.token(), started.roundId(), UUID.randomUUID(), 49));
        assertThatExceptionOfType(LobbyException.class).isThrownBy(() -> play.auctionBid(lobby.id(), a.token(), started.roundId(), UUID.randomUUID(), 101));
        var first = play.auctionBid(lobby.id(), a.token(), started.roundId(), firstCommand, 50);
        assertThat(first.leaderId()).isEqualTo(a.playerId());
        assertThat(first.minimumBid()).isEqualTo(60);
        assertThat(first.balance()).isEqualTo(100);
        assertThat(first.myBid()).isEqualTo(50);
        // Early bids do not move a deadline that is farther away than the extension window.
        assertThat(first.deadline()).isEqualTo(firstDeadline);
        assertThat(play.auctionBid(lobby.id(), a.token(), started.roundId(), firstCommand, 50).bids()).isEmpty();
        assertThatExceptionOfType(LobbyException.class).isThrownBy(() -> play.auctionBid(lobby.id(), a.token(), started.roundId(), firstCommand, 60));
        assertThatExceptionOfType(LobbyException.class).isThrownBy(() -> play.adjust(lobby.id(), owner, UUID.randomUUID(), a.playerId(), -51, "Коррекция"));
        assertThat(play.adjust(lobby.id(), owner, UUID.randomUUID(), a.playerId(), -1, "Коррекция").scores()).hasSize(2);

        // Move the lot into the last 15 seconds: the next bid extends it to a full window from now.
        db.update("UPDATE game_rounds SET deadline=clock_timestamp()+interval '5 seconds' WHERE id=?", started.roundId());
        Instant beforeBid = db.queryForObject("SELECT clock_timestamp()", Timestamp.class).toInstant();
        var second = play.auctionBid(lobby.id(), b.token(), started.roundId(), UUID.randomUUID(), 60);
        assertThat(second.leaderId()).isEqualTo(b.playerId());
        assertThat(second.minimumBid()).isEqualTo(70);
        assertThat(second.deadline()).isAfter(beforeBid.plusSeconds(13));
        assertThat(second.deadline()).isAfter(beforeBid.plusSeconds(5));
        // The leader may raise their own bid.
        assertThat(play.auctionBid(lobby.id(), a.token(), started.roundId(), UUID.randomUUID(), 70).leaderId()).isEqualTo(a.playerId());
        var top = play.auctionBid(lobby.id(), b.token(), started.roundId(), UUID.randomUUID(), 80);
        assertThat(top.leaderName()).isEqualTo("Борис");

        var result = play.auctionClose(lobby.id(), owner, started.roundId());
        assertThat(result.phase()).isEqualTo("RESULT");
        assertThat(result.winnerId()).isEqualTo(b.playerId());
        assertThat(result.winningBid()).isEqualTo(80L);
        assertThat(db.queryForObject("SELECT sum(amount) FROM game_score_entries WHERE player_id=? AND kind='AUCTION'", Long.class, b.playerId())).isEqualTo(-80L);
        assertThat(db.queryForObject("SELECT sum(amount) FROM game_score_entries WHERE player_id=?", Long.class, a.playerId())).isEqualTo(99L);
        // Repeating close neither changes the winner nor charges again.
        var repeated = play.auctionClose(lobby.id(), owner, started.roundId());
        assertThat(repeated.winnerId()).isEqualTo(b.playerId());
        assertThat(db.queryForObject("SELECT count(*) FROM game_score_entries WHERE kind='AUCTION'", Integer.class)).isEqualTo(1);
        assertThat(play.next(lobby.id(), owner, started.roundId()).status()).isEqualTo("FINISHED");
        assertThat(db.queryForObject("SELECT count(*) FROM game_auction_bids WHERE round_id=?", Integer.class, started.roundId())).isEqualTo(4);
    }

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
        assertThat(ready.phase()).isEqualTo("OPEN");
        assertThat(ready.closeMode()).isEqualTo("HOST");
        assertThat(ready.deadline()).isNull();
        assertThat(ready.minimumBid()).isEqualTo(100);
        assertThat(play.auctionBid(lobby.id(), a.token(), started.roundId(), UUID.randomUUID(), 100).minimumBid()).isEqualTo(110);
        assertThat(play.auctionBid(lobby.id(), b.token(), started.roundId(), UUID.randomUUID(), 110).minimumBid()).isEqualTo(130);
        assertThat(play.auctionBid(lobby.id(), b.token(), started.roundId(), UUID.randomUUID(), 130).minimumBid()).isEqualTo(170);
        assertThatExceptionOfType(LobbyException.class).isThrownBy(() -> play.auctionBid(lobby.id(), a.token(), started.roundId(), UUID.randomUUID(), 169));
        play.auctionBid(lobby.id(), a.token(), started.roundId(), UUID.randomUUID(), 170);
        var hostState = play.auctionHost(lobby.id(), owner);
        assertThat(hostState.currentBid()).isEqualTo(170L);
        assertThat(hostState.bids()).hasSize(4);
        // The generic round endpoint cannot close an auction behind the host's back.
        assertThatExceptionOfType(LobbyException.class).isThrownBy(() -> play.closeRound(lobby.id(), owner, started.roundId()));
        var resolved = play.auctionClose(lobby.id(), owner, started.roundId());
        assertThat(resolved.winnerId()).isEqualTo(a.playerId());
        assertThat(resolved.winningBid()).isEqualTo(170L);
        assertThat(db.queryForObject("SELECT sum(amount) FROM game_score_entries WHERE player_id=?", Long.class, a.playerId())).isEqualTo(330L);
        assertThat(db.queryForObject("SELECT sum(amount) FROM game_score_entries WHERE player_id=?", Long.class, b.playerId())).isEqualTo(500L);
        var repeated = play.auctionClose(lobby.id(), owner, started.roundId());
        assertThat(repeated.winnerId()).isEqualTo(a.playerId());
        assertThat(db.queryForObject("SELECT count(*) FROM game_score_entries WHERE kind='AUCTION'", Integer.class)).isEqualTo(1);
    }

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
        assertThat(firstResult.phase()).isEqualTo("RESULT");
        assertThat(firstResult.winnerId()).isNull();
        assertThat(db.queryForObject("SELECT count(*) FROM game_score_entries WHERE kind='AUCTION'", Integer.class)).isZero();
        var secondRound = play.next(lobby.id(), owner, started.roundId());
        assertThat(secondRound.roundId()).isNotEqualTo(started.roundId());
        assertThat(secondRound.phase()).isEqualTo("PREPARING");
        db.update("UPDATE game_rounds SET opened_at=clock_timestamp()-interval '1 millisecond' WHERE id=?", secondRound.roundId());
        var secondState = play.auctionGuest(lobby.id(), guest.token());
        assertThat(secondState.lot().title()).isEqualTo("Второй");
        // Expiry closes a timed lot without bids automatically on the next read.
        db.update("UPDATE game_rounds SET deadline=clock_timestamp()-interval '1 second' WHERE id=?", secondRound.roundId());
        var expired = play.auctionHost(lobby.id(), owner);
        assertThat(expired.phase()).isEqualTo("RESULT");
        assertThat(expired.winnerId()).isNull();
        assertThat(play.next(lobby.id(), owner, secondRound.roundId()).status()).isEqualTo("FINISHED");
    }

    @Test
    void simultaneousDifferentAnswersAcceptOnlyOne() throws Exception {
        var lobby = openPublishedRoom();
        var request = new LobbyModels.JoinRequest(lobby.code(), "Игрок", null);
        var a = lobbies.join(request, UUID.randomUUID(), joinSecret());
        lobbies.join(request, UUID.randomUUID(), joinSecret());
        var round = play.start(lobby.id(), owner);
        makeRoundReady(lobby.id(), round.roundId());
        var gate = new CyclicBarrier(2);
        try (var executor = Executors.newFixedThreadPool(2)) {
            var first = executor.submit(() -> tryAnswerTogether(gate, lobby.id(), a.token(), round.roundId(), 0));
            var second = executor.submit(() -> tryAnswerTogether(gate, lobby.id(), a.token(), round.roundId(), 1));
            assertThat(List.of(first.get(15, TimeUnit.SECONDS), second.get(15, TimeUnit.SECONDS))).containsExactlyInAnyOrder(HttpStatus.OK, HttpStatus.CONFLICT);
        }
        assertThat(db.queryForObject("SELECT count(*) FROM game_quiz_answers WHERE round_id=?", Integer.class, round.roundId())).isEqualTo(1);
    }

    private HttpStatus tryAnswerTogether(CyclicBarrier gate, UUID session, String token, UUID round, int option) throws Exception {
        gate.await(10, TimeUnit.SECONDS);
        try { play.answer(session, token, round, option); return HttpStatus.OK; }
        catch (LobbyException failure) { return failure.status(); }
    }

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
        makeRoundReady(lobby.id(), first.roundId());
        assertThat(first.type()).isEqualTo("QUIZ");
        assertThat(play.answer(lobby.id(), guest.token(), first.roundId(), 1).phase()).isEqualTo("RESULT");
        var second = play.next(lobby.id(), owner, first.roundId());
        makeRoundReady(lobby.id(), second.roundId());
        assertThat(second.type()).isEqualTo("MARKET");
        assertThat(play.next(lobby.id(), owner, first.roundId()).roundId()).isEqualTo(second.roundId());
        assertThat(play.guestView(lobby.id(), guest.token()).roundId()).isEqualTo(second.roundId());
        play.bet(lobby.id(), guest.token(), second.roundId(), 0, 100, 0);
        play.closeRound(lobby.id(), owner, second.roundId());
        play.resolve(lobby.id(), owner, second.roundId(), 0);
        assertThat(play.next(lobby.id(), owner, second.roundId()).status()).isEqualTo("FINISHED");
        assertThat(play.guestView(lobby.id(), guest.token()).scores()).hasSize(1);
    }

    @Test
    void expiredQuestionClosesOnReadAndRejectsLateAnswer() {
        var lobby = openPublishedRoom();
        var guest = lobbies.join(new LobbyModels.JoinRequest(lobby.code(), "Анна", null), UUID.randomUUID(), joinSecret());
        var round = play.start(lobby.id(), owner);
        db.update("UPDATE game_rounds SET opened_at=clock_timestamp()-interval '31 seconds', deadline=clock_timestamp()-interval '1 second' WHERE id=?", round.roundId());
        assertThat(play.guestView(lobby.id(), guest.token()).phase()).isEqualTo("RESULT");
        assertThatExceptionOfType(LobbyException.class).isThrownBy(() -> play.answer(lobby.id(), guest.token(), round.roundId(), 1));
        assertThat(db.queryForObject("SELECT count(*) FROM game_quiz_answers WHERE round_id=?", Integer.class, round.roundId())).isZero();
    }

    @Test
    void hostAndGuestCanPlayAQuizThroughHttp() throws Exception {
        var lobby = openPublishedRoom();
        var guest = lobbies.join(new LobbyModels.JoinRequest(lobby.code(), "Анна", null), UUID.randomUUID(), joinSecret());
        var user = mock(com.cards.commons.security.CurrentUserId.class);
        when(user.getCurrentUserId()).thenReturn(owner);
        var mvc = standaloneSetup(new PlayController(play, user)).setControllerAdvice(new com.cards.commons.web.GlobalExceptionHandler()).build();
        mvc.perform(post("/api/sessions/{id}/game/start", lobby.id())).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("RUNNING"));
        var game = play.hostView(lobby.id(), owner);
        makeRoundReady(lobby.id(), game.roundId());
        mvc.perform(get("/api/lobby/{id}/game", lobby.id()).header("X-Player-Token", guest.token()))
            .andExpect(status().isOk()).andExpect(jsonPath("$.correctOption").doesNotExist());
        mvc.perform(post("/api/lobby/{id}/game/answer", lobby.id()).header("X-Player-Token", guest.token())
            .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
            .content("{\"roundId\":\"" + game.roundId() + "\",\"option\":1}"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.phase").value("RESULT")).andExpect(jsonPath("$.correctOption").value(1));
    }

    @Test
    void measuresConcurrentReadinessRegistration() throws Exception {
        var lobby = openPublishedRoom();
        var players = new java.util.ArrayList<LobbyModels.JoinResult>();
        for (int i = 0; i < 30; i++) {
            players.add(lobbies.join(new LobbyModels.JoinRequest(lobby.code(), "Игрок " + i, null), UUID.randomUUID(), joinSecret()));
        }
        var round = play.start(lobby.id(), owner);
        db.update("UPDATE event_version_stages SET type='JEOPARDY' WHERE id=(SELECT stage_id FROM game_rounds WHERE id=?)", round.roundId());
        makeRoundReady(lobby.id(), round.roundId());
        var gate = new CyclicBarrier(players.size());
        var durations = new java.util.ArrayList<Long>();
        var positions = new java.util.HashSet<Integer>();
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
        assertThat(positions).hasSize(30).contains(1, 30);
        System.out.printf("Readiness service latency for 30 simultaneous presses: p50=%.2f ms p95=%.2f ms max=%.2f ms%n",
            durations.get(14) / 1_000_000.0, durations.get(28) / 1_000_000.0, durations.get(29) / 1_000_000.0);
    }
}
