package com.cards.modules.games.engine;

import com.cards.commons.web.NotFoundException;
import com.cards.modules.content.access.AccessService;
import com.cards.modules.content.card.Card;
import com.cards.modules.content.card.CardService;
import com.cards.modules.content.deck.Deck;
import com.cards.modules.content.deck.DeckType;
import com.cards.modules.games.model.GameModels;
import com.cards.modules.games.model.GameModels.Draft;
import com.cards.modules.games.model.GameModels.Stage;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import tools.jackson.databind.ObjectMapper;

import java.util.List;
import java.util.UUID;

@RequiredArgsConstructor(access = AccessLevel.PACKAGE)
final class GameVersionWriter {
    private final JdbcTemplate db;
    private final CardService cards;
    private final AccessService access;
    private final ObjectMapper json;

    UUID write(UUID id, long revision, Draft draft, Long owner) {
        UUID version = UUID.randomUUID();
        db.update("INSERT INTO event_versions (id, event_id, revision, title, created_at) VALUES (?, ?, ?, ?, now())",
            version, id, revision, draft.title());
        db.update("INSERT INTO event_version_game_settings (version_id, initial_balance, auto_advance_enabled, auto_advance_delay) VALUES (?, ?, ?, ?)", version, draft.initialBalance(), draft.transition().enabled(), draft.transition().delay());
        var dynamic = draft.dynamicBalance();
        db.update("INSERT INTO event_version_dynamic_balance(version_id,enabled,reduction_enabled,lead_threshold_percent,reduction_faces) VALUES (?,?,?,?,?)", version, dynamic.enabled(), dynamic.reductionEnabled(), dynamic.leadThresholdPercent(), dynamic.reductionFaces());
        db.update("""
            INSERT INTO event_version_rank_modifiers(version_id,position,leader_penalty,trailing_bonus)
            VALUES (?,1,?,?), (?,2,?,?), (?,3,?,?)
            """, version, dynamic.leaderPenalties().get(0), dynamic.trailingBonuses().get(0),
            version, dynamic.leaderPenalties().get(1), dynamic.trailingBonuses().get(1),
            version, dynamic.leaderPenalties().get(2), dynamic.trailingBonuses().get(2));
        for (int position = 0; position < draft.stages().size(); position++) {
            publishStage(version, position, draft.stages().get(position), owner);
        }
        return version;
    }

    private void publishStage(UUID version, int position, Stage stage, Long owner) {
        if (stage.type().equals("CASE")) {
            publishCase(version, position, stage);
            return;
        }
        if (stage.type().equals("ROULETTE")) {
            publishRoulette(version, position, stage);
            return;
        }
        if (stage.type().equals("AUCTION")) {
            publishAuction(version, position, stage);
            return;
        }
        String context = "Этап «" + stage.title() + "»";
        if (stage.type().equals("JEOPARDY")) { publishJeopardy(version, position, stage, owner); return; }
        if (stage.type().equals("MARKET")) {
            publishMarket(version, position, stage, context);
            return;
        }
        if (stage.deckId() == null || stage.deckId().isBlank()) {
            throw new IllegalArgumentException(context + ". Выберите коллекцию");
        }

        Deck deck;
        List<Card> source;
        try {
            deck = access.getDeckForRead(stage.deckId(), owner);
            if (deck.getType() != DeckType.QUIZ) {
                throw new IllegalArgumentException(context + ". Выберите коллекцию викторины");
            }
            source = cards.list(stage.deckId(), owner);
        } catch (NotFoundException | AccessDeniedException exception) {
            throw new IllegalArgumentException(context + ". Коллекция недоступна");
        }
        if (source.isEmpty()) throw new IllegalArgumentException(context + ". В коллекции нет карточек");

        UUID stageId = UUID.randomUUID();
        var q = stage.quiz() == null ? new GameModels.QuizSettings(30, 100, 0, 0) : stage.quiz();
        db.update("""
            INSERT INTO event_version_stages (id, version_id, position, title, type, seconds, points) VALUES (?, ?, ?, ?, 'QUIZ', ?, ?)
            """, stageId, version, position, stage.title(), q.seconds(), q.points());
        db.update("INSERT INTO event_version_quiz_settings VALUES (?, ?, ?)", stageId, q.speedBonus(), q.wrongPenalty());
        for (int index = 0; index < source.size(); index++) {
            publishQuestion(stageId, index, source.get(index), deck.getTitle());
        }
    }

