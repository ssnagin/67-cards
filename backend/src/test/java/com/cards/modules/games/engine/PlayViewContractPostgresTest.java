package com.cards.modules.games.engine;

import com.cards.modules.games.model.GameModels;
import com.cards.modules.games.model.LobbyModels;
import com.cards.modules.games.model.play.ImageRef;
import com.cards.modules.games.model.play.MarketStats;
import com.cards.modules.games.model.play.View;
import java.math.BigDecimal;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;

/** Проверяет вложенный HTTP-контракт и ролевую видимость игрового снимка. */
class PlayViewContractPostgresTest extends LobbyPostgresFixture {
    private static final Set<String> VIEW_FIELDS =
        Set.of("status", "scores", "serverNow", "availableBalance", "leaderDraw", "round");

    @Test
    void quizSnapshotKeepsAnswersPrivateUntilResultAndSeparatesPlayers() {
        var lobby = openPublishedRoom();
        var first = lobbies.join(new LobbyModels.JoinRequest(lobby.code(), "Анна", null), UUID.randomUUID(), joinSecret());
        var second = lobbies.join(new LobbyModels.JoinRequest(lobby.code(), "Борис", null), UUID.randomUUID(), joinSecret());
        var start = play.start(lobby.id(), owner);
        UUID image = UUID.randomUUID();
        String deck = "0123456789abcdef01234567";
        db.update("UPDATE event_version_questions SET image_id=?, source_deck_id=? WHERE id=(SELECT question_id FROM game_rounds WHERE id=?)",
            image, deck, start.roundId());

        for (var view : List.of(play.hostView(lobby.id(), owner), play.guestView(lobby.id(), first.token()))) {
            assertShape(view);
            assertThat(view.phase()).isEqualTo("PREPARING");
            assertThat(view.question()).isNull();
            assertThat(view.options()).isEmpty();
            assertHiddenAnswer(view);
            assertMarketDefaults(view);
            assertThat(view.opensAt()).isNotNull();
            assertThat(view.deadline()).isNotNull();
        }

        makeRoundReady(lobby.id(), start.roundId());
        play.answer(lobby.id(), first.token(), start.roundId(), 1);
        var firstOpen = play.guestView(lobby.id(), first.token());
        var secondOpen = play.guestView(lobby.id(), second.token());
        var hostOpen = play.hostView(lobby.id(), owner);
        for (var view : List.of(firstOpen, secondOpen, hostOpen)) {
            assertThat(view.phase()).isEqualTo("OPEN");
            assertThat(view.type()).isEqualTo("QUIZ");
            assertThat(view.question()).isNotNull();
            assertThat(view.options()).hasSize(2);
            assertHiddenAnswer(view);
            assertThat(view.scores()).allSatisfy(score -> assertThat(score.change()).isZero());
        }
        assertThat(firstOpen.chosenOption()).isEqualTo(1);
        assertThat(firstOpen.chosenOptions()).containsExactly(1);
        assertThat(secondOpen.chosenOption()).isNull();
        assertThat(secondOpen.chosenOptions()).isEmpty();
        assertThat(hostOpen.chosenOption()).isNull();
        assertThat(hostOpen.chosenOptions()).isEmpty();
        assertThat(hostOpen.availableBalance()).isNull();
        assertThat(firstOpen.availableBalance()).isNotNull();
        var json = new JsonMapper();
        assertThat(json.valueToTree(firstOpen).get("round").get("stage").get("correctOption").isNull()).isTrue();
        assertThat(json.valueToTree(secondOpen).get("round").get("stage").get("chosenOption").isNull()).isTrue();
        assertThat(json.valueToTree(hostOpen).get("round").get("stage").get("chosenOption").isNull()).isTrue();

        play.answer(lobby.id(), second.token(), start.roundId(), 0);
        for (var view : List.of(play.hostView(lobby.id(), owner), play.guestView(lobby.id(), first.token()),
                play.guestView(lobby.id(), second.token()))) {
            assertShape(view);
            assertThat(view.phase()).isEqualTo("RESULT");
            assertThat(view.correctOption()).isEqualTo(1);
            assertThat(view.correctOptions()).containsExactly(1);
            assertThat(view.image()).isEqualTo(new ImageRef("decks/" + deck, image));
            assertMarketDefaults(view);
        }
        assertThat(play.guestView(lobby.id(), first.token()).chosenOptions()).containsExactly(1);
        assertThat(play.guestView(lobby.id(), second.token()).chosenOptions()).containsExactly(0);
        assertThat(play.hostView(lobby.id(), owner).chosenOptions()).isEmpty();

        var finished = play.next(lobby.id(), owner, start.roundId());
        assertShape(finished);
        assertThat(finished.status()).isEqualTo("FINISHED");
        assertThat(finished.roundId()).isNull();
        assertThat(finished.phase()).isNull();
        assertThat(finished.type()).isNull();
        assertThat(finished.question()).isNull();
        assertThat(finished.options()).isEmpty();
        assertThat(finished.scores()).hasSize(2);
        assertThat(finished.serverNow()).isNotNull();
        assertHiddenAnswer(finished);
        assertMarketDefaults(finished);
    }

