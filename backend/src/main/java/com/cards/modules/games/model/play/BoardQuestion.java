package com.cards.modules.games.model.play;

import java.util.UUID;

/**
 * Ячейка вопроса на игровом поле «Своей игры».
 * Несёт стоимость вопроса и признак того, что он уже был разыгран,
 * и нужна фронтенду для отрисовки поля и отметки сыгранных ячеек.
 *
 * @param id идентификатор вопроса из версии этапа игры
 * @param points стоимость вопроса в очках
 * @param played был ли этот вопрос сыгран в текущей сессии
 */
public record BoardQuestion(UUID id, int points, boolean played) {}