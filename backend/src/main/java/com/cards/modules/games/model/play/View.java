package com.cards.modules.games.model.play;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import com.cards.modules.games.engine.DynamicBalance;

/**
 * Ролевой снимок текущего состояния игровой сессии: единый ответ команд игры и опроса состояния.
 * Собирается {@code PlayViewReader} из снимка текущей транзакции и зависит от роли
 * (ведущий, игрок или гость без токена). Содержит только поля актуального раунда и типа этапа;
 * поля других режимов пусты либо равны {@code null}.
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
public record View(String status, UUID roundId, String phase, String type, String stageTitle,
                       Object question, List<Option> options, Instant opensAt, Instant deadline, Integer correctOption,
                       Integer chosenOption, long betA, long betB, long betRevisionA, long betRevisionB, Long pool, boolean allowChange,
                       int minBet, int maxBet, List<PlayerScore> scores, Instant serverNow, Long availableBalance, ImageRef image, DynamicBalance.Draw leaderDraw, String answerRule, List<Integer> correctOptions, List<Integer> chosenOptions, MarketStats marketStats, boolean presetOutcomeEnabled, boolean marketVideoAvailable, boolean marketVideoStarted, UUID marketVideoId) {}
