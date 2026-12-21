package com.cards.modules.games.model.play;

import io.swagger.v3.oas.annotations.media.Schema;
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
@Schema(description = "Снимок состояния раунда рулетки для конкретной роли (ведущего или игрока). Возвращается командами рулетки и опросом состояния; содержит всё необходимое для отрисовки колеса, приёма ставок и показа результата.")
public record RouletteState(@Schema(description = "идентификатор текущего раунда рулетки", example = "550e8400-e29b-41d4-a716-446655440000") UUID roundId, @Schema(description = "фаза раунда (OPEN, AWAIT_RESULT, RESULT)", example = "OPEN") String phase, @Schema(description = "выпавшее число (0–36); null до фазы RESULT", example = "17") Integer result, @Schema(description = "минимальная сумма ставки в игровых баллах (настройка этапа)", example = "10") long minBet, @Schema(description = "максимальная сумма ставки в игровых баллах (настройка этапа)", example = "500") long maxBet, @Schema(description = "свободный баланс игрока за вычетом зарезервированных ставок; null для ведущего", example = "850") Long availableBalance, @Schema(description = "изменение счёта игрока за текущий раунд; заполняется только в фазе RESULT, иначе null", example = "150") Long change, @Schema(description = "ставки игрока за текущий раунд в порядке оформления; пустой список для ведущего") List<RouletteBet> bets, @Schema(description = "момент времени, до которого принимаются ставки", example = "2026-12-21T12:00:00Z") Instant deadline, @Schema(description = "текущее время сервера для синхронизации клиентского отсчёта", example = "2026-12-21T12:00:00Z") Instant serverNow) {}