    private void publishCase(UUID version, int position, Stage stage) {
        var c = stage.caseSettings();
        GameService.checkCase(c);
        UUID stageId = UUID.randomUUID();
        // The stage table requires positive seconds; CASE uses the shared six-second countdown instead.
        db.update("INSERT INTO event_version_stages(id,version_id,position,title,type,seconds,points) VALUES (?,?,?,?, 'CASE', 60, 0)", stageId, version, position, stage.title());
        db.update("INSERT INTO event_version_case_settings(stage_id,launch_mode) VALUES (?,?)", stageId, c.launchMode());
        for (int i = 0; i < c.sectors().size(); i++) {
            var s = c.sectors().get(i);
            db.update("INSERT INTO event_version_case_sectors(id,stage_id,position,title,weight,kind,amount,min_percent,max_percent) VALUES (?,?,?,?,?,?,?,?,?)",
                UUID.randomUUID(), stageId, i, s.title(), s.weight(), s.kind(), s.amount(), s.minPercent(), s.maxPercent());
        }
    }

    private void publishRoulette(UUID version, int position, Stage stage) {
        var r = stage.roulette();
        UUID stageId = UUID.randomUUID();
        db.update("INSERT INTO event_version_stages(id,version_id,position,title,type,seconds,points) VALUES (?,?,?,?, 'ROULETTE',?,0)", stageId, version, position, stage.title(), r.seconds());
        db.update("INSERT INTO event_version_roulette_settings VALUES (?,?,?)", stageId, r.minBet(), r.maxBet());
        // The 37 numbered sectors are one immutable publication snapshot.
        var weights = new java.util.ArrayList<Object>();
        weights.add(stageId);
        weights.addAll(r.weights());
        var weightParameters = String.join(",", java.util.Collections.nCopies(37, "?"));
        db.update("""
            INSERT INTO event_version_roulette_sectors (stage_id, number, weight)
            SELECT ?, sector.ordinality::integer - 1, sector.weight
            FROM unnest(ARRAY[%s]::integer[]) WITH ORDINALITY AS sector(weight, ordinality)
            """.formatted(weightParameters), weights.toArray());
        db.update("""
            INSERT INTO event_version_roulette_multipliers (stage_id,kind,multiplier)
            VALUES (?,'NUMBER',?), (?,'RED',?), (?,'BLACK',?), (?,'EVEN',?), (?,'ODD',?)
            """, stageId, r.multipliers().get(0), stageId, r.multipliers().get(1),
            stageId, r.multipliers().get(2), stageId, r.multipliers().get(3),
            stageId, r.multipliers().get(4));
    }

    private UUID publishQuestion(UUID stage, int position, Card card, String deck) {
        return publishQuestion(stage, position, card, deck, false);
    }

    private UUID publishQuestion(UUID stage, int position, Card card, String deck, boolean jeopardy) {
        String context = "Коллекция «" + deck + "», карточка " + (position + 1) + ". ";
        QuizQuestion snapshot = jeopardy ? QuizQuestion.fromJeopardy(card, json, context) : QuizQuestion.from(card, json, context);
        UUID questionId = UUID.randomUUID();
        db.update("""
            INSERT INTO event_version_questions (id, stage_id, position, question, answer, image_id, source_deck_id, answer_rule)
            VALUES (?, ?, ?, CAST(? AS jsonb), CAST(? AS jsonb), ?, ?, ?)
            """, questionId, stage, position, json.writeValueAsString(snapshot.question()),
            json.writeValueAsString(snapshot.answer()), card.getImageId() == null ? null : UUID.fromString(card.getImageId()), card.getDeckId(),
            "ALL".equals(card.getAnswerRule()) ? "ALL" : "ANY");
        for (int index = 0; index < snapshot.options().size(); index++) {
            var option = snapshot.options().get(index);
            db.update("INSERT INTO event_version_options (question_id, position, text, correct) VALUES (?, ?, ?, ?)",
                questionId, index, option.text(), option.correct());
        }
        return questionId;
    }

