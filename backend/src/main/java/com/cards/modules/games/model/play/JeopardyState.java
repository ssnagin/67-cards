package com.cards.modules.games.model.play;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;
import java.util.UUID;

/**
 * Полное состояние раунда «Своей игры» для конкретного зрителя.
 * Видимость ответа и правильных вариантов зависит от роли зрителя и фазы раунда;
 * также содержит режимы выбора вопроса и данные голосования.
 *
 * @param roundId идентификатор текущего раунда «Своей игры»
 * @param phase фаза раунда: BOARD, OPEN, AWAIT_RESULT или RESULT
 * @param categories категории игрового поля с вопросами в порядке следования на поле
 * @param respondentId идентификатор игрока, нажавшего кнопку ответа; null, если нажавшего нет
 * @param respondentName отображаемое имя отвечающего игрока; null, если отвечающего нет
 * @param respondentAvatar аватар отвечающего игрока (ссылка из реестра аватаров)
 * @param answer ответ на вопрос, видимый зрителю; null, если скрыт фазой или ролью
 * @param correct ответил ли отвечающий верно; null, если результат ещё не определён
 * @param correctOption позиция правильного варианта для вопросов с одним ответом; null, если ответ скрыт
 * @param answerMode режим ответа: "MANUAL" (ответ принимает ведущий) или "CHOICE" (игрок выбирает вариант)
 * @param canAnswer может ли запросивший ответить сейчас (он отвечающий, режим CHOICE, фаза OPEN или AWAIT_RESULT)
 * @param correctOptions позиции всех правильных вариантов; заполняются при тех же условиях, что и ответ
 * @param selectionMode режим выбора вопроса: "HOST", "VOTE" или "ROUND_ROBIN"
 * @param voteCloseMode режим завершения голосования: "ALL" (автоматически, когда проголосовали все) или "HOST" (по команде ведущего)
 * @param selectorId в режиме выбора "ROUND_ROBIN" на фазе BOARD — идентификатор игрока, выбирающего вопрос; иначе null
 * @param selectorName отображаемое имя выбирающего вопрос игрока; null, если не применимо
 * @param selectorAvatar аватар выбирающего игрока (ссылка из реестра аватаров)
 * @param myVote вопрос, за который проголосовал запросивший; null, если он ещё не голосовал
 * @param votes количество поданных голосов активными игроками
 * @param voters общее число активных игроков сессии
 * @param canSelect может ли запросивший выбрать вопрос сейчас (в режиме "VOTE", если ещё не голосовал, или в "ROUND_ROBIN", если он выбирающий)
 */
@Schema(description = "Полное состояние раунда «Своей игры» для конкретного зрителя. Видимость ответа и правильных вариантов зависит от роли зрителя и фазы раунда; также содержит режимы выбора вопроса и данные голосования.")
public record JeopardyState(@Schema(description = "идентификатор текущего раунда «Своей игры»", example = "550e8400-e29b-41d4-a716-446655440000") UUID roundId, @Schema(description = "фаза раунда: BOARD, OPEN, AWAIT_RESULT или RESULT", example = "OPEN") String phase, @Schema(description = "категории игрового поля с вопросами в порядке следования на поле") List<BoardCategory> categories, @Schema(description = "идентификатор игрока, нажавшего кнопку ответа; null, если нажавшего нет", example = "550e8400-e29b-41d4-a716-446655440000") UUID respondentId, @Schema(description = "отображаемое имя отвечающего игрока; null, если отвечающего нет", example = "Мария") String respondentName, @Schema(description = "аватар отвечающего игрока (ссылка из реестра аватаров)", example = "avatar-05") String respondentAvatar, @Schema(description = "ответ на вопрос, видимый зрителю; null, если скрыт фазой или ролью") Object answer, @Schema(description = "ответил ли отвечающий верно; null, если результат ещё не определён", example = "true") Boolean correct, @Schema(description = "позиция правильного варианта для вопросов с одним ответом; null, если ответ скрыт", example = "1") Integer correctOption, @Schema(description = "режим ответа: \"MANUAL\" (ответ принимает ведущий) или \"CHOICE\" (игрок выбирает вариант)", example = "MANUAL") String answerMode, @Schema(description = "может ли запросивший ответить сейчас (он отвечающий, режим CHOICE, фаза OPEN или AWAIT_RESULT)", example = "true") boolean canAnswer, @Schema(description = "позиции всех правильных вариантов; заполняются при тех же условиях, что и ответ") List<Integer> correctOptions, @Schema(description = "режим выбора вопроса: \"HOST\", \"VOTE\" или \"ROUND_ROBIN\"", example = "HOST") String selectionMode, @Schema(description = "режим завершения голосования: \"ALL\" (автоматически, когда проголосовали все) или \"HOST\" (по команде ведущего)", example = "ALL") String voteCloseMode, @Schema(description = "в режиме выбора \"ROUND_ROBIN\" на фазе BOARD — идентификатор игрока, выбирающего вопрос; иначе null", example = "550e8400-e29b-41d4-a716-446655440000") UUID selectorId, @Schema(description = "отображаемое имя выбирающего вопрос игрока; null, если не применимо", example = "Мария") String selectorName, @Schema(description = "аватар выбирающего игрока (ссылка из реестра аватаров)", example = "avatar-05") String selectorAvatar, @Schema(description = "вопрос, за который проголосовал запросивший; null, если он ещё не голосовал", example = "550e8400-e29b-41d4-a716-446655440000") UUID myVote, @Schema(description = "количество поданных голосов активными игроками", example = "4") int votes, @Schema(description = "общее число активных игроков сессии", example = "8") int voters, @Schema(description = "может ли запросивший выбрать вопрос сейчас (в режиме \"VOTE\", если ещё не голосовал, или в \"ROUND_ROBIN\", если он выбирающий)", example = "true") boolean canSelect) {}
