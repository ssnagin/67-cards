package com.cards.modules.games.engine.modes;

import com.cards.modules.games.engine.DynamicBalance;
import com.cards.modules.games.engine.PlayService;
import com.cards.modules.games.engine.PlayViewReader;
import com.cards.modules.games.model.play.*;
import com.cards.modules.games.persistence.PlayRepository;
import com.cards.modules.games.persistence.PlayRepository.*;
import com.cards.modules.games.rules.EconomyRules;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import static com.cards.modules.games.engine.PlayService.conflict;

/**
 * Команды режима «Рынок прогнозов»: ставки игроков, закрытие рынка и раскрытие результата.
 * Класс инкапсулирует бизнес-логику рынка поверх транзакции сессии, которой управляет PlayService.
 * Жизненный цикл раунда: OPEN (приём ставок) → AWAIT_RESULT (закрытие) → RESULT (раскрытие).
 * Все команды ведущего проверяют оптимистическую версию раунда (ожидаемый roundId);
 * ставки идемпотентны и защищены оптимистической версией ставки (revision).
 */
public final class MarketMode {
    private final PlayService play;
    private final JdbcTemplate db;
    private final PlayRepository repository;
    private final PlayViewReader viewReader;
    /**
     * Сохраняет зависимости режима: сервис игры, JDBC-шаблон, репозиторий сессий
     * и читатель представлений для формирования итогового View.
     *
     * @param play сервис игры (транзакции, отложенный расчёт, баллы)
     * @param db JDBC-шаблон для прямых запросов к ставкам и настройкам рынка
     * @param repository доступ к сессиям, раундам и участникам
     * @param viewReader читатель представлений сессии
     */
    public MarketMode(PlayService play, JdbcTemplate db, PlayRepository repository, PlayViewReader viewReader) {
        this.play = play; this.db = db; this.repository = repository; this.viewReader = viewReader;
    }

    /**
     * Фиксирует исход рынка ведущим вручную. Проверяет ожидаемый roundId: если раунд
     * уже сменился, просто возвращает текущее представление. Идемпотентен в фазе RESULT
     * при совпадении сохранённого исхода. Требует фазу AWAIT_RESULT и отсутствие
     * заранее заданного исхода (preset).
     *
     * @param id идентификатор сессии
     * @param owner идентификатор ведущего
     * @param expected roundId раунда, который ведущий ожидал увидеть
     * @param outcome выбранный исход (0 или 1)
     * @return представление сессии после раскрытия результата
     * @throws IllegalStateException если раунд изменился, не является рынком или исход некорректен
     */
    public View resolve(UUID id, long owner, UUID expected, int outcome) {
        Session session = repository.hostLock(id, owner);
        if (!session.status().equals("RUNNING")) throw conflict("Игра не идёт");
        if (outcome != 0 && outcome != 1) throw conflict("Выберите один из исходов");
        play.settleDue(id);
        Round round = repository.current(id);
        if (round == null || !round.id().equals(expected)) return viewReader.view(id, null);
        if (round.phase().equals("RESULT")) {
            if (!Objects.equals(round.result(), outcome)) throw conflict("Результат уже зафиксирован");
            return viewReader.view(id, null);
        }
        if (!round.phase().equals("AWAIT_RESULT")) throw conflict("Дождитесь закрытия ставок");
        if (!repository.stageType(round).equals("MARKET")) throw conflict("Сейчас не рынок прогнозов");
        Integer preset = db.queryForObject("SELECT preset_outcome FROM event_version_market_settings WHERE stage_id=?", Integer.class, round.stageId());
        if (preset != null) throw conflict("Исход задан заранее: используйте раскрытие результата");
        return settleMarket(id, round, outcome);
    }

    /**
     * Раскрывает результат рынка с заранее заданным исходом (preset_outcome).
     * Требует фазу AWAIT_RESULT; при наличии видео сначала должен быть запущен показ
     * ({@link #startMarketVideo}). Идемпотентен: повторный вызов в фазе RESULT
     * возвращает текущее представление.
     *
     * @param id идентификатор сессии
     * @param owner идентификатор ведущего
     * @param expected roundId раунда, который ведущий ожидал увидеть
     * @return представление сессии после раскрытия результата
     * @throws IllegalStateException если раунд изменился, исход не задан или видео ещё не запущено
     */
    public View revealPresetMarket(UUID id, long owner, UUID expected) {
        Session session = repository.hostLock(id, owner);
        if (!session.status().equals("RUNNING")) throw conflict("Игра не идёт");
        play.settleDue(id);
        Round round = repository.current(id);
        if (round == null || !round.id().equals(expected) || !repository.stageType(round).equals("MARKET")) throw conflict("Раунд изменился");
        Integer outcome = db.queryForObject("SELECT preset_outcome FROM event_version_market_settings WHERE stage_id=?", Integer.class, round.stageId());
        if (outcome == null) throw conflict("Исход заранее не задан");
        if (round.phase().equals("RESULT")) return viewReader.view(id, null);
        if (!round.phase().equals("AWAIT_RESULT")) throw conflict("Дождитесь закрытия ставок");
        Boolean hasVideo = db.queryForObject("SELECT video_id IS NOT NULL FROM event_version_market_settings WHERE stage_id=?", Boolean.class, round.stageId());
        if (Boolean.TRUE.equals(hasVideo)) throw conflict("Запустите видео или подтвердите раскрытие без него");
        return settleMarket(id, round, outcome);
    }