    private void publishAuction(UUID version, int position, Stage stage) {
        var a = stage.auction();
        if (a.lots().isEmpty()) throw new IllegalArgumentException("Добавьте хотя бы один лот");
        for (int i = 0; i < a.lots().size(); i++) {
            var lot = a.lots().get(i);
            if (lot.title().isBlank()) throw new IllegalArgumentException("Лот " + (i + 1) + ". Укажите название");
            if (lot.reward().isBlank()) throw new IllegalArgumentException("Лот " + (i + 1) + ". Укажите награду или эффект");
        }
        UUID stageId = UUID.randomUUID();
        db.update("INSERT INTO event_version_stages(id,version_id,position,title,type,seconds,points) VALUES (?,?,?,?, 'AUCTION',?,0)", stageId, version, position, stage.title(), a.seconds());
        db.update("INSERT INTO event_version_auction_settings (stage_id,minimum_step,extension_seconds,close_mode,step_type,dispute_method,no_bid_action) VALUES (?,?,?,?,?,?,?)",
            stageId, a.minimumStep(), a.extensionSeconds(), a.closeMode(), a.stepType(), a.disputeMethod(), a.noBidAction());
        for (int i = 0; i < a.lots().size(); i++) {
            var lot = a.lots().get(i);
            db.update("INSERT INTO event_version_auction_lots (id,stage_id,position,title,description,reward,start_price,image_id) VALUES (?,?,?,?,?,?,?,?)",
                UUID.randomUUID(), stageId, i, lot.title(), lot.description(), lot.reward(), lot.startPrice(), lot.imageId());
        }
    }

    private void publishMarket(UUID version, int position, Stage stage, String context) {
        var m = stage.market();
        if (m.question().isBlank() || m.outcomeA().isBlank() || m.outcomeB().isBlank() || m.outcomeA().strip().equalsIgnoreCase(m.outcomeB().strip())) throw new IllegalArgumentException(context + ". Заполните событие и два разных исхода");
        UUID stageId = UUID.randomUUID();
        db.update("INSERT INTO event_version_stages (id, version_id, position, title, type, seconds, points) VALUES (?, ?, ?, ?, 'MARKET', ?, 0)", stageId, version, position, stage.title(), m.seconds());
        db.update("INSERT INTO event_version_market_settings (stage_id,question,outcome_a,outcome_b,min_bet,max_bet,allow_change,show_pool,no_winners,no_winners_amount,no_bets,no_bets_amount,image_id,preset_outcome,video_id) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)", stageId, m.question(), m.outcomeA(), m.outcomeB(), m.minBet(), m.maxBet(), m.allowChange(), m.showPool(), m.noWinners(), m.noWinnersAmount(), m.noBets(), m.noBetsAmount(), m.imageId(), m.presetOutcome(), m.videoId());
    }

