package com.cards.modules.games.model.play;

import java.util.UUID;

/**
 * Описание одного сектора кейса для отрисовки колеса кейса на фронтенде.
 * Собирается из версии этапа игры и одновременно служит источником
 * случайного взвешенного выбора при подсчёте результатов кейса.
 *
 * @param id идентификатор сектора из версии этапа кейса
 * @param title название сектора, отображаемое на колесе
 * @param weight вес сектора при случайном выборе (относительная вероятность)
 * @param kind тип сектора: фиксированная сумма или "PERCENT" (процент от баланса)
 * @param amount фиксированная награда сектора в очках; null для процентных секторов
 * @param minPercent нижняя граница диапазона процентов для процентных секторов
 * @param maxPercent верхняя граница диапазона процентов для процентных секторов
 */
public record CaseSectorView(UUID id, String title, int weight, String kind, Long amount, Integer minPercent, Integer maxPercent) {}