    @Test
    void marketSnapshotProtectsBetsPoolOutcomeAndVideoByRoleAndPhase() {
        UUID event = UUID.randomUUID();
        UUID video = UUID.randomUUID();
        games.save(event, owner, new GameModels.SaveRequest("Игра", 0L, List.of(), 100));
        db.update("INSERT INTO market_video_assets(id,event_id,duration_ms,size_bytes) VALUES (?,?,?,?)", video, event, 10000, 123);
        var settings = new GameModels.MarketSettings("Что произойдёт?", "Да", "Нет", 60, 1, 100,
            true, false, "NONE", 0, "NONE", 0, null, 1, video);
        games.save(event, owner, new GameModels.SaveRequest("Игра", 1L,
            List.of(new GameModels.Stage(UUID.randomUUID(), "MARKET", "Прогноз", null, null, settings)), 100));
        var lobby = lobbies.open(event, owner);
        var first = lobbies.join(new LobbyModels.JoinRequest(lobby.code(), "Анна", null), UUID.randomUUID(), joinSecret());
        var second = lobbies.join(new LobbyModels.JoinRequest(lobby.code(), "Борис", null), UUID.randomUUID(), joinSecret());
        var start = play.start(lobby.id(), owner);

        var preparing = play.guestView(lobby.id(), first.token());
        assertShape(preparing);
        assertThat(preparing.phase()).isEqualTo("PREPARING");
        assertThat(preparing.question()).isNull();
        assertThat(preparing.options()).isEmpty();
        assertMarketDefaults(preparing);
        assertHiddenAnswer(preparing);

        makeRoundReady(lobby.id(), start.roundId());
        play.bet(lobby.id(), first.token(), start.roundId(), 0, 40, 0);
        play.bet(lobby.id(), second.token(), start.roundId(), 1, 30, 0);
        var host = play.hostView(lobby.id(), owner);
        var firstView = play.guestView(lobby.id(), first.token());
        var secondView = play.guestView(lobby.id(), second.token());
        assertShape(host);
        assertThat(host.question()).isEqualTo("Что произойдёт?");
        assertThat(host.options()).hasSize(2);
        assertThat(host.marketStats()).isEqualTo(new MarketStats(1, 1, 40, 30, false));
        assertThat(host.pool()).isEqualTo(70);
        assertThat(host.betA()).isZero();
        assertThat(host.betB()).isZero();
        assertThat(host.availableBalance()).isNull();
        assertThat(firstView.betA()).isEqualTo(40);
        assertThat(firstView.betB()).isZero();
        assertThat(firstView.betRevisionA()).isEqualTo(1);
        assertThat(firstView.availableBalance()).isEqualTo(60);
        assertThat(secondView.betA()).isZero();
        assertThat(secondView.betB()).isEqualTo(30);
        assertThat(secondView.betRevisionB()).isEqualTo(1);
        assertThat(secondView.availableBalance()).isEqualTo(70);
        for (var view : List.of(firstView, secondView)) {
            assertThat(view.marketStats()).isNull();
            assertThat(view.pool()).isNull();
            assertThat(view.correctOption()).isNull();
            assertThat(view.marketVideoId()).isNull();
            assertThat(view.marketVideoAvailable()).isTrue();
            assertThat(view.marketVideoStarted()).isFalse();
        }
        assertThat(host.marketVideoId()).isNull();
        assertThat(host.correctOption()).isNull();
        var json = new JsonMapper();
        assertThat(json.valueToTree(firstView).get("round").get("stage").get("marketStats").isNull()).isTrue();
        assertThat(json.valueToTree(firstView).get("round").get("stage").get("marketVideoId").isNull()).isTrue();
        assertThat(json.valueToTree(host).get("round").get("stage").get("betA").asLong()).isZero();

        db.update("UPDATE event_version_market_settings SET show_pool=true");
        assertThat(play.guestView(lobby.id(), first.token()).marketStats()).isEqualTo(new MarketStats(1, 1, 40, 30, true));
        assertThat(play.guestView(lobby.id(), first.token()).pool()).isEqualTo(70);
        play.closeRound(lobby.id(), owner, start.roundId());
        assertThat(play.hostView(lobby.id(), owner).phase()).isEqualTo("AWAIT_RESULT");
        assertThat(play.hostView(lobby.id(), owner).correctOption()).isNull();
        play.startMarketVideo(lobby.id(), owner, start.roundId());
        assertThat(play.hostView(lobby.id(), owner).marketVideoId()).isEqualTo(video);
        assertThat(play.guestView(lobby.id(), first.token()).marketVideoStarted()).isTrue();
        assertThat(play.guestView(lobby.id(), first.token()).marketVideoId()).isNull();
        assertThat(play.guestView(lobby.id(), first.token()).correctOption()).isNull();
        play.finishMarketVideo(lobby.id(), owner, start.roundId(), true);
        assertThat(play.guestView(lobby.id(), first.token()).phase()).isEqualTo("RESULT");
        assertThat(play.guestView(lobby.id(), first.token()).correctOption()).isEqualTo(1);
    }

