package com.cards.modules.games.engine;

import com.cards.modules.games.engine.modes.*;
import com.cards.modules.games.model.play.*;

import com.cards.modules.games.persistence.PlayRepository;
import com.cards.modules.games.persistence.RankingSnapshotRepository;

import com.cards.modules.games.cache.PublishedQuestionCache;

import java.sql.Timestamp;
import com.cards.modules.games.persistence.PlayRepository.Session;
import com.cards.modules.games.persistence.PlayRepository.Round;
import com.cards.modules.games.persistence.PlayRepository.Item;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Supplier;
import jakarta.persistence.EntityManager;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.ObjectMapper;

/**
 * Транзакционная точка входа для всех команд игры: захватывает блокировку строки сессии
 * и координирует режимы раундов (рулетка, кейс, аукцион, jeopardy, рынок, викторина)
 * через соответствующие стратегии. Команды выполняются под блокировкой сессии,
 * обычные чтения — по снимку без неё.
 */
@Service
public class PlayService {
    private final JdbcTemplate db;
    private final PlayRepository repository;
    private final RankingSnapshotRepository rankingSnapshots;
    private final ObjectMapper json;
    private final TransactionTemplate readTx;
    private final TransactionTemplate writeTx;
    private final PlayViewReader viewReader;
    private final JeopardyViewReader jeopardyViewReader;
    private final RouletteMode rouletteMode;
    private final CaseMode caseMode;
    private final AuctionMode auctionMode;
    private final JeopardyMode jeopardyMode;
    private final MarketMode marketMode;
    private final QuizMode quizMode;

    /**
     * Внедряет кэш опубликованных вопросов в ридер представлений после создания бина.
     *
     * @param questionCache кэш опубликованных вопросов
     */
    @org.springframework.beans.factory.annotation.Autowired
    void setQuestionCache(PublishedQuestionCache questionCache) {
        this.viewReader.setQuestionCache(questionCache);
    }
    /**
     * Создаёт сервис, репозитории и ридеры представлений, инициализирует все режимы игры
     * и настраивает шаблоны транзакций: чтение — REPEATABLE READ только для чтения,
     * запись — под блокировкой сессии через тот же менеджер транзакций JPA.
     *
     * @param db               шаблон JDBC для прямых запросов и блокировок
     * @param json             маппер JSON для сериализации представлений
     * @param transactionManager менеджер транзакций JPA
     * @param entityManager   менеджер сущностей JPA для репозитория рейтингов
     */
    public PlayService(JdbcTemplate db, ObjectMapper json, PlatformTransactionManager transactionManager, EntityManager entityManager) {
        this.db = db;
        this.repository = new PlayRepository(db, entityManager);
        this.rankingSnapshots = new RankingSnapshotRepository(entityManager);
        this.viewReader = new PlayViewReader(db, json, repository);
        this.jeopardyViewReader = new JeopardyViewReader(db, json, repository);
        this.rouletteMode = new RouletteMode(this, db, repository);
        this.caseMode = new CaseMode(this, db, repository, rankingSnapshots);
        this.auctionMode = new AuctionMode(this, db, repository);
        this.jeopardyMode = new JeopardyMode(this, db, repository, rankingSnapshots, viewReader, jeopardyViewReader);
        this.marketMode = new MarketMode(this, db, repository, viewReader);
        this.quizMode = new QuizMode(this, db, repository, viewReader);
        this.json = json;
        // Use the same JPA transaction manager as @Transactional, including for JDBC operations.
        readTx = new TransactionTemplate(transactionManager);
        readTx.setReadOnly(true);
        readTx.setIsolationLevel(TransactionDefinition.ISOLATION_REPEATABLE_READ);
        writeTx = new TransactionTemplate(transactionManager);
    }

    /**
     * Выполняет запрос только для чтения в изоляции REPEATABLE READ и не ждёт блокировку комнаты,
     * кроме случаев, когда дедлайны действительно нужно обработать.
     *
     * @param action действие чтения
     * @return результат действия
     * @param <T> тип результата операции
     */
    public <T> T inRead(Supplier<T> action) {
        return readTx.execute(status -> action.get());
    }

    /**
     * Захватывает блокировку сессии и обрабатывает наступившие дедлайны, если игра ещё идёт.
     *
     * @param session идентификатор сессии
     */
    public void settleLocked(UUID session) {
        Runnable settle = () -> {
            Session locked = repository.lock(session);
            if (locked.status().equals("RUNNING")) settleDue(session);
        };
        writeTx.executeWithoutResult(status -> settle.run());
    }

