package com.cards.modules.games.model.play;



import io.swagger.v3.oas.annotations.media.Schema;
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
@Schema(description = "Агрегированная статистика распределения ставок по исходам раунда рынка прогнозов. Формируется PlayViewReader из снимка текущего раунда и вкладывается в View. Показывается игрокам только тогда, когда настройками этапа разрешено показывать банк.")
public record MarketStats(@Schema(description = "количество игроков, поставивших положительную ставку на исход A (0)", example = "5") int playersA, @Schema(description = "количество игроков, поставивших положительную ставку на исход B (1)", example = "3") int playersB, @Schema(description = "общая сумма ставок на исход A в игровых баллах", example = "500") long amountA, @Schema(description = "общая сумма ставок на исход B в игровых баллах", example = "300") long amountB, @Schema(description = "видна ли статистика и банк игрокам (настройка этапа showPool)", example = "true") boolean visibleToPlayers) {}
