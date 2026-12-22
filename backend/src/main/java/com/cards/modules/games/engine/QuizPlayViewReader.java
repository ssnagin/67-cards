package com.cards.modules.games.engine;

import com.cards.modules.games.cache.PublishedQuestionCache;
import com.cards.modules.games.model.play.ImageRef;
import com.cards.modules.games.model.play.Option;
import com.cards.modules.games.persistence.PlayRepository.Item;
import com.cards.modules.games.persistence.PlayRepository.Round;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.ObjectMapper;

/** Читает общую часть вопроса QUIZ и JEOPARDY в транзакции вызывающего кода. */
final class QuizPlayViewReader {
    private record SelectedAnswer(int option, List<Integer> options) {}

    private final JdbcTemplate db;
    private final ObjectMapper json;
    private PublishedQuestionCache questionCache;

    QuizPlayViewReader(JdbcTemplate db, ObjectMapper json) {
        this.db = db;
        this.json = json;
    }

    void setQuestionCache(PublishedQuestionCache cache) {
        this.questionCache = cache;
    }

    void read(PlayViewSnapshot snapshot, Round round, Item stage, UUID player) {
        Supplier<PublishedQuestionCache.Question> loadQuestion = () -> {
            // Only immutable published question data belongs in the shared cache.
            var question = db.queryForObject("SELECT question::text, answer_rule FROM event_version_questions WHERE id=?",
                (rs, row) -> new String[] {rs.getString(1), rs.getString(2)}, round.questionId());
            var options = db.query("SELECT position, text FROM event_version_options WHERE question_id=? ORDER BY position",
                (rs, row) -> new Option(rs.getInt(1), rs.getString(2)), round.questionId());
            return new PublishedQuestionCache.Question(question[0], options, question[1]);
        };
        var question = questionCache == null ? loadQuestion.get() : questionCache.get(round.questionId(), loadQuestion);
        snapshot.question = json.readValue(question.blocks(), Object.class);
        // Oral questions never expose the source card's options.
        snapshot.options = stage.type().equals("JEOPARDY") ? List.of() : question.options();
        List<Integer> correctPositions = round.phase().equals("RESULT")
            ? db.query("SELECT position FROM event_version_options WHERE question_id=? AND correct", (rs, row) -> rs.getInt(1), round.questionId())
            : List.of();
        snapshot.correctOption = correctPositions.stream().findFirst().orElse(null);
        snapshot.correctOptions = correctPositions.stream().sorted().toList();
        SelectedAnswer selected = player == null ? null : db.query(
            "SELECT option_position, coalesce(option_positions, ARRAY[option_position]) FROM game_quiz_answers WHERE round_id=? AND player_id=?",
            (rs, row) -> new SelectedAnswer(rs.getInt(1), Arrays.asList((Integer[]) rs.getArray(2).getArray())),
            round.id(), player).stream().findFirst().orElse(null);
        snapshot.chosenOption = selected == null ? null : selected.option();
        snapshot.chosenOptions = selected == null ? List.of() : selected.options();
        // Answer images must not be disclosed before the result.
        snapshot.image = round.phase().equals("RESULT") ? db.query("SELECT image_id, source_deck_id FROM event_version_questions WHERE id=? AND image_id IS NOT NULL AND source_deck_id IS NOT NULL", (rs, row) -> new ImageRef("decks/" + rs.getString(2), rs.getObject(1, UUID.class)), round.questionId()).stream().findFirst().orElse(null) : null;
        snapshot.answerRule = question.answerRule();
    }
}