    private void publishJeopardy(UUID version, int position, Stage stage, Long owner) {
        // New stages reference one collection; resolve its current categories at publication.
        java.util.Map<String, List<Card>> sourceByDeck = new java.util.HashMap<>();
        java.util.Map<String, Deck> decksById = new java.util.HashMap<>();
        if (stage.deckId() != null && !stage.deckId().isBlank()) {
            var deck = access.getDeckForRead(stage.deckId(), owner);
            if (deck.getType() != DeckType.JEOPARDY) throw new IllegalArgumentException("Выберите коллекцию «Своя игра»");
            var source = cards.list(stage.deckId(), owner);
            sourceByDeck.put(stage.deckId(), source);
            decksById.put(stage.deckId(), deck);
            var collectionCategories = cards.categories(stage.deckId(), owner);
            if (collectionCategories.isEmpty()) throw new IllegalArgumentException("Добавьте категории в редакторе коллекции");
            if (source.stream().anyMatch(card -> card.getCategoryId() == null || collectionCategories.stream().noneMatch(category -> category.id().equals(card.getCategoryId())))) throw new IllegalArgumentException("Распределите все карточки по категориям в коллекции");
            String categoryDeckId = stage.deckId();
            var sections = collectionCategories.stream().map(category -> new GameModels.JeopardyCategory(UUID.fromString(category.id()), category.title(), categoryDeckId, source.stream().filter(card -> category.id().equals(card.getCategoryId())).map(card -> new GameModels.JeopardyPrice(card.getId(), card.getPoints() == null ? 100 : card.getPoints())).toList())).filter(category -> !category.prices().isEmpty()).toList();
            if (sections.isEmpty()) throw new IllegalArgumentException("Добавьте карточки в категории коллекции");
            stage = new Stage(stage.id(), stage.type(), stage.title(), stage.deckId(), stage.quiz(), stage.market(), new GameModels.JeopardySettings(sections, stage.jeopardy().seconds(), stage.jeopardy().wrongPenalty(), stage.jeopardy().answerMode(), stage.jeopardy().manualBonusPercent(), stage.jeopardy().selectionMode(), stage.jeopardy().voteCloseMode()));
        }
        if (stage.jeopardy().categories().isEmpty()) throw new IllegalArgumentException("Добавьте категории для «Своей игры»");
        UUID stageId = UUID.randomUUID();
        db.update("INSERT INTO event_version_stages(id,version_id,position,title,type,seconds,points) VALUES (?,?,?,?, 'JEOPARDY',?,0)", stageId, version, position, stage.title(), stage.jeopardy().seconds());
        db.update("INSERT INTO event_version_jeopardy_settings(stage_id,wrong_penalty,answer_mode,manual_bonus_percent,selection_mode,vote_close_mode) VALUES (?,?,?,?,?,?)", stageId, stage.jeopardy().wrongPenalty(), stage.jeopardy().answerMode(), stage.jeopardy().manualBonusPercent(), stage.jeopardy().selectionMode(), stage.jeopardy().voteCloseMode());
        int categoryPosition = 0;
        int questionPosition = 0;
        for (var category : stage.jeopardy().categories()) {
            Deck deck;
            List<Card> source;
            try {
                deck = decksById.get(category.deckId());
                if (deck == null) {
                    deck = access.getDeckForRead(category.deckId(), owner);
                    decksById.put(category.deckId(), deck);
                }
                if (deck.getType() != DeckType.QUIZ && deck.getType() != DeckType.JEOPARDY) throw new IllegalArgumentException("Выберите игровую коллекцию");
                source = sourceByDeck.get(category.deckId());
                if (source == null) {
                    source = cards.list(category.deckId(), owner);
                    sourceByDeck.put(category.deckId(), source);
                }
            } catch (NotFoundException | AccessDeniedException ex) { throw new IllegalArgumentException("Коллекция категории недоступна"); }
            if (stage.deckId() != null && !stage.deckId().isBlank()) source = source.stream().filter(card -> category.id().toString().equals(card.getCategoryId())).toList();
            if (source.isEmpty() || source.size() != category.prices().size()) throw new IllegalArgumentException("Укажите стоимость каждой карточки категории");
            UUID categoryId = UUID.randomUUID();
            db.update("INSERT INTO event_version_jeopardy_categories(id,stage_id,position,title) VALUES (?,?,?,?)", categoryId, stageId, categoryPosition++, category.title());
            var prices = category.prices().stream().collect(java.util.stream.Collectors.toMap(GameModels.JeopardyPrice::cardId, java.util.function.Function.identity()));
            for (Card card : source) {
                var price = prices.get(card.getId());
                if (price == null) throw new IllegalArgumentException("Укажите стоимость каждой карточки категории");
                UUID question = publishQuestion(stageId, questionPosition++, card, deck.getTitle(), true);
                db.update("INSERT INTO event_version_jeopardy_questions(stage_id,category_id,question_id,points) VALUES (?,?,?,?)", stageId, categoryId, question, price.points());
            }
        }
    }
}
