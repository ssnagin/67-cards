package com.cards.modules.games.model.play;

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
/** The base sector effect and the final applied balance change. */
public record CaseResult(UUID playerId, String playerName, String playerAvatar, UUID sectorId, String sectorTitle, String kind, Long amount, Integer minPercent, Integer maxPercent, Integer percent, long baseAmount, long change, long balance) {}