    /**
     * Запускает показ видео для рынка с предзаданным исходом: создаёт запись раскрытия
     * (идемпотентно, ON CONFLICT DO NOTHING). Требует фазу AWAIT_RESULT, наличия видео
     * и заданного исхода. Повторный вызов в фазе RESULT возвращает текущее представление.
     *
     * @param id идентификатор сессии
     * @param owner идентификатор ведущего
     * @param expected roundId раунда, который ведущий ожидал увидеть
     * @return представление сессии с начавшимся показом
     * @throws IllegalStateException если раунд изменился или видео/исход отсутствуют
     */
    public View startMarketVideo(UUID id, long owner, UUID expected) {
        if (!"RUNNING".equals(repository.hostLock(id, owner).status())) throw conflict("Игра не идёт");
        play.settleDue(id);
        Round round = repository.current(id);
        if (round == null || !round.id().equals(expected) || !repository.stageType(round).equals("MARKET")) throw conflict("Раунд изменился");
        if (round.phase().equals("RESULT")) return viewReader.view(id, null);
        if (!round.phase().equals("AWAIT_RESULT")) throw conflict("Дождитесь закрытия ставок");
        Boolean available = db.queryForObject("SELECT video_id IS NOT NULL AND preset_outcome IS NOT NULL FROM event_version_market_settings WHERE stage_id=?", Boolean.class, round.stageId());
        if (!Boolean.TRUE.equals(available)) throw conflict("Видео или заданный исход отсутствует");
        db.update("INSERT INTO game_market_reveals(round_id) VALUES (?) ON CONFLICT DO NOTHING", round.id());
        return viewReader.view(id, null);
    }

    /**
     * Завершает показ видео и раскрывает предзаданный исход. Без флага skip проверяет,
     * что длительность видео уже прошла (с допуском в одну секунду). Требует фазу
     * AWAIT_RESULT; идемпотентен в фазе RESULT.
     *
     * @param id идентификатор сессии
     * @param owner идентификатор ведущего
     * @param expected roundId раунда, который ведущий ожидал увидеть
     * @param skip пропустить проверку завершённости видео
     * @return представление сессии после раскрытия результата
     * @throws IllegalStateException если раунд изменился, видео не завершено или исход не задан
     */
    public View finishMarketVideo(UUID id, long owner, UUID expected, boolean skip) {
        if (!"RUNNING".equals(repository.hostLock(id, owner).status())) throw conflict("Игра не идёт");
        Round round = repository.current(id);
        if (round == null || !round.id().equals(expected) || !repository.stageType(round).equals("MARKET")) throw conflict("Раунд изменился");
        if (round.phase().equals("RESULT")) return viewReader.view(id, null);
        if (!round.phase().equals("AWAIT_RESULT")) throw conflict("Дождитесь закрытия ставок");
        Integer outcome = db.queryForObject("SELECT preset_outcome FROM event_version_market_settings WHERE stage_id=?", Integer.class, round.stageId());
        Boolean hasVideo = db.queryForObject("SELECT video_id IS NOT NULL FROM event_version_market_settings WHERE stage_id=?", Boolean.class, round.stageId());
        if (outcome == null || !Boolean.TRUE.equals(hasVideo)) throw conflict("Видео или заданный исход отсутствует");
        if (!skip) {
            Boolean elapsed = db.query("SELECT clock_timestamp() >= r.started_at + a.duration_ms * interval '1 millisecond' - interval '1 second' FROM game_market_reveals r JOIN event_version_market_settings s ON s.stage_id=? JOIN market_video_assets a ON a.id=s.video_id WHERE r.round_id=?", (rs, row) -> rs.getBoolean(1), round.stageId(), round.id()).stream().findFirst().orElse(false);
            if (!Boolean.TRUE.equals(elapsed)) throw conflict("Видео ещё не завершено");
        }
        return settleMarket(id, round, outcome);
    }