    /**
     * Запускает игру под блокировкой хоста: проверяет статус лобби и срок его действия,
     * начисляет стартовый баланс всем активным игрокам и открывает первый раунд.
     * Повторный вызов при RUNNING или FINISHED идемпотентно возвращает текущее представление.
     *
     * @param id    идентификатор сессии
     * @param owner идентификатор владельца (хоста)
     * @return актуальное представление игры
     */
    @Transactional
    public View start(UUID id, long owner) {
        Session session = repository.hostLock(id, owner);
        if (session.status().equals("RUNNING") || session.status().equals("FINISHED")) return viewReader.view(id, null);
        if (!session.status().equals("LOBBY") || !repository.dbNow().isBefore(session.expires())) throw conflict("Лобби недоступно для запуска");
        var players = repository.activePlayerIds(id);
        if (players.isEmpty()) throw conflict("Для начала игры нужен хотя бы один игрок");
        int initial = db.queryForObject("SELECT initial_balance FROM event_version_game_settings WHERE version_id=?", Integer.class, session.version());
        // Credit the exact player snapshot selected under the session lock in one statement.
        var placeholders = String.join(",", java.util.Collections.nCopies(players.size(), "?"));
        var args = new java.util.ArrayList<Object>();
        args.add(id);
        args.add(initial);
        args.add(id);
        args.addAll(players);
        db.update("""
            INSERT INTO game_score_entries (session_id, player_id, kind, amount)
            SELECT ?, p.id, 'INITIAL', ? FROM session_players p
            WHERE p.session_id=? AND p.id IN (%s) ORDER BY p.seat
            ON CONFLICT DO NOTHING
            """.formatted(placeholders), args.toArray());
        db.update("UPDATE game_sessions SET status='RUNNING' WHERE id=?", id);
        openNext(id, session.version(), null);
        return viewReader.view(id, null);
    }

    /**
     * Ручная корректировка баланса игрока хостом. Изменения сериализуются со ставками
     * и записываются ровно один раз на команду клиента: повторный commandId с теми же данными
     * идемпотентно возвращает представление, при других — ошибка. Баланс нельзя уменьшить
     * ниже суммы действующих резервов (ставок).
     *
     * @param id        идентификатор сессии
     * @param owner     идентификатор хоста
     * @param commandId идентификатор команды для идемпотентности
     * @param playerId  игрок, у которого корректируется баланс
     * @param amount    ненулевая сумма корректировки в пределах ±1 млрд
     * @param reason    причина до 500 символов
     * @return актуальное представление игры
     */
    @Transactional
    public View adjust(UUID id, long owner, UUID commandId, UUID playerId, long amount, String reason) {
        Session session = repository.hostLock(id, owner);
        String clean = reason == null ? "" : reason.strip();
        if (amount == 0 || amount < -1_000_000_000L || amount > 1_000_000_000L || clean.isEmpty() || clean.length() > 500) throw conflict("Укажите ненулевую сумму и причину до 500 символов");
        var previous = db.query("SELECT session_id, player_id, author_id, amount, reason FROM game_manual_adjustments WHERE id=?",
            (rs, row) -> new Object[] {rs.getObject(1, UUID.class), rs.getObject(2, UUID.class), rs.getLong(3), rs.getLong(4), rs.getString(5)}, commandId).stream().findFirst();
        if (previous.isPresent()) {
            Object[] saved = previous.get();
            if (!saved[0].equals(id) || !saved[1].equals(playerId) || !saved[2].equals(owner) || !saved[3].equals(amount) || !saved[4].equals(clean)) throw conflict("Идентификатор действия уже использован");
            return viewReader.view(id, null);
        }
        if (!session.status().equals("RUNNING")) throw conflict("Корректировать баллы можно только во время игры");
        if (!repository.playerIds(id).contains(playerId)) throw conflict("Игрок не найден в этой сессии");
        Round round = repository.current(id);
        long reserved = reserved(id, playerId, round);
        long updated;
        try { updated = Math.addExact(repository.balance(id, playerId), amount); }
        catch (ArithmeticException ex) { throw conflict("Сумма превышает допустимый баланс"); }
        if (reserved > 0 && updated < reserved) throw conflict("Нельзя уменьшить баланс ниже суммы действующих ставок");
        if (round != null && !round.phase().equals("RESULT") && repository.stageType(round).equals("ROULETTE")) {
            java.math.BigDecimal possible = db.queryForObject("SELECT coalesce(sum(b.amount * m.multiplier),0) FROM game_roulette_bets b JOIN event_version_roulette_multipliers m ON m.stage_id=? AND m.kind=b.kind WHERE b.round_id=? AND b.player_id=?", java.math.BigDecimal.class, round.stageId(), round.id(), playerId);
            if (possible.add(java.math.BigDecimal.valueOf(updated)).compareTo(java.math.BigDecimal.valueOf(Long.MAX_VALUE)) > 0) throw conflict("Возможная выплата превышает допустимый баланс");
        }
        db.update("INSERT INTO game_manual_adjustments(id, session_id, player_id, author_id, amount, reason) VALUES (?, ?, ?, ?, ?, ?)", commandId, id, playerId, owner, amount, clean);
        db.update("INSERT INTO game_score_entries(session_id, player_id, round_id, kind, amount) VALUES (?, ?, ?, 'MANUAL', ?)", id, playerId, round == null ? null : round.id(), amount);
        return viewReader.view(id, null);
    }

    /**
     * Возвращает журнал ручных корректировок баланса по сессии в хронологическом порядке.
     *
     * @param id    идентификатор сессии
     * @param owner идентификатор хоста
     * @return список корректировок
     */
    @Transactional
    public List<Adjustment> adjustments(UUID id, long owner) {
        repository.hostLock(id, owner);
        return db.query("SELECT a.id, a.player_id, p.name, a.author_id, a.amount, a.reason, a.created_at FROM game_manual_adjustments a JOIN session_players p ON p.id=a.player_id WHERE a.session_id=? ORDER BY a.created_at, a.id",
            (rs, row) -> { UUID playerId = rs.getObject(2, UUID.class); return new Adjustment(rs.getObject(1, UUID.class), playerId, rs.getString(3), AvatarRegistry.get(playerId), rs.getLong(4), rs.getLong(5), rs.getString(6), rs.getTimestamp(7).toInstant()); }, id);
    }

