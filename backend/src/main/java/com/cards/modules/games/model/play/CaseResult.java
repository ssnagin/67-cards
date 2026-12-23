package com.cards.modules.games.model.play;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.UUID;

/**
 * Итог прокрута кейса игроком на этапе «Кейс».
 * Формируется из таблицы результатов прокрутов в фазе RESULT и показывает
 * выпавший сектор, его эффект и баланс игрока после применения изменения.
 *
 * @param playerId идентификатор игрока
 * @param playerName отображаемое имя игрока
 * @param playerAvatar аватар игрока (ссылка из реестра аватаров)
 * @param sectorId идентификатор выпавшего сектора
 * @param sectorTitle название выпавшего сектора
 * @param kind тип сектора: фиксированная сумма или "PERCENT" (процент от баланса)
 * @param amount фиксированная награда сектора в очках; null для процентных секторов
 * @param minPercent нижняя граница диапазона процентов для процентных секторов
 * @param maxPercent верхняя граница диапазона процентов для процентных секторов
 * @param percent выпавшее изменение баланса в процентах для процентных секторов; null для фиксированных
 * @param baseAmount базовый эффект сектора до применения модификаторов ранга, в очках
 * @param change итоговое изменение баланса в очках после применения модификаторов ранга
 * @param balance баланс игрока в очках после применения изменения
 */
@Schema(description = "Итог прокрута кейса игроком на этапе «Кейс». Формируется из таблицы результатов прокрутов в фазе RESULT и показывает выпавший сектор, его эффект и баланс игрока после применения изменения.")
public record CaseResult(@Schema(description = "идентификатор игрока", example = "550e8400-e29b-41d4-a716-446655440000") UUID playerId, @Schema(description = "отображаемое имя игрока", example = "Мария") String playerName, @Schema(description = "аватар игрока (ссылка из реестра аватаров)", example = "avatar-05") String playerAvatar, @Schema(description = "идентификатор выпавшего сектора", example = "550e8400-e29b-41d4-a716-446655440000") UUID sectorId, @Schema(description = "название выпавшего сектора", example = "Золотая лихорадка") String sectorTitle, @Schema(description = "тип сектора: фиксированная сумма или \"PERCENT\" (процент от баланса)", example = "POINTS") String kind, @Schema(description = "фиксированная награда сектора в очках; null для процентных секторов", example = "100") Long amount, @Schema(description = "нижняя граница диапазона процентов для процентных секторов", example = "-10") Integer minPercent, @Schema(description = "верхняя граница диапазона процентов для процентных секторов", example = "50") Integer maxPercent, @Schema(description = "выпавшее изменение баланса в процентах для процентных секторов; null для фиксированных", example = "25") Integer percent, @Schema(description = "базовый эффект сектора до применения модификаторов ранга, в очках", example = "100") long baseAmount, @Schema(description = "итоговое изменение баланса в очках после применения модификаторов ранга", example = "150") long change, @Schema(description = "баланс игрока в очках после применения изменения", example = "1000") long balance) {}
