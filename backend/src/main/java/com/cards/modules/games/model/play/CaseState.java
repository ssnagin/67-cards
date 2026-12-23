package com.cards.modules.games.model.play;

import io.swagger.v3.oas.annotations.media.Schema;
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
@Schema(description = "Текущее состояние этапа «Кейс» для ведущего или игрока. Содержит секторы колеса, режим запуска и результаты прокрутов в фазе RESULT; фронтенд использует его для показа кейса и синхронизации обратного отсчёта с сервером.")
public record CaseState(@Schema(description = "идентификатор текущего раунда кейса", example = "550e8400-e29b-41d4-a716-446655440000") UUID roundId, @Schema(description = "фаза раунда: PREPARING, AWAIT_RESULT или RESULT", example = "OPEN") String phase, @Schema(description = "режим запуска: \"AUTO\" (автоматически после общего отсчёта) или \"HOST\" (ожидает команду ведущего)", example = "AUTO") String launchMode, @Schema(description = "название этапа кейса", example = "История России") String stageTitle, @Schema(description = "секторы кейса в порядке следования на колесе") List<CaseSectorView> sectors, @Schema(description = "результаты прокрутов всех игроков; заполняются в представлении ведущего в фазе RESULT") List<CaseResult> results, @Schema(description = "собственный результат прокрута запросившего игрока; заполняется в представлении игрока в фазе RESULT") CaseResult myResult, @Schema(description = "время открытия кейса (начало общего отсчёта)", example = "2026-12-21T12:00:00Z") Instant opensAt, @Schema(description = "текущее время сервера для синхронизации отсчёта на клиенте", example = "2026-12-21T12:00:00Z") Instant serverNow) {}
