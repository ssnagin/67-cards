package com.cards.modules.games.model.play;

import java.util.List;
import java.util.UUID;

/**
 * Один столбец игрового поля «Своей игры»: категория вместе со своими вопросами.
 * Собирается из версии этапа игры и передаётся фронтенду
 * для отрисовки поля и выбора вопроса в фазе BOARD.
 *
 * @param id идентификатор категории из версии этапа игры
 * @param title название категории, отображаемое на игровом поле
 * @param questions вопросы категории в порядке следования на поле; пустой список, если вопросов нет
 */
public record BoardCategory(UUID id, String title, List<BoardQuestion> questions) {}
