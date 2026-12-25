package com.cards.modules.games.engine;

import com.cards.modules.content.card.Card;
import com.cards.modules.content.card.CardSide;
import com.cards.modules.content.card.ContentBlock;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Тест преобразования карточки «Своей игры» в устный вопрос: правильный вариант
 * копируется в текст ответа, а варианты выбора скрываются.
 */
class JeopardyOralQuestionTest {
    /** Проверяет перенос правильного варианта в answer и отсутствие options у устного вопроса. */
    @Test
    void copiesLegacyCorrectChoiceIntoTheAnswerWithoutChoices() {
        var card = new Card();
        var question = new ContentBlock();
        question.setType("text");
        question.setContent("Красная планета?");
        var front = new CardSide();
        front.setBlocks(List.of(question));
        card.setFront(front);
        card.setQuizOptions(List.of("Венера", "Марс"));
        card.setCorrectOption(1);

        var snapshot = QuizQuestion.fromJeopardy(card, new JsonMapper(), "Карточка. ");

        assertThat(snapshot.options()).isEmpty();
        assertThat(snapshot.answer().toString()).contains("Марс").doesNotContain("Венера");
    }
}
