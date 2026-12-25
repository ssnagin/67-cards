package com.cards.modules.games.model.play;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.UUID;

/**
 * Ставка игрока в раунде рулетки.
 * Хранится в {@code game_roulette_bets} и возвращается в составе {@link RouletteState}.
 * Идентификатор ставки служит одновременно ключом идемпотентности ({@code commandId}) команды ставки.
 *
 * @param id идентификатор ставки, первичный ключ и ключ идемпотентности команды
 * @param kind тип ставки: {@code NUMBER}, {@code RED}, {@code BLACK}, {@code EVEN} или {@code ODD}
 * @param number номер ставки (0–36); заполнен только для {@code NUMBER}, иначе {@code null}
 * @param amount сумма ставки в игровых баллах; не меньше минимума, заданного настройками этапа
 */
@Schema(description = "Ставка игрока в раунде рулетки. Хранится в game_roulette_bets и возвращается в составе RouletteState. Идентификатор ставки служит одновременно ключом идемпотентности (commandId) команды ставки.")
public record RouletteBet(@Schema(description = "идентификатор ставки, первичный ключ и ключ идемпотентности команды", example = "550e8400-e29b-41d4-a716-446655440000") UUID id, @Schema(description = "тип ставки: NUMBER, RED, BLACK, EVEN или ODD", example = "POINTS") String kind, @Schema(description = "номер ставки (0–36); заполнен только для NUMBER, иначе null", example = "17") Integer number, @Schema(description = "сумма ставки в игровых баллах; не меньше минимума, заданного настройками этапа", example = "100") long amount) {}
