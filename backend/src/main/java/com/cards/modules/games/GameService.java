package com.cards.modules.games;

import com.cards.commons.web.NotFoundException;
import com.cards.modules.content.access.AccessService;
import com.cards.modules.content.card.Card;
import com.cards.modules.content.card.CardService;
import com.cards.modules.content.deck.Deck;
import com.cards.modules.content.deck.DeckType;
import com.cards.modules.games.GameModels.Draft;
import com.cards.modules.games.GameModels.SaveRequest;
import com.cards.modules.games.GameModels.Stage;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class GameService {
    private static final String DRAFT_ROWS = """
        SELECT e.id, e.title, e.updated_at, e.revision, e.published_version_id, e.published_revision, coalesce(gs.initial_balance, 0) AS initial_balance,
               coalesce(gs.auto_advance_enabled, false) AS auto_advance_enabled, coalesce(gs.auto_advance_delay, 10) AS auto_advance_delay,
               s.id AS stage_id, s.type, s.title AS stage_title, s.deck_id,
               q.seconds AS q_seconds, q.points AS q_points, q.speed_bonus, q.wrong_penalty,
               m.question AS market_question, m.outcome_a, m.outcome_b, m.seconds AS market_seconds,
               m.min_bet, m.max_bet, m.allow_change, m.show_pool, m.no_winners, m.no_winners_amount, m.no_bets, m.no_bets_amount, m.image_id AS market_image_id
        FROM events e LEFT JOIN event_draft_stages s ON s.event_id = e.id
        LEFT JOIN event_game_settings gs ON gs.event_id=e.id
        LEFT JOIN event_draft_quiz_settings q ON q.event_id=s.event_id AND q.stage_id=s.id
        LEFT JOIN event_draft_market_settings m ON m.event_id=s.event_id AND m.stage_id=s.id
        WHERE e.owner_id = ?
        """;

    private final JdbcTemplate db;
    private final CardService cards;
    private final AccessService access;
    private final ObjectMapper json;

    public List<Draft> list(Long owner) {
        return db.query(DRAFT_ROWS + " ORDER BY e.updated_at DESC, e.id, s.position", this::readDrafts, owner);
    }

    public Draft get(UUID id, Long owner) {
        return db.query(DRAFT_ROWS + " AND e.id = ? ORDER BY s.position", this::readDrafts, owner, id).stream()
            .findFirst().orElseThrow(() -> new NotFoundException("Мероприятие не найдено"));
    }

    private List<Draft> readDrafts(ResultSet rows) throws SQLException {
        var drafts = new ArrayList<Draft>();
        Draft current = null;
        while (rows.next()) {
            UUID id = rows.getObject("id", UUID.class);
            if (current == null || !current.id().equals(id)) {
                current = new Draft(id, rows.getString("title"), rows.getTimestamp("updated_at").toInstant(),
                    rows.getLong("revision"), new ArrayList<>(), rows.getObject("published_version_id", UUID.class),
                    rows.getObject("published_revision", Long.class), rows.getInt("initial_balance"),
                    new GameModels.TransitionSettings(rows.getBoolean("auto_advance_enabled"), rows.getInt("auto_advance_delay")));
                drafts.add(current);
            }
            UUID stageId = rows.getObject("stage_id", UUID.class);
            if (stageId != null) {
                String type = rows.getString("type");
                var quiz = rows.getObject("q_seconds") == null ? null : new GameModels.QuizSettings(rows.getInt("q_seconds"), rows.getInt("q_points"), rows.getInt("speed_bonus"), rows.getInt("wrong_penalty"));
                var market = rows.getObject("market_seconds") == null ? null : new GameModels.MarketSettings(rows.getString("market_question"), rows.getString("outcome_a"), rows.getString("outcome_b"), rows.getInt("market_seconds"), rows.getInt("min_bet"), rows.getInt("max_bet"), rows.getBoolean("allow_change"), rows.getBoolean("show_pool"), rows.getString("no_winners"), rows.getInt("no_winners_amount"), rows.getString("no_bets"), rows.getInt("no_bets_amount"), rows.getObject("market_image_id", UUID.class));
                current.stages().add(new Stage(stageId, type, rows.getString("stage_title"), rows.getString("deck_id"), quiz, market));
            }
        }
        return drafts;
    }

    @Transactional
    public Draft save(UUID id, Long owner, SaveRequest request) {
        checkStages(request.stages());

        if (request.revision() == 0) {
            int inserted = db.update("""
                INSERT INTO events (id, owner_id, title, revision, updated_at) VALUES (?, ?, ?, 1, now())
                ON CONFLICT (id) DO NOTHING
                """, id, owner, request.title());
            if (inserted == 1) {
                var transition = request.transition() == null ? new GameModels.TransitionSettings(false, 10) : request.transition();
                db.update("INSERT INTO event_game_settings (event_id, initial_balance, auto_advance_enabled, auto_advance_delay) VALUES (?, ?, ?, ?)", id, request.initialBalance() == null ? 0 : request.initialBalance(), transition.enabled(), transition.delay());
                saveStages(id, request.stages());
                return get(id, owner);
            }

            // A lost response can be retried with the same ID and original contents.
            Draft existing = db.query(DRAFT_ROWS + " AND e.id = ? ORDER BY s.position", this::readDrafts, owner, id)
                .stream().findFirst().orElse(null);
            if (existing != null && existing.revision() == 1 && existing.title().equals(request.title())
                && existing.stages().equals(normalizeStages(request.stages()))
                && existing.initialBalance() == (request.initialBalance() == null ? 0 : request.initialBalance())
                && (request.transition() == null || existing.transition().equals(request.transition()))) {
                return existing;
            }
            throw new IllegalArgumentException("Идентификатор мероприятия уже занят");
        }

        lockDraft(id, owner, request.revision());
        // Older clients omit quiz settings; retain them for matching existing stages.
        var oldStages = get(id, owner).stages();
        var retained = request.stages().stream().map(stage -> {
            if (!stage.type().equals("QUIZ") || stage.quiz() != null) return stage;
            return oldStages.stream().filter(old -> old.id().equals(stage.id()) && old.type().equals("QUIZ"))
                .findFirst().map(old -> new Stage(stage.id(), stage.type(), stage.title(), stage.deckId(), old.quiz(), null))
                .orElse(stage);
        }).toList();
        db.update("UPDATE events SET title = ?, revision = revision + 1, updated_at = now() WHERE id = ?",
            request.title(), id);
        if (request.initialBalance() != null) db.update("UPDATE event_game_settings SET initial_balance=? WHERE event_id=?", request.initialBalance(), id);
        if (request.transition() != null) db.update("UPDATE event_game_settings SET auto_advance_enabled=?, auto_advance_delay=? WHERE event_id=?", request.transition().enabled(), request.transition().delay(), id);
        db.update("DELETE FROM event_draft_stages WHERE event_id = ?", id);
        saveStages(id, retained);
        return get(id, owner);
    }

    private List<Stage> normalizeStages(List<Stage> stages) {
        return stages.stream().map(stage -> stage.type().equals("QUIZ") && stage.quiz() == null
            ? new Stage(stage.id(), stage.type(), stage.title(), stage.deckId(), new GameModels.QuizSettings(30, 100, 0, 0), null)
            : stage).toList();
    }

    private void checkStages(List<Stage> stages) {
        var ids = new HashSet<UUID>();
        for (Stage stage : stages) {
            if (!List.of("QUIZ", "MARKET").contains(stage.type())) throw new IllegalArgumentException("Неизвестный тип этапа");
            if (stage.type().equals("MARKET")) {
                var m = stage.market();
                if (m == null || m.question() == null || m.outcomeA() == null || m.outcomeB() == null || m.minBet() > m.maxBet()
                    || m.noWinners() == null || !List.of("NONE", "RETURN", "REWARD", "PENALTY").contains(m.noWinners())
                    || m.noBets() == null || !List.of("NONE", "REWARD", "PENALTY").contains(m.noBets())) throw new IllegalArgumentException("Проверьте настройки рынка прогнозов");
            }
            if (!ids.add(stage.id())) {
                throw new IllegalArgumentException("В сценарии повторяется один и тот же этап");
            }
        }
    }

    private void saveStages(UUID id, List<Stage> stages) {
        for (int position = 0; position < stages.size(); position++) {
            Stage stage = stages.get(position);
            db.update("""
                INSERT INTO event_draft_stages (event_id, id, position, type, title, deck_id)
                VALUES (?, ?, ?, ?, ?, ?)
                """, id, stage.id(), position, stage.type(), stage.title(), stage.deckId());
            if (stage.type().equals("QUIZ")) {
                var q = stage.quiz() == null ? new GameModels.QuizSettings(30, 100, 0, 0) : stage.quiz();
                db.update("INSERT INTO event_draft_quiz_settings VALUES (?, ?, ?, ?, ?, ?)", id, stage.id(), q.seconds(), q.points(), q.speedBonus(), q.wrongPenalty());
            } else {
                var m = stage.market();
                db.update("INSERT INTO event_draft_market_settings VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)", id, stage.id(), m.question(), m.outcomeA(), m.outcomeB(), m.seconds(), m.minBet(), m.maxBet(), m.allowChange(), m.showPool(), m.noWinners(), m.noWinnersAmount(), m.noBets(), m.noBetsAmount(), m.imageId());
            }
        }
    }

    private void lockDraft(UUID id, Long owner, long expectedRevision) {
        long revision = db.query("SELECT revision FROM events WHERE id = ? AND owner_id = ? FOR UPDATE",
            (rows, row) -> rows.getLong(1), id, owner).stream().findFirst()
            .orElseThrow(() -> new NotFoundException("Мероприятие не найдено"));
        if (revision != expectedRevision) {
            throw new IllegalArgumentException("Черновик уже изменён. Обновите игру и повторите действие");
        }
    }

    @Transactional
    public Draft publish(UUID id, Long owner, long revision) {
        return publish(id, owner, revision, false);
    }

    @Transactional
    public Draft publishFresh(UUID id, Long owner, long revision) {
        return publish(id, owner, revision, true);
    }

    private Draft publish(UUID id, Long owner, long revision, boolean fresh) {
        lockDraft(id, owner, revision);
        Draft draft = get(id, owner);
        if (!fresh && Objects.equals(draft.publishedRevision(), revision)) return draft;
        if (draft.stages().isEmpty()) throw new IllegalArgumentException("Добавьте хотя бы один этап");

        UUID version = UUID.randomUUID();
        db.update("INSERT INTO event_versions (id, event_id, revision, title, created_at) VALUES (?, ?, ?, ?, now())",
            version, id, revision, draft.title());
        db.update("INSERT INTO event_version_game_settings (version_id, initial_balance, auto_advance_enabled, auto_advance_delay) VALUES (?, ?, ?, ?)", version, draft.initialBalance(), draft.transition().enabled(), draft.transition().delay());
        for (int position = 0; position < draft.stages().size(); position++) {
            publishStage(version, position, draft.stages().get(position), owner);
        }
        db.update("UPDATE events SET published_version_id = ?, published_revision = ? WHERE id = ?", version, revision, id);
        return get(id, owner);
    }

    private void publishStage(UUID version, int position, Stage stage, Long owner) {
        String context = "Этап «" + stage.title() + "»";
        if (stage.type().equals("MARKET")) {
            var m = stage.market();
            if (m.question().isBlank() || m.outcomeA().isBlank() || m.outcomeB().isBlank() || m.outcomeA().strip().equalsIgnoreCase(m.outcomeB().strip())) throw new IllegalArgumentException(context + ". Заполните событие и два разных исхода");
            UUID stageId = UUID.randomUUID();
            db.update("INSERT INTO event_version_stages (id, version_id, position, title, type, seconds, points) VALUES (?, ?, ?, ?, 'MARKET', ?, 0)", stageId, version, position, stage.title(), m.seconds());
            db.update("INSERT INTO event_version_market_settings VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)", stageId, m.question(), m.outcomeA(), m.outcomeB(), m.minBet(), m.maxBet(), m.allowChange(), m.showPool(), m.noWinners(), m.noWinnersAmount(), m.noBets(), m.noBetsAmount(), m.imageId());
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

    private void publishQuestion(UUID stage, int position, Card card, String deck) {
        String context = "Коллекция «" + deck + "», карточка " + (position + 1) + ". ";
        QuizQuestion snapshot = QuizQuestion.from(card, json, context);
        UUID questionId = UUID.randomUUID();
        db.update("""
            INSERT INTO event_version_questions (id, stage_id, position, question, answer, image_id, source_deck_id)
            VALUES (?, ?, ?, CAST(? AS jsonb), CAST(? AS jsonb), ?, ?)
            """, questionId, stage, position, json.writeValueAsString(snapshot.question()),
            json.writeValueAsString(snapshot.answer()), card.getImageId() == null ? null : UUID.fromString(card.getImageId()), card.getDeckId());
        for (int index = 0; index < snapshot.options().size(); index++) {
            var option = snapshot.options().get(index);
            db.update("INSERT INTO event_version_options (question_id, position, text, correct) VALUES (?, ?, ?, ?)",
                questionId, index, option.text(), option.correct());
        }
    }
}
