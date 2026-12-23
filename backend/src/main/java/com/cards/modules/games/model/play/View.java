package com.cards.modules.games.model.play;
import com.fasterxml.jackson.annotation.JsonValue;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import com.cards.modules.games.engine.DynamicBalance;

/**
 * Внутренний плоский ролевой снимок текущего состояния игровой сессии.
 * Собирается {@code PlayViewReader} из снимка текущей транзакции. При выдаче
 * через HTTP сериализуется как {@link PlayViewResponse}: общие данные и раунд
 * вложены отдельно, а поля других режимов не передаются клиенту.
 *
 * @param status статус сессии ({@code RUNNING}, {@code FINISHED}, {@code CLOSED} и т.п.)
 * @param roundId идентификатор текущего раунда; {@code null}, если активного раунда нет
 * @param phase фаза раунда ({@code PREPARING}, {@code BOARD}, {@code OPEN}, {@code AWAIT_RESULT}, {@code RESULT})
 * @param type тип активного этапа ({@code QUIZ}, {@code JEOPARDY}, {@code MARKET}, {@code AUCTION}, {@code CASE}, {@code ROULETTE}); {@code null}, если раунда нет
 * @param stageTitle заголовок этапа
 * @param question содержимое вопроса: JSON-блоки для викторины или текст вопроса для рынка; скрыт до открытия раунда
 * @param options варианты ответа; пусты для устных вопросов и этапов без вариантов
 * @param opensAt момент открытия вопроса или контента, используется для отсчёта
 * @param deadline момент завершения приёма ответов или ставок; {@code null}, если дедлайна нет
 * @param correctOption позиция первого правильного ответа; заполняется только в фазе {@code RESULT}, иначе {@code null} (устаревшее поле для вопросов с одним ответом)
 * @param chosenOption позиция первого выбранного игроком ответа; {@code null}, если ответ не выбран (в том числе в снимке ведущего)
 * @param betA сумма ставки игрока на исход A рынка (0); 0 для этапов, отличных от рынка
 * @param betB сумма ставки игрока на исход B рынка (1); 0 для этапов, отличных от рынка
 * @param betRevisionA ревизия ставки на исход A; нужна для проверки конфликта при изменении ставки; 0, если ставки нет
 * @param betRevisionB ревизия ставки на исход B; нужна для проверки конфликта при изменении ставки; 0, если ставки нет
 * @param pool общий банк рынка (сумма ставок на оба исхода); {@code null}, если банк не показывается
 * @param allowChange разрешено ли изменение ставки рынка; {@code false} для прочих этапов
 * @param minBet минимальная сумма ставки в игровых баллах
 * @param maxBet максимальная сумма ставки в игровых баллах
 * @param scores таблица сессии, отсортированная по убыванию баланса
 * @param serverNow текущее время сервера для синхронизации клиентского отсчёта
 * @param availableBalance свободный баланс игрока за вычетом зарезервированных ставок; {@code null} для ведущего
 * @param image изображение ответа викторины или лота аукциона; показывается только после раскрытия результата, иначе {@code null}
 * @param leaderDraw бросок кубика динамического баланса за текущий раунд; заполняется только в фазе {@code RESULT}, иначе {@code null}
 * @param answerRule текстовое пояснение ответа для вопроса викторины; {@code null} для прочих этапов
 * @param correctOptions все правильные позиции ответа, отсортированные по возрастанию; пусты до раскрытия результата
 * @param chosenOptions все позиции выбранных игроком ответов; пусты, если ответ не выбран
 * @param marketStats статистика распределения ставок по исходам рынка; {@code null} для не-рыночных этапов или когда банк не показывается
 * @param presetOutcomeEnabled задан ли для рынка заранее определённый исход
 * @param marketVideoAvailable настроено ли для рынка видео
 * @param marketVideoStarted запущено ли показ видео для текущего раунда
 * @param marketVideoId идентификатор видео для ведущего во время показа; {@code null} для игроков и если показ не начат
 */