    @Test
    void caseSnapshotHasNoDeadlineOrMarketDataEvenWhileAwaitingResult() {
        var sectors = List.of(new GameModels.CaseSector(UUID.randomUUID(), "Плюс", 1, "POINTS", 500L, null, null));
        var stage = new GameModels.Stage(UUID.randomUUID(), "CASE", "Кейс", null, null, null, null, null, null,
            new GameModels.CaseSettings("HOST", sectors));
        UUID event = UUID.randomUUID();
        games.save(event, owner, new GameModels.SaveRequest("Игра", 0L, List.of(stage), 1000));
        var lobby = lobbies.open(event, owner);
        var player = lobbies.join(new LobbyModels.JoinRequest(lobby.code(), "Анна", null), UUID.randomUUID(), joinSecret());
        var start = play.start(lobby.id(), owner);
        var view = play.guestView(lobby.id(), player.token());
        assertShape(view);
        assertThat(view.type()).isEqualTo("CASE");
        assertThat(view.phase()).isEqualTo("AWAIT_RESULT");
        assertThat(view.opensAt()).isNotNull();
        assertThat(view.deadline()).isNull();
        assertThat(view.question()).isNull();
        assertThat(view.options()).isEmpty();
        assertHiddenAnswer(view);
        assertMarketDefaults(view);
        play.spinCase(lobby.id(), owner, start.roundId());
        var result = play.guestView(lobby.id(), player.token());
        assertThat(result.phase()).isEqualTo("RESULT");
        assertThat(result.deadline()).isNull();
        assertThat(result.scores()).singleElement().satisfies(score -> assertThat(score.balance()).isEqualTo(1500));
        assertMarketDefaults(result);
    }

