package com.cards.modules.games.model.play;



/**
 * Вариант ответа вопроса викторины в порядке отображения.
 * Используется в {@link View} для отрисовки вариантов ответа, а также в снимках
 * опубликованного вопроса при сборке views раунда.
 *
 * @param position позиция варианта в списке (индекс, начиная с 0)
 * @param text текст варианта, отображаемый игроку
 */
public record Option(int position, String text) {}
