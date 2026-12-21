package com.cards.modules.games.model.play;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Снимок состояния раунда рулетки для конкретной роли (ведущего или игрока).
 * Возвращается командами рулетки и опросом состояния; содержит всё необходимое
 * для отрисовки колеса, приёма ставок и показа результата.
 *
 * @param roundId идентификатор текущего раунда рулетки
 * @param phase фаза раунда ({@code OPEN}, {@code AWAIT_RESULT}, {@code RESULT})
 * @param result выпавшее число (0–36); {@code null} до фазы {@code RESULT}
 * @param minBet минимальная сумма ставки в игровых баллах (настройка этапа)
 * @param maxBet максимальная сумма ставки в игровых баллах (настройка этапа)
 * @param availableBalance свободный баланс игрока за вычетом зарезервированных ставок; {@code null} для ведущего
 * @param change изменение счёта игрока за текущий раунд; заполняется только в фазе {@code RESULT}, иначе {@code null}
 * @param bets ставки игрока за текущий раунд в порядке оформления; пустой список для ведущего
 * @param deadline момент времени, до которого принимаются ставки
 * @param serverNow текущее время сервера для синхронизации клиентского отсчёта
 */
public record RouletteState(UUID roundId, String phase, Integer result, long minBet, long maxBet, Long availableBalance, Long change, List<RouletteBet> bets, Instant deadline, Instant serverNow) {}
