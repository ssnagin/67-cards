package com.cards.modules.games.model.play;

import com.cards.modules.games.engine.DynamicBalance;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Вложенный HTTP-снимок игры. Данные неактивных режимов отсутствуют: содержимое
 * раунда хранится только в соответствующем варианте {@link Stage}.
 *
 * @param status статус игровой сессии
 * @param scores текущий рейтинг
 * @param serverNow серверное время для клиентских таймеров
 * @param availableBalance доступный игроку баланс или null для ведущего
 * @param leaderDraw бросок лидера раскрытого результата
 * @param round активный раунд или null после завершения игры
 */
public record PlayViewResponse(
    String status, List<PlayerScore> scores, Instant serverNow, Long availableBalance,
    DynamicBalance.Draw leaderDraw, Round round
) {
    /**
     * Общие данные раунда и содержимое его конкретного режима.
     *
     * @param id идентификатор раунда
     * @param phase текущая фаза
     * @param type тип этапа
     * @param stageTitle название этапа
     * @param opensAt время открытия; для поля JEOPARDY отсутствует
     * @param deadline крайний срок; для кейса и поля JEOPARDY отсутствует
     * @param stage данные режима, не включая состояния его отдельного эндпоинта
     */
    public record Round(UUID id, String phase, String type, String stageTitle,
                        Instant opensAt, Instant deadline, Stage stage) {}

    /** Тип содержимого текущего этапа; поля другого режима в ответ не попадают. */
    public sealed interface Stage permits Quiz, Market, Simple {}

    /**
     * Вопрос викторины или «Своей игры».
     * Ответ и изображение раскрываются только в фазе RESULT; варианты JEOPARDY скрыты.
     */
    public record Quiz(Object question, List<Option> options, Integer correctOption,
                       Integer chosenOption, String answerRule, List<Integer> correctOptions,
                       List<Integer> chosenOptions, ImageRef image) implements Stage {}

    /**
     * Рынок прогнозов: статистика зависит от настройки показа банка,
     * ставки и ревизии принадлежат конкретному игроку, videoId доступен ведущему.
     */
    public record Market(Object question, List<Option> options, Integer correctOption,
                         long betA, long betB, long betRevisionA, long betRevisionB,
                         Long pool, boolean allowChange, int minBet, int maxBet,
                         MarketStats marketStats, boolean presetOutcomeEnabled,
                         boolean marketVideoAvailable, boolean marketVideoStarted,
                         UUID marketVideoId, ImageRef image) implements Stage {}

    /** В общем снимке кейса, рулетки и аукциона есть только изображение лота. */
    public record Simple(ImageRef image) implements Stage {}

    /**
     * Собирает HTTP-формат из уже отфильтрованного ролевого снимка.
     * Повторная загрузка данных и проверка прав здесь не выполняются:
     * данные берутся из той же транзакции, что и внутренний {@link View}.
     *
     * @param view ролевой снимок, подготовленный читателем
     * @return вложенное представление для сериализации
     */
    public static PlayViewResponse from(View view) {
        Round round = null;
        if (view.roundId() != null) {
            Stage stage = switch (view.type()) {
                case "QUIZ", "JEOPARDY" -> new Quiz(view.question(), view.options(),
                    view.correctOption(), view.chosenOption(), view.answerRule(),
                    view.correctOptions(), view.chosenOptions(), view.image());
                case "MARKET" -> new Market(view.question(), view.options(), view.correctOption(),
                    view.betA(), view.betB(), view.betRevisionA(), view.betRevisionB(),
                    view.pool(), view.allowChange(), view.minBet(), view.maxBet(),
                    view.marketStats(), view.presetOutcomeEnabled(), view.marketVideoAvailable(),
                    view.marketVideoStarted(), view.marketVideoId(), view.image());
                default -> new Simple(view.image());
            };
            round = new Round(view.roundId(), view.phase(), view.type(), view.stageTitle(),
                view.opensAt(), view.deadline(), stage);
        }
        return new PlayViewResponse(view.status(), view.scores(), view.serverNow(),
            view.availableBalance(), view.leaderDraw(), round);
    }
}