    /**
     * Возвращает представление игры для хоста; при наступивших дедлайнах сначала обрабатывает их.
     *
     * @param id    идентификатор сессии
     * @param owner идентификатор хоста
     * @return представление игры
     */
    public View hostView(UUID id, long owner) {
        Session session = repository.hostSession(id, owner);
        if (session.status().equals("RUNNING") && repository.needsSettlement(id)) settleLocked(id);
        return inRead(() -> viewReader.view(id, null));
    }

    /**
     * Делегат перегрузки: настраивает автопереход без отдельной задержки перехода.
     *
     * @param id      идентификатор сессии
     * @param owner   идентификатор хоста
     * @param seconds задержка автоперехода в секундах
     * @param update  флаг обновления настройки
     * @return текущие параметры автоперехода
     */
    @Transactional
    public AutoAdvance autoAdvance(UUID id, long owner, Integer seconds, boolean update) {
        return autoAdvance(id, owner, seconds, null, update);
    }

    /**
     * Настраивает автопереход между раундами под блокировкой хоста: валидирует задержки
     * (3–120 секунд) и сохраняет их; при включении даёт хосту полный интервал на прерывание перехода.
     *
     * @param id      идентификатор сессии
     * @param owner   идентификатор хоста
     * @param seconds задержка автоперехода в секундах
     * @param delay   задержка перехода
     * @param update  флаг сохранения настроек
     * @return текущие параметры автоперехода
     */
    @Transactional
    public AutoAdvance autoAdvance(UUID id, long owner, Integer seconds, Integer delay, boolean update) {
        Session session = repository.hostLock(id, owner);
        if (update) {
            if (session.status().equals("CLOSED") || session.status().equals("FINISHED") || session.status().equals("EXPIRED")) throw conflict("Сессия уже завершена");
            if (seconds != null && (seconds < 3 || seconds > 120)) throw conflict("Выберите задержку от 3 до 120 секунд");
            if (delay != null && (delay < 3 || delay > 120)) throw conflict("Выберите задержку от 3 до 120 секунд");
            if (seconds != null && delay != null && !seconds.equals(delay)) throw conflict("Задержка перехода не совпадает с настройкой");
            db.update("UPDATE game_sessions SET auto_advance_seconds=?, auto_advance_delay=coalesce(?, ?, auto_advance_delay) WHERE id=?", seconds, delay, seconds, id);
            // Turning automatic advance on grants the host a full interval to interrupt it.
            if (seconds != null) db.update("UPDATE game_rounds SET result_at=clock_timestamp() WHERE id=(SELECT id FROM game_rounds WHERE session_id=? ORDER BY sequence_no DESC LIMIT 1) AND phase='RESULT'", id);
        }
        return db.queryForObject("SELECT auto_advance_seconds, auto_advance_delay FROM game_sessions WHERE id=?", (rs, row) -> new AutoAdvance(rs.getObject(1, Integer.class), rs.getInt(2)), id);
    }

    /**
     * Возвращает представление игры для игрока по токену; закрытые и истёкшие сессии дают GONE,
     * при наступивших дедлайнах сначала выполняется их обработка.
     *
     * @param id    идентификатор сессии
     * @param token токен игрока
     * @return представление игры
     */
    public View guestView(UUID id, String token) {
        Session session = repository.session(id, false);
        UUID player = repository.player(id, token);
        if (session.status().equals("CLOSED") || session.status().equals("EXPIRED")) throw new LobbyException(HttpStatus.GONE, "Игра закрыта");
        if (session.status().equals("RUNNING") && repository.needsSettlement(id)) settleLocked(id);
        return inRead(() -> viewReader.view(id, player));
    }

    /**
     * Возвращает текущее изображение раунда для хоста с проверкой доступности.
     *
     * @param id      идентификатор сессии
     * @param owner   идентификатор хоста
     * @param imageId ожидаемый идентификатор изображения
     * @return ссылка на изображение
     */
    public ImageRef hostImage(UUID id, long owner, UUID imageId) {
        Session session = repository.hostSession(id, owner);
        if (session.status().equals("RUNNING") && repository.needsSettlement(id)) settleLocked(id);
        return inRead(() -> requireImage(id, imageId));
    }

    /**
     * Возвращает текущее изображение раунда для игрока по токену с проверкой доступности.
     *
     * @param id      идентификатор сессии
     * @param token   токен игрока
     * @param imageId ожидаемый идентификатор изображения
     * @return ссылка на изображение
     */
    public ImageRef guestImage(UUID id, String token, UUID imageId) {
        Session session = repository.session(id, false);
        repository.player(id, token);
        if (session.status().equals("CLOSED") || session.status().equals("EXPIRED")) throw new LobbyException(HttpStatus.GONE, "Игра закрыта");
        if (session.status().equals("RUNNING") && repository.needsSettlement(id)) settleLocked(id);
        return inRead(() -> requireImage(id, imageId));
    }

    /**
     * Проверяет, что запрошенное изображение совпадает с текущим доступным для раунда, иначе 404.
     *
     * @param sessionId идентификатор сессии
     * @param imageId   идентификатор изображения
     * @return ссылка на изображение
     */
    private ImageRef requireImage(UUID sessionId, UUID imageId) {
        ImageRef available = currentImage(sessionId);
        if (available == null || !available.id().equals(imageId)) throw new com.cards.commons.web.NotFoundException("Изображение недоступно");
        return available;
    }

