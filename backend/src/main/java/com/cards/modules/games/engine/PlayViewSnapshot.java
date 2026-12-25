package com.cards.modules.games.engine;

import com.cards.modules.games.model.play.ImageRef;
import com.cards.modules.games.model.play.MarketStats;
import com.cards.modules.games.model.play.Option;
import com.cards.modules.games.model.play.PlayerScore;
import com.cards.modules.games.model.play.View;
import com.cards.modules.games.persistence.PlayRepository.Item;
import com.cards.modules.games.persistence.PlayRepository.Round;
import com.cards.modules.games.persistence.PlayRepository.Session;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Внутренний адаптер к плоскому API: общие данные и поля выбранного режима
 * собираются отдельно, единственный позиционный конструктор остаётся здесь.
 * Экземпляр создаётся заново для каждого снимка и не разделяется между запросами.
 */
final class PlayViewSnapshot {
    /**
     * Общие данные, прочитанные в транзакции вызывающего кода.
     *
     * @param session текущая сессия
     * @param round текущий раунд или null
     * @param scores таблица баллов
     * @param leaderDraw бросок лидера для раскрытого результата или null
     */
    record Context(Session session, Round round, List<PlayerScore> scores, DynamicBalance.Draw leaderDraw) {}

    private final Context context;
    private final Item stage;
    Object question;
    List<Option> options = List.of();
    Instant opensAt;
    Instant deadline;
    Integer correctOption;
    Integer chosenOption;
    long betA;
    long betB;
    long betRevisionA;
    long betRevisionB;
    Long pool;
    boolean allowChange;
    int minBet;
    int maxBet;
    ImageRef image;
    String answerRule;
    List<Integer> correctOptions = List.of();
    List<Integer> chosenOptions = List.of();
    MarketStats marketStats;
    boolean presetOutcomeEnabled;
    boolean marketVideoAvailable;
    boolean marketVideoStarted;
    UUID marketVideoId;

    private PlayViewSnapshot(Context context, Item stage) {
        this.context = context;
        this.stage = stage;
    }

    /**
     * Создаёт снимок без данных раунда для завершённой сессии или до начала игры.
     *
     * @param context общие данные сессии
     * @return новый снимок с пустыми полями раунда
     */
    static PlayViewSnapshot withoutRound(Context context) {
        return new PlayViewSnapshot(context, null);
    }

    /**
     * Создаёт снимок текущего раунда с его временем открытия и дедлайном.
     *
     * @param context общие данные с непустым текущим раундом
     * @param stage активный этап раунда
     * @return новый снимок, готовый к заполнению полей режима
     */
    static PlayViewSnapshot forRound(Context context, Item stage) {
        var snapshot = new PlayViewSnapshot(context, stage);
        snapshot.opensAt = context.round().opened();
        snapshot.deadline = context.round().deadline();
        return snapshot;
    }

    /**
     * Преобразует собранный снимок в существующий плоский контракт API.
     *
     * @param serverNow серверное время, полученное в текущей транзакции
     * @param availableBalance доступный баланс игрока или null для ведущего
     * @return неизменяемый ответ игры
     */
    View toView(Instant serverNow, Long availableBalance) {
        var round = stage == null ? null : context.round();
        return new View(
            context.session().status(), round == null ? null : round.id(),
            round == null ? null : round.phase(), stage == null ? null : stage.type(),
            stage == null ? null : stage.title(), question, options, opensAt, deadline,
            correctOption, chosenOption, betA, betB, betRevisionA, betRevisionB, pool,
            allowChange, minBet, maxBet, context.scores(), serverNow, availableBalance,
            image, context.leaderDraw(), answerRule, correctOptions, chosenOptions, marketStats,
            presetOutcomeEnabled, marketVideoAvailable, marketVideoStarted, marketVideoId
        );
    }
}