@Schema(implementation = PlayViewResponse.class, description = "Вложенный HTTP-снимок текущей игровой сессии. Внутренний View собирается PlayViewReader и сериализуется через PlayViewResponse.")
public record View(@Schema(description = "статус сессии (RUNNING, FINISHED, CLOSED и т.п.)", example = "RUNNING") String status, @Schema(description = "идентификатор текущего раунда; null, если активного раунда нет", example = "550e8400-e29b-41d4-a716-446655440000") UUID roundId, @Schema(description = "фаза раунда (PREPARING, BOARD, OPEN, AWAIT_RESULT, RESULT)", example = "OPEN") String phase, @Schema(description = "тип активного этапа (QUIZ, JEOPARDY, MARKET, AUCTION, CASE, ROULETTE); null, если раунда нет", example = "QUIZ") String type, @Schema(description = "заголовок этапа", example = "История России") String stageTitle,
                       @Schema(description = "содержимое вопроса: JSON-блоки для викторины или текст вопроса для рынка; скрыт до открытия раунда", example = "В каком году был основан Санкт-Петербург?") Object question, @Schema(description = "варианты ответа; пусты для устных вопросов и этапов без вариантов") List<Option> options, @Schema(description = "момент открытия вопроса или контента, используется для отсчёта", example = "2026-12-21T12:00:00Z") Instant opensAt, @Schema(description = "момент завершения приёма ответов или ставок; null, если дедлайна нет", example = "2026-12-21T12:00:00Z") Instant deadline, @Schema(description = "позиция первого правильного ответа; заполняется только в фазе RESULT, иначе null (устаревшее поле для вопросов с одним ответом)", example = "1") Integer correctOption,
                       @Schema(description = "позиция первого выбранного игроком ответа; null, если ответ не выбран (в том числе в снимке ведущего)", example = "1") Integer chosenOption, @Schema(description = "сумма ставки игрока на исход A рынка (0); 0 для этапов, отличных от рынка", example = "100") long betA, @Schema(description = "сумма ставки игрока на исход B рынка (1); 0 для этапов, отличных от рынка", example = "0") long betB, @Schema(description = "ревизия ставки на исход A; нужна для проверки конфликта при изменении ставки; 0, если ставки нет", example = "1") long betRevisionA, @Schema(description = "ревизия ставки на исход B; нужна для проверки конфликта при изменении ставки; 0, если ставки нет", example = "0") long betRevisionB, @Schema(description = "общий банк рынка (сумма ставок на оба исхода); null, если банк не показывается", example = "100") Long pool, @Schema(description = "разрешено ли изменение ставки рынка; false для прочих этапов", example = "true") boolean allowChange,
                        @Schema(description = "минимальная сумма ставки в игровых баллах", example = "10") int minBet, @Schema(description = "максимальная сумма ставки в игровых баллах", example = "500") int maxBet, @Schema(description = "таблица сессии, отсортированная по убыванию баланса") List<PlayerScore> scores, @Schema(description = "текущее время сервера для синхронизации клиентского отсчёта", example = "2026-12-21T12:00:00Z") Instant serverNow, @Schema(description = "свободный баланс игрока за вычетом зарезервированных ставок; null для ведущего", example = "850") Long availableBalance, @Schema(description = "изображение ответа викторины или лота аукциона; показывается только после раскрытия результата, иначе null") ImageRef image, @Schema(description = "бросок кубика динамического баланса за текущий раунд; заполняется только в фазе RESULT, иначе null") DynamicBalance.Draw leaderDraw, @Schema(description = "текстовое пояснение ответа для вопроса викторины; null для прочих этапов", example = "ANY") String answerRule, @Schema(description = "все правильные позиции ответа, отсортированные по возрастанию; пусты до раскрытия результата") List<Integer> correctOptions, @Schema(description = "все позиции выбранных игроком ответов; пусты, если ответ не выбран") List<Integer> chosenOptions, @Schema(description = "статистика распределения ставок по исходам рынка; null для не-рыночных этапов или когда банк не показывается") MarketStats marketStats, @Schema(description = "задан ли для рынка заранее определённый исход", example = "true") boolean presetOutcomeEnabled, @Schema(description = "настроено ли для рынка видео", example = "true") boolean marketVideoAvailable, @Schema(description = "запущено ли показ видео для текущего раунда", example = "true") boolean marketVideoStarted, @Schema(description = "идентификатор видео для ведущего во время показа; null для игроков и если показ не начат", example = "550e8400-e29b-41d4-a716-446655440000") UUID marketVideoId) {
    /** Сериализация всех ответов команд и опроса через типизированный HTTP-контракт. */
    @JsonValue
    public PlayViewResponse response() {
        return PlayViewResponse.from(this);
    }
}