    /**
     * Определяет изображение, доступное игрокам прямо сейчас, повторяя правила видимости
     * viewReader.view(), без загрузки балансов, вопросов и данных доски.
     *
     * @param sessionId идентификатор сессии
     * @return ссылка на изображение или null, если изображение недоступно
     */
    private ImageRef currentImage(UUID sessionId) {
        Session session = repository.session(sessionId, false);
        if (session.status().equals("FINISHED") || session.status().equals("CLOSED") || session.status().equals("EXPIRED")) return null;
        Round round = repository.current(sessionId);
        if (round == null) return null;
        String type = repository.stageType(round);
        if (type.equals("JEOPARDY") && round.phase().equals("BOARD")) return null;
        if (type.equals("AUCTION")) {
            return db.query("""
                SELECT l.image_id, s.event_id FROM game_rounds r
                JOIN game_auction_rounds ar ON ar.round_id=r.id
                JOIN event_version_auction_lots l ON l.stage_id=ar.stage_id AND l.id=ar.lot_id
                JOIN game_sessions s ON s.id=r.session_id
                WHERE r.id=? AND l.image_id IS NOT NULL
                """, (rs, row) -> new ImageRef("events/" + rs.getObject(2, UUID.class), rs.getObject(1, UUID.class)), round.id()).stream().findFirst().orElse(null);
        }
        if (round.phase().equals("PREPARING")) return null;
        if (round.questionId() != null) {
            if (!round.phase().equals("RESULT")) return null;
            return db.query("SELECT image_id, source_deck_id FROM event_version_questions WHERE id=? AND image_id IS NOT NULL AND source_deck_id IS NOT NULL",
                (rs, row) -> new ImageRef("decks/" + rs.getString(2), rs.getObject(1, UUID.class)), round.questionId()).stream().findFirst().orElse(null);
        }
        return db.query("SELECT m.image_id, s.event_id FROM event_version_market_settings m JOIN game_sessions s ON s.id=? WHERE m.stage_id=? AND m.image_id IS NOT NULL",
            (rs, row) -> new ImageRef("events/" + rs.getObject(2, UUID.class), rs.getObject(1, UUID.class)), sessionId, round.stageId()).stream().findFirst().orElse(null);
    }

    /**
     * Переход к следующему раунду хостом. Идемпотентен по expected: если раунд уже совпал
     * с ожидаемым или игра завершена, возвращается текущее представление без двойного продвижения.
     *
     * @param id       идентификатор сессии
     * @param owner    идентификатор хоста
     * @param expected идентификатор раунда, после которого выполняется переход
     * @return представление игры
     */
    @Transactional
    public View next(UUID id, long owner, UUID expected) {
        Session session = repository.hostLock(id, owner);
        if (!session.status().equals("RUNNING") && !session.status().equals("FINISHED")) throw conflict("Игра не идёт");
        settleDue(id);
        Round round = repository.current(id);
        // A replay of an already accepted command returns the current state without advancing twice.
        if (round == null || !round.id().equals(expected) || session.status().equals("FINISHED")) return viewReader.view(id, null);
        if (!round.phase().equals("RESULT")) throw conflict("Сначала завершите текущий раунд");
        openNext(id, session.version(), round);
        return viewReader.view(id, null);
    }

    /**
     * Делегирует MarketMode: разрешение исхода рыночного раунда.
     *
     * @param id идентификатор игровой сессии
     * @param owner идентификатор владельца (ведущего)
     * @param round идентификатор раунда
     * @param outcome выбранный исход (0 или 1)
     * @return обновлённое состояние игры
     */
    @Transactional
    public View resolve(UUID id, long owner, UUID round, int outcome) { return marketMode.resolve(id, owner, round, outcome); }
    /**
     * Делегирует MarketMode: показ предустановленного рынка.
     *
     * @param id идентификатор игровой сессии
     * @param owner идентификатор владельца (ведущего)
     * @param round идентификатор раунда
     * @return обновлённое состояние игры
     */
    @Transactional
    public View revealPresetMarket(UUID id, long owner, UUID round) { return marketMode.revealPresetMarket(id, owner, round); }
    /**
     * Делегирует MarketMode: запуск видео рынка.
     *
     * @param id идентификатор игровой сессии
     * @param owner идентификатор владельца (ведущего)
     * @param round идентификатор раунда
     * @return обновлённое состояние игры
     */
    @Transactional
    public View startMarketVideo(UUID id, long owner, UUID round) { return marketMode.startMarketVideo(id, owner, round); }
    /**
     * Делегирует MarketMode: завершение видео рынка (с возможностью пропуска).
     *
     * @param id идентификатор игровой сессии
     * @param owner идентификатор владельца (ведущего)
     * @param round идентификатор раунда
     * @param skip пропустить ли показ видео
     * @return обновлённое состояние игры
     */
    @Transactional
    public View finishMarketVideo(UUID id, long owner, UUID round, boolean skip) { return marketMode.finishMarketVideo(id, owner, round, skip); }
    /**
     * Делегирует MarketMode: состояние видео рынка.
     *
     * @param id идентификатор игровой сессии
     * @param owner идентификатор владельца (ведущего)
     * @param video идентификатор видео
     * @return данные видео рынка
     */
    public MarketVideo marketVideo(UUID id, long owner, UUID video) { return marketMode.marketVideo(id, owner, video); }