    @Test
    void rouletteUsesGenericSnapshotInsteadOfExposingModeBets() {
        var settings = new GameModels.RouletteSettings(30, 1, 1000, Collections.nCopies(37, 1),
            List.of("36", "2", "2", "2", "2").stream().map(BigDecimal::new).toList());
        var stage = new GameModels.Stage(UUID.randomUUID(), "ROULETTE", "Рулетка", null, null, null, null, null, settings);
        UUID event = UUID.randomUUID();
        games.save(event, owner, new GameModels.SaveRequest("Игра", 0L, List.of(stage), 1000));
        var lobby = lobbies.open(event, owner);
        var player = lobbies.join(new LobbyModels.JoinRequest(lobby.code(), "Анна", null), UUID.randomUUID(), joinSecret());
        var start = play.start(lobby.id(), owner);
        makeRoundReady(lobby.id(), start.roundId());
        play.rouletteBet(lobby.id(), player.token(), start.roundId(), UUID.randomUUID(), "RED", null, 100);
        var view = play.guestView(lobby.id(), player.token());
        assertShape(view);
        assertThat(view.type()).isEqualTo("ROULETTE");
        assertThat(view.phase()).isEqualTo("OPEN");
        assertThat(view.question()).isNull();
        assertThat(view.options()).isEmpty();
        assertThat(view.deadline()).isNotNull();
        // The separate roulette state, not View, accounts for reserved roulette bets.
        assertThat(view.availableBalance()).isEqualTo(1000);
        assertThat(play.rouletteGuest(lobby.id(), player.token()).availableBalance()).isEqualTo(900);
        assertHiddenAnswer(view);
        assertMarketDefaults(view);
    }

    private static void assertShape(View view) {
        var node = new JsonMapper().valueToTree(view);
        assertThat(node.propertyNames()).containsExactlyInAnyOrderElementsOf(VIEW_FIELDS);
        assertThat(node.get("serverNow").isNull()).isFalse();
        if (view.roundId() == null) {
            assertThat(node.get("round").isNull()).isTrue();
            return;
        }
        var round = node.get("round");
        assertThat(round.propertyNames()).containsExactlyInAnyOrder(
            "id", "phase", "type", "stageTitle", "opensAt", "deadline", "stage");
        var stage = round.get("stage");
        if (view.type().equals("MARKET")) {
            assertThat(stage.propertyNames()).containsExactlyInAnyOrder(
                "question", "options", "correctOption", "betA", "betB", "betRevisionA",
                "betRevisionB", "pool", "allowChange", "minBet", "maxBet", "marketStats",
                "presetOutcomeEnabled", "marketVideoAvailable", "marketVideoStarted",
                "marketVideoId", "image");
        } else if (view.type().equals("QUIZ") || view.type().equals("JEOPARDY")) {
            assertThat(stage.propertyNames()).containsExactlyInAnyOrder(
                "question", "options", "correctOption", "chosenOption", "answerRule",
                "correctOptions", "chosenOptions", "image");
        } else {
            assertThat(stage.propertyNames()).containsExactly("image");
        }
    }

    private static void assertHiddenAnswer(View view) {
        assertThat(view.correctOption()).isNull();
        assertThat(view.correctOptions()).isEmpty();
        assertThat(view.image()).isNull();
    }

    private static void assertMarketDefaults(View view) {
        assertThat(view.betA()).isZero();
        assertThat(view.betB()).isZero();
        assertThat(view.betRevisionA()).isZero();
        assertThat(view.betRevisionB()).isZero();
        assertThat(view.pool()).isNull();
        assertThat(view.allowChange()).isFalse();
        assertThat(view.minBet()).isZero();
        assertThat(view.maxBet()).isZero();
        assertThat(view.marketStats()).isNull();
        assertThat(view.presetOutcomeEnabled()).isFalse();
        assertThat(view.marketVideoAvailable()).isFalse();
        assertThat(view.marketVideoStarted()).isFalse();
        assertThat(view.marketVideoId()).isNull();
    }
}
