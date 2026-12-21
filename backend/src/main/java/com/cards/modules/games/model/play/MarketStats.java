package com.cards.modules.games.model.play;



/**
 * Агрегированная статистика распределения ставок по исходам раунда рынка прогнозов.
 * Формируется {@code PlayViewReader} из снимка текущего раунда и вкладывается в {@link View}.
 * Показывается игрокам только тогда, когда настройками этапа разрешено показывать банк.
 *
 * @param playersA количество игроков, поставивших положительную ставку на исход A (0)
 * @param playersB количество игроков, поставивших положительную ставку на исход B (1)
 * @param amountA общая сумма ставок на исход A в игровых баллах
 * @param amountB общая сумма ставок на исход B в игровых баллах
 * @param visibleToPlayers видна ли статистика и банк игрокам (настройка этапа {@code showPool})
 */
public record MarketStats(int playersA, int playersB, long amountA, long amountB, boolean visibleToPlayers) {}