    /**
     * Завершает открытый раунд хостом; для аукциона требует отдельной команды торгами.
     * Если раунд уже не совпадает с ожидаемым, идемпотентно возвращает текущее представление.
     *
     * @param id       идентификатор сессии
     * @param owner    идентификатор хоста
     * @param expected идентификатор завершаемого раунда
     * @return представление игры
     */
    @Transactional
    public View closeRound(UUID id, long owner, UUID expected) {
        Session session = repository.hostLock(id, owner);
        if (!session.status().equals("RUNNING")) throw conflict("Игра не идёт");
        Round round = repository.current(id);
        if (round == null || !round.id().equals(expected)) return viewReader.view(id, null);
        if (repository.stageType(round).equals("AUCTION")) throw conflict("Завершите торги в панели аукциона");
        settleDue(id, true);
        return viewReader.view(id, null);
    }

    /**
     * Плановая обработка дедлайнов сессии по таймеру; ограничивает ожидание блокировки,
     * чтобы занятая комната не задерживала обработку других просроченных сессий.
     * Для викторины с истёкшим автопереходом дополнительно открывает следующий раунд.
     *
     * @param id идентификатор сессии
     */
    @Transactional
    public void settleTimed(UUID id) {
        // A busy room must not stall processing of other overdue sessions.
        db.execute("SET LOCAL lock_timeout = '250ms'");
        Session session = repository.lock(id);
        if (session.status().equals("RUNNING")) {
            settleDue(id);
            Round round = repository.current(id);
            if (round != null && round.questionId() != null && round.phase().equals("RESULT") && repository.stageType(round).equals("QUIZ")) {
                Boolean due = db.queryForObject("SELECT s.auto_advance_seconds IS NOT NULL AND r.result_at IS NOT NULL AND r.result_at + s.auto_advance_seconds * interval '1 second' <= clock_timestamp() FROM game_sessions s JOIN game_rounds r ON r.session_id=s.id WHERE s.id=? AND r.id=?", Boolean.class, id, round.id());
                if (Boolean.TRUE.equals(due)) openNext(id, session.version(), round);
            }
        }
    }

    /**
     * Делегирует QuizMode: ответ игрока на один вариант.
     *
     * @param id идентификатор игровой сессии
     * @param token токен игрока или refresh-токен
     * @param round идентификатор раунда
     * @param option позиция выбранного варианта
     * @return обновлённое состояние раунда
     */
    @Transactional
    public View answer(UUID id, String token, UUID round, int option) { return quizMode.answer(id, token, round, option); }
    /**
     * Делегирует QuizMode: ответ игрока на несколько вариантов.
     *
     * @param id идентификатор игровой сессии
     * @param token токен игрока или refresh-токен
     * @param round идентификатор раунда
     * @param options список вариантов ответа
     * @return обновлённое состояние раунда
     */
    @Transactional
    public View answer(UUID id, String token, UUID round, List<Integer> options) { return quizMode.answer(id, token, round, options); }
    /**
     * Делегирует QuizMode: нормализация выбранных вариантов.
     *
     * @param options список вариантов ответа
     * @return нормализованный список вариантов
     */
    public List<Integer> normalizeSelection(List<Integer> options) { return quizMode.normalizeSelection(options); }
    /**
     * Делегирует QuizMode: проверка выбранных вариантов.
     *
     * @param question идентификатор вопроса
     * @param selected выбранные позиции вариантов
     * @return правильность выбранных вариантов
     */
    public boolean checkSelection(UUID question, List<Integer> selected) { return quizMode.checkSelection(question, selected); }

    /**
     * Делегирует MarketMode: ставка игрока с оптимистической ревизией состояния.
     *
     * @param id идентификатор игровой сессии
     * @param token токен игрока или refresh-токен
     * @param round идентификатор раунда
     * @param outcome выбранный исход (0 или 1)
     * @param amount сумма в игровых баллах
     * @param revision ожидаемая ревизия состояния
     * @return обновлённое состояние рынка
     */
    @Transactional
    public View bet(UUID id, String token, UUID round, int outcome, long amount, long revision) { return marketMode.bet(id, token, round, outcome, amount, revision); }

