package com.cards.modules.games.model.play;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Текущее состояние этапа «Кейс» для ведущего или игрока.
 * Содержит секторы колеса, режим запуска и результаты прокрутов в фазе RESULT;
 * фронтенд использует его для показа кейса и синхронизации обратного отсчёта с сервером.
 *
 * @param roundId идентификатор текущего раунда кейса
 * @param phase фаза раунда: PREPARING, AWAIT_RESULT или RESULT
 * @param launchMode режим запуска: "AUTO" (автоматически после общего отсчёта) или "HOST" (ожидает команду ведущего)
 * @param stageTitle название этапа кейса
 * @param sectors секторы кейса в порядке следования на колесе
 * @param results результаты прокрутов всех игроков; заполняются в представлении ведущего в фазе RESULT
 * @param myResult собственный результат прокрута запросившего игрока; заполняется в представлении игрока в фазе RESULT
 * @param opensAt время открытия кейса (начало общего отсчёта)
 * @param serverNow текущее время сервера для синхронизации отсчёта на клиенте
 */
public record CaseState(UUID roundId, String phase, String launchMode, String stageTitle, List<CaseSectorView> sectors, List<CaseResult> results, CaseResult myResult, Instant opensAt, Instant serverNow) {}