    /**
     * Возвращает видео для показа ведущему, если рынок в фазе AWAIT_RESULT,
     * видео привязано к этапу и это последний раунд сессии.
     *
     * @param id идентификатор сессии
     * @param owner идентификатор ведущего
     * @param video идентификатор видео
     * @return привязка события и видео для показа
     * @throws com.cards.commons.web.NotFoundException если видео недоступно
     */
    public MarketVideo marketVideo(UUID id, long owner, UUID video) {
        Session session = repository.hostSession(id, owner);
        if (!session.status().equals("RUNNING")) throw conflict("Игра не идёт");
        return db.query("SELECT s.event_id, m.video_id FROM game_sessions s JOIN game_rounds r ON r.session_id=s.id JOIN event_version_market_settings m ON m.stage_id=r.stage_id JOIN game_market_reveals v ON v.round_id=r.id WHERE s.id=? AND r.phase='AWAIT_RESULT' AND m.video_id=? AND NOT EXISTS (SELECT 1 FROM game_rounds n WHERE n.session_id=s.id AND n.sequence_no>r.sequence_no)", (rs, row) -> new MarketVideo(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class)), id, video).stream().findFirst().orElseThrow(() -> new com.cards.commons.web.NotFoundException("Видео недоступно"));
    }

    /**
     * Выполняет расчёт рынка: собирает ставки, вычисляет изменения балансов по правилам
     * EconomyRules (включая случаи «без победителей» и «без ставок»), начисляет баллы
     * через DynamicBalance и переводит раунд в RESULT с фиксацией исхода.
     *
     * @param id идентификатор сессии
     * @param round раунд рынка в фазе AWAIT_RESULT
     * @param outcome победивший исход (0 или 1)
     * @return представление сессии после раскрытия результата
     */
    private View settleMarket(UUID id, Round round, int outcome) {
        Market market = repository.market(round.stageId());
        List<EconomyRules.Bet> bets = db.query("SELECT player_id, outcome, amount FROM game_market_bets WHERE round_id=? AND amount > 0", (rs, row) -> new EconomyRules.Bet(rs.getObject(1, UUID.class), rs.getInt(2), rs.getLong(3)), round.id());
        Map<UUID, Long> changes = EconomyRules.market(repository.playerIds(id), bets, outcome, market.noWinners(), market.noWinnersAmount(), market.noBets(), market.noBetsAmount());
        repository.marketScores(id, round.id(), changes);
        new DynamicBalance(db).draw(id, round.id());
        db.update("UPDATE game_rounds SET phase='RESULT', result=?, result_at=clock_timestamp() WHERE id=?", outcome, round.id());
        return viewReader.view(id, null);
    }

    /**
     * Ставка игрока на исход рынка. Принимается только в фазе OPEN до дедлайна.
     * Идемпотентна: повторная ставка с той же суммой — no-op. Изменение суммы защищено
     * оптимистической версией ставки (expectedRevision против сохранённой revision)
     * и настройкой change(); сумма ограничена доступным балансом за вычетом
     * ставок на другой исход. Блокировка сессии обязательна для согласованности.
     *
     * @param id идентификатор сессии
     * @param token токен игрока
     * @param expected roundId раунда, который игрок ожидал увидеть
     * @param outcome исход ставки (0 или 1)
     * @param amount сумма ставки (0 — отмена)
     * @param expectedRevision ожидаемая версия ставки игрока
     * @return представление сессии с актуальной ставкой игрока
     * @throws IllegalStateException если приём ставок закрыт, сумма некорректна или ставка изменилась
     */
    public View bet(UUID id, String token, UUID expected, int outcome, long amount, long expectedRevision) {
        repository.lockRunning(id);
        UUID player = repository.player(id, token);
        play.settleDue(id);
        Round round = repository.current(id);
        if (round == null || !round.id().equals(expected) || round.questionId() != null || !repository.stageType(round).equals("MARKET")) throw conflict("Приём ставок закрыт");
        if (outcome < 0 || outcome > 1 || amount < 0 || expectedRevision < 0) throw conflict("Некорректная ставка");
        Market config = repository.market(round.stageId());
        long[] existing = db.query("SELECT amount, revision FROM game_market_bets WHERE round_id=? AND player_id=? AND outcome=?", (rs, row) -> new long[] {rs.getLong(1), rs.getLong(2)}, round.id(), player, outcome).stream().findFirst().orElse(new long[] {0, 0});
        long previous = existing[0];
        if (previous == amount) return viewReader.view(id, player);
        if (existing[1] != expectedRevision) throw conflict("Ставка изменилась. Проверьте сумму и повторите");
        if (!round.phase().equals("OPEN") || !repository.dbNow().isBefore(round.deadline())) throw conflict("Приём ставок закрыт");
        if (existing[1] != 0 && !config.change()) throw conflict("Изменение ставки отключено");
        // Верхняя граница ставки — доступный баланс игрока (проверяется ниже), а не фиксированный лимит.
        if (amount > 0 && amount < config.min()) throw conflict("Ставка меньше минимальной");
        long other = db.queryForObject("SELECT coalesce(sum(amount),0) FROM game_market_bets WHERE round_id=? AND player_id=? AND outcome<>?", Long.class, round.id(), player, outcome);
        if (amount > repository.balance(id, player) - other) throw conflict("Недостаточно баллов для ставки");
        db.update("INSERT INTO game_market_bets (round_id,player_id,outcome,amount,revision) VALUES (?, ?, ?, ?, 1) ON CONFLICT (round_id, player_id, outcome) DO UPDATE SET amount=excluded.amount, revision=game_market_bets.revision+1", round.id(), player, outcome, amount);
        return viewReader.view(id, player);
    }

}