    /**
     * Публичная точка входа расчёта наступивших дедлайнов без принудительного режима.
     *
     * @param session идентификатор сессии
     */
    public void settleDue(UUID session) { settleDue(session, false); }
    /**
     * Обрабатывает дедлайны текущего раунда в зависимости от типа режима: переводит
     * PREPARING в OPEN по наступлении времени открытия, завершает раунды с истёкшим дедлайном
     * (или принудительно по команде хоста) и делегирует расчёт тем же режимам.
     *
     * @param session идентификатор сессии
     * @param forced  признак принудительного завершения без ожидания дедлайна
     */
    private void settleDue(UUID session, boolean forced) {
        Round round = repository.current(session);
        if (round == null) return;
        if (round.phase().equals("BOARD") && repository.stageType(round).equals("JEOPARDY") && repository.needsSettlement(session)) {
            jeopardyMode.finishJeopardyVote(session, round);
            return;
        }
        Instant now = repository.dbNow();
        if (round.phase().equals("PREPARING")) {
            if (now.isBefore(round.opened())) return;
            if (repository.stageType(round).equals("CASE")) { caseMode.settleCase(session, round); return; }
            db.update("UPDATE game_rounds SET phase='OPEN' WHERE id=?", round.id());
            round = repository.current(session);
        }
        if (!round.phase().equals("OPEN")) return;
        if (repository.stageType(round).equals("CASE")) return;
        if (repository.stageType(round).equals("ROULETTE")) {
            if (forced || !now.isBefore(round.deadline())) rouletteMode.settleRoulette(session, round);
            return;
        }
        if (repository.stageType(round).equals("AUCTION")) {
            // Host-closed auctions have no deadline and are finished only by an explicit host command.
            var config = auctionMode.auctionConfig(round.stageId());
            if ("TIMED".equals(config.closeMode()) && round.deadline() != null && !now.isBefore(round.deadline())) auctionMode.closeAuctionRound(session, round);
            return;
        }
        if (repository.stageType(round).equals("JEOPARDY")) {
            if (forced || !now.isBefore(round.deadline())) db.update("UPDATE game_rounds SET phase='AWAIT_RESULT' WHERE id=?", round.id());
            return;
        }
        if (round.questionId() == null) {
            if (forced || !now.isBefore(round.deadline())) db.update("UPDATE game_rounds SET phase='AWAIT_RESULT' WHERE id=?", round.id());
            return;
        }
        quizMode.settle(session, round, forced, now);
    }

