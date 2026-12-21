package com.cards.modules.games.model.play;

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
public record RouletteBet(UUID id, String kind, Integer number, long amount) {}
