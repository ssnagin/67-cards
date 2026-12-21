package com.cards.modules.games.model.play;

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
public record JeopardyState(UUID roundId, String phase, List<BoardCategory> categories, UUID respondentId, String respondentName, String respondentAvatar, Object answer, Boolean correct, Integer correctOption, String answerMode, boolean canAnswer, List<Integer> correctOptions, String selectionMode, String voteCloseMode, UUID selectorId, String selectorName, String selectorAvatar, UUID myVote, int votes, int voters, boolean canSelect) {}