    /**
     * Открывает следующий раунд по порядку версии контента: для аукциона и jeopardy выбирает
     * следующий лот или вопрос, иначе берёт элемент по позиции; при исчерпании списка завершает
     * сессию. Для викторины создаёт раунд в фазе PREPARING с общим периодом подготовки
     * и снимком рейтинга.
     *
     * @param sessionId идентификатор сессии
     * @param version   идентификатор версии контента
     * @param previous  предыдущий раунд или null при первом запуске
     */
    private void openNext(UUID sessionId, UUID version, Round previous) {
        List<Item> items = db.query("""
            SELECT s.id, q.id, s.type, s.seconds, s.title FROM event_version_stages s
            LEFT JOIN event_version_questions q ON q.stage_id=s.id AND s.type='QUIZ'
            WHERE s.version_id=? ORDER BY s.position, q.position
            """, (rs, row) -> new Item(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class), rs.getString(3), rs.getInt(4), rs.getString(5)), version);
        int index = 0;
        if (previous != null && repository.stageType(previous).equals("AUCTION")) {
            var nextLot = db.query("SELECT id FROM event_version_auction_lots l WHERE l.stage_id=? AND NOT EXISTS (SELECT 1 FROM game_auction_rounds ar JOIN game_rounds r ON r.id=ar.round_id WHERE r.session_id=? AND ar.lot_id=l.id) ORDER BY position LIMIT 1", (rs, row) -> rs.getObject(1, UUID.class), previous.stageId(), sessionId).stream().findFirst();
            if (nextLot.isPresent()) { auctionMode.openAuction(sessionId, previous.stageId(), previous.sequence() + 1, nextLot.get()); return; }
        }
        if (previous != null && repository.stageType(previous).equals("JEOPARDY")) {
            int remaining = db.queryForObject("SELECT count(*)::integer FROM event_version_jeopardy_questions q WHERE q.stage_id=? AND NOT EXISTS (SELECT 1 FROM game_rounds r WHERE r.session_id=? AND r.question_id=q.question_id)", Integer.class, previous.stageId(), sessionId);
            if (remaining > 0) { jeopardyMode.openBoard(sessionId, previous.stageId(), previous.sequence() + 1); return; }
        }
        if (previous != null) {
            index = -1;
            for (int i = 0; i < items.size(); i++) if (items.get(i).stageId().equals(previous.stageId()) && (Objects.equals(items.get(i).questionId(), previous.questionId()) || items.get(i).type().equals("JEOPARDY"))) { index = i + 1; break; }
            if (index < 0) throw new IllegalStateException("Current round is absent from version");
        }
        if (index >= items.size()) { db.update("UPDATE game_sessions SET status='FINISHED' WHERE id=?", sessionId); return; }
        Item item = items.get(index);
        if (item.type().equals("JEOPARDY")) { jeopardyMode.openBoard(sessionId, item.stageId(), previous == null ? 0 : previous.sequence() + 1); return; }
        if (item.type().equals("AUCTION")) {
            UUID lot = db.queryForObject("SELECT id FROM event_version_auction_lots WHERE stage_id=? ORDER BY position LIMIT 1", UUID.class, item.stageId());
            auctionMode.openAuction(sessionId, item.stageId(), previous == null ? 0 : previous.sequence() + 1, lot);
            return;
        }
        if (item.type().equals("CASE")) {
            caseMode.openCase(sessionId, item.stageId(), previous == null ? 0 : previous.sequence() + 1);
            return;
        }
        if (item.type().equals("QUIZ") && item.questionId() == null) throw conflict("В викторине нет вопросов");
        // The shared preparation period gives polling clients time to receive the question before the clock begins.
        Instant opens = repository.dbNow().plusSeconds(6);
        UUID roundId = UUID.randomUUID();
        db.update("INSERT INTO game_rounds (id, session_id, stage_id, question_id, sequence_no, phase, opened_at, deadline, result) VALUES (?, ?, ?, ?, ?, 'PREPARING', ?, ?, NULL)", roundId, sessionId, item.stageId(), item.questionId(), previous == null ? 0 : previous.sequence() + 1, Timestamp.from(opens), Timestamp.from(opens.plusSeconds(item.seconds())));
        rankingSnapshots.snapshot(sessionId, roundId);
    }

    /**
     * Делегирует RouletteMode: состояние рулетки для хоста.
     *
     * @param id идентификатор игровой сессии
     * @param owner идентификатор владельца (ведущего)
     * @return снимок состояния для ведущего
     */
    @Transactional
    public RouletteState rouletteHost(UUID id, long owner) { return rouletteMode.rouletteHost(id, owner); }
    /**
     * Делегирует RouletteMode: состояние рулетки для игрока.
     *
     * @param id идентификатор игровой сессии
     * @param token токен игрока или refresh-токен
     * @return снимок состояния для игрока
     */
    @Transactional
    public RouletteState rouletteGuest(UUID id, String token) { return rouletteMode.rouletteGuest(id, token); }
    /**
     * Делегирует RouletteMode: ставка игрока с идемпотентностью по commandId.
     *
     * @param id идентификатор игровой сессии
     * @param token токен игрока или refresh-токен
     * @param round идентификатор раунда
     * @param command ключ идемпотентности команды
     * @param kind вид ставки
     * @param number номер ставки
     * @param amount сумма в игровых баллах
     * @return обновлённое состояние рулетки
     */
    @Transactional
    public RouletteState rouletteBet(UUID id, String token, UUID round, UUID command, String kind, Integer number, long amount) { return rouletteMode.rouletteBet(id, token, round, command, kind, number, amount); }

    /**
     * Делегирует CaseMode: состояние кейса для хоста.
     *
     * @param id идентификатор игровой сессии
     * @param owner идентификатор владельца (ведущего)
     * @return снимок состояния для ведущего
     */
    public CaseState caseHost(UUID id, long owner) { return caseMode.caseHost(id, owner); }
    /**
     * Делегирует CaseMode: состояние кейса для игрока.
     *
     * @param id идентификатор игровой сессии
     * @param token токен игрока или refresh-токен
     * @return снимок состояния для игрока
     */
    public CaseState caseGuest(UUID id, String token) { return caseMode.caseGuest(id, token); }
    /**
     * Делегирует CaseMode: вращение кейса хостом.
     *
     * @param id идентификатор игровой сессии
     * @param owner идентификатор владельца (ведущего)
     * @param round идентификатор раунда
     * @return обновлённое состояние кейса
     */
    @Transactional
    public CaseState spinCase(UUID id, long owner, UUID round) { return caseMode.spinCase(id, owner, round); }
    /**
     * Делегирует AuctionMode: состояние аукциона для хоста.
     *
     * @param id идентификатор игровой сессии
     * @param owner идентификатор владельца (ведущего)
     * @return снимок состояния для ведущего
     */
    public AuctionState auctionHost(UUID id, long owner) { return auctionMode.auctionHost(id, owner); }
    /**
     * Делегирует AuctionMode: состояние аукциона для игрока.
     *
     * @param id идентификатор игровой сессии
     * @param token токен игрока или refresh-токен
     * @return снимок состояния для игрока
     */
    public AuctionState auctionGuest(UUID id, String token) { return auctionMode.auctionGuest(id, token); }
    /**
     * Делегирует AuctionMode: ставка игрока с идемпотентностью по commandId.
     *
     * @param id идентификатор игровой сессии
     * @param token токен игрока или refresh-токен
     * @param round идентификатор раунда
     * @param command ключ идемпотентности команды
     * @param amount сумма в игровых баллах
     * @return обновлённое состояние аукциона
     */
    @Transactional
    public AuctionState auctionBid(UUID id, String token, UUID round, UUID command, long amount) { return auctionMode.auctionBid(id, token, round, command, amount); }
    /**
     * Делегирует AuctionMode: принудительное закрытие торгов хостом.
     *
     * @param id идентификатор игровой сессии
     * @param owner идентификатор владельца (ведущего)
     * @param round идентификатор раунда
     * @return обновлённое состояние аукциона
     */
    @Transactional
    public AuctionState auctionClose(UUID id, long owner, UUID round) { return auctionMode.auctionClose(id, owner, round); }

    /**
     * Возвращает зарезервированную сумму игрока в текущем раунде. Ставки рынка резервируют
     * весь баланс до определения исхода; аукцион резервирует только ведущую ставку.
     *
     * @param session идентификатор сессии
     * @param player  идентификатор игрока
     * @param round   текущий раунд или null
     * @return зарезервированная сумма
     */
    private long reserved(UUID session, UUID player, Round round) {
        if (round == null || round.phase().equals("RESULT")) return 0;
        if (repository.stageType(round).equals("ROULETTE")) return db.queryForObject("SELECT coalesce(sum(amount),0) FROM game_roulette_bets WHERE round_id=? AND player_id=?", Long.class, round.id(), player);
        if (repository.stageType(round).equals("AUCTION")) {
            AuctionBid top = auctionMode.topActiveBid(round.id());
            return top != null && top.playerId().equals(player) ? top.amount() : 0;
        }
        return db.queryForObject("SELECT coalesce(sum(amount),0) FROM game_market_bets WHERE round_id=? AND player_id=?", Long.class, round.id(), player);
    }
    /**
     * Делегирует JeopardyMode: выбор вопроса хостом.
     *
     * @param id идентификатор игровой сессии
     * @param owner идентификатор владельца (ведущего)
     * @param round идентификатор раунда
     * @param question идентификатор вопроса
     * @return обновлённое состояние раунда
     */
    @Transactional
    public View selectJeopardy(UUID id, long owner, UUID round, UUID question) { return jeopardyMode.selectJeopardy(id, owner, round, question); }
    /**
     * Делегирует JeopardyMode: выбор вопроса игроком.
     *
     * @param id идентификатор игровой сессии
     * @param token токен игрока или refresh-токен
     * @param round идентификатор раунда
     * @param question идентификатор вопроса
     * @return обновлённое состояние раунда
     */
    @Transactional
    public View selectJeopardyPlayer(UUID id, String token, UUID round, UUID question) { return jeopardyMode.selectJeopardyPlayer(id, token, round, question); }
    /**
     * Делегирует JeopardyMode: закрытие голосования хостом.
     *
     * @param id идентификатор игровой сессии
     * @param owner идентификатор владельца (ведущего)
     * @param round идентификатор раунда
     * @return обновлённое состояние раунда
     */
    @Transactional
    public View closeJeopardyVote(UUID id, long owner, UUID round) { return jeopardyMode.closeJeopardyVote(id, owner, round); }
    /**
     * Делегирует JeopardyMode: отметка готовности игрока (нажатие buzzer).
     *
     * @param id идентификатор игровой сессии
     * @param token токен игрока или refresh-токен
     * @param round идентификатор раунда
     * @return квитанция готовности игрока
     */
    @Transactional
    public JeopardyBuzzer.Receipt readyJeopardy(UUID id, String token, UUID round) { return jeopardyMode.readyJeopardy(id, token, round); }
    /**
     * Делегирует JeopardyMode: решение хоста о правильности ответа.
     *
     * @param id идентификатор игровой сессии
     * @param owner идентификатор владельца (ведущего)
     * @param round идентификатор раунда
     * @param correct засчитан ли ответ
     * @return обновлённое состояние раунда
     */
    @Transactional
    public View judgeJeopardy(UUID id, long owner, UUID round, boolean correct) { return jeopardyMode.judgeJeopardy(id, owner, round, correct); }
    /**
     * Делегирует JeopardyMode: решение хоста с указанием игрока и проверкой.
     *
     * @param id идентификатор игровой сессии
     * @param owner идентификатор владельца (ведущего)
     * @param round идентификатор раунда
     * @param correct засчитан ли ответ
     * @param player идентификатор игрока
     * @param checkPlayer проверять ли отвечающего игрока
     * @return обновлённое состояние раунда
     */
    @Transactional
    public View judgeJeopardy(UUID id, long owner, UUID round, boolean correct, UUID player, boolean checkPlayer) { return jeopardyMode.judgeJeopardy(id, owner, round, correct, player, checkPlayer); }
    /**
     * Делегирует JeopardyMode: ответ игрока на один вариант.
     *
     * @param id идентификатор игровой сессии
     * @param token токен игрока или refresh-токен
     * @param round идентификатор раунда
     * @param option позиция выбранного варианта
     * @return обновлённое состояние раунда
     */
    @Transactional
    public View answerJeopardy(UUID id, String token, UUID round, int option) { return jeopardyMode.answerJeopardy(id, token, round, option); }
    /**
     * Делегирует JeopardyMode: ответ игрока на несколько вариантов.
     *
     * @param id идентификатор игровой сессии
     * @param token токен игрока или refresh-токен
     * @param round идентификатор раунда
     * @param options список вариантов ответа
     * @return обновлённое состояние раунда
     */
    @Transactional
    public View answerJeopardy(UUID id, String token, UUID round, List<Integer> options) { return jeopardyMode.answerJeopardy(id, token, round, options); }
    /**
     * Делегирует JeopardyMode: отображение jeopardy.
     *
     * @param id идентификатор игровой сессии
     * @param owner идентификатор владельца (ведущего)
     * @return снимок состояния для общего экрана
     */
    public JeopardyState jeopardyDisplay(UUID id, long owner) { return jeopardyMode.jeopardyDisplay(id, owner); }
    /**
     * Делегирует JeopardyMode: состояние jeopardy для хоста.
     *
     * @param id идентификатор игровой сессии
     * @param owner идентификатор владельца (ведущего)
     * @return снимок состояния для ведущего
     */
    public JeopardyState jeopardyHost(UUID id, long owner) { return jeopardyMode.jeopardyHost(id, owner); }
    /**
     * Делегирует JeopardyMode: состояние jeopardy для игрока.
     *
     * @param id идентификатор игровой сессии
     * @param token токен игрока или refresh-токен
     * @return снимок состояния для игрока
     */
    public JeopardyState jeopardyGuest(UUID id, String token) { return jeopardyMode.jeopardyGuest(id, token); }
    /**
     * Создаёт исключение конфликта (HTTP 409) с сообщением для клиента.
     *
     * @param message сообщение об ошибке
     * @return исключение LobbyException со статусом CONFLICT
     */
    public static LobbyException conflict(String message) { return new LobbyException(HttpStatus.CONFLICT, message); }
}
