package com.cards.modules.games.engine;

import com.cards.modules.games.model.GameModels;

import com.cards.commons.web.NotFoundException;
import com.cards.modules.content.access.AccessService;
import com.cards.modules.content.card.CardService;
import com.cards.modules.games.model.GameModels.Draft;
import com.cards.modules.games.model.GameModels.SaveRequest;
import com.cards.modules.games.model.GameModels.Stage;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * Сервис мероприятий (игр): управляет черновиками событий и их сценариями из этапов
 * (квизы, «Своя игра», кейсы, рулетка, аукцион, рынок прогнозов), а также игровыми настройками.
 * Публикует черновик в фиксированную версию сценария, по которой проводится живая игра:
 * черновик редактируется свободно, опубликованная версия остаётся неизменяемым снимком.
 */
@Service
public class GameService {
    private final JdbcTemplate db;
    private final GameVersionWriter versionWriter;
    private final GameDraftReader draftReader;

    /**
     * Создаёт сервис, связывая прямые запросы к таблицам мероприятий со вспомогательными компонентами:
     * {@link GameVersionWriter} записывает опубликованные версии сценария,
     * {@link GameDraftReader} собирает черновики из таблиц draft-этапов и их настроек.
     *
     * @param db     шаблон JDBC для операций с таблицами мероприятий
     * @param cards  сервис колод для чтения карточек при публикации
     * @param access сервис доступа для проверки прав на коллекции
     * @param json   маппер JSON для снимков вопросов
     */
    public GameService(JdbcTemplate db, CardService cards, AccessService access, ObjectMapper json) {
        this.db = db;
        this.versionWriter = new GameVersionWriter(db, cards, access, json);
        this.draftReader = new GameDraftReader(db);
    }

    /**
     * Возвращает все черновики мероприятий, принадлежащие указанному владельцу,
     * отсортированные по дате обновления.
     *
     * @param owner идентификатор владельца; чужие мероприятия в выборку не попадают
     * @return список черновиков мероприятий
     */
    public List<Draft> list(Long owner) {
        return draftReader.list(owner);
    }

    /**
     * Возвращает черновик мероприятия по идентификатору вместе с этапами и настройками.
     * Черновик находится только если он принадлежит указанному владельцу; проверка владения
     * выполняется на уровне запроса к базе.
     *
     * @param id    идентификатор мероприятия
     * @param owner идентификатор владельца (проверка владения)
     * @return черновик мероприятия
     * @throws NotFoundException если мероприятие не найдено или принадлежит другому пользователю
     */
    public Draft get(UUID id, Long owner) {
        return draftReader.get(id, owner);
    }

    /**
     * Удаляет мероприятие и связанный с ним черновик в транзакции. Условие по owner_id гарантирует,
     * что удалить можно только своё мероприятие; если строка не удалена, операция считается ошибкой.
     *
     * @param id    идентификатор мероприятия
     * @param owner идентификатор владельца
     * @throws NotFoundException если мероприятие не найдено или не принадлежит владельцу
     */
    @Transactional
    public void delete(UUID id, long owner) {
        int removed = db.update("DELETE FROM events WHERE id=? AND owner_id=?", id, owner);
        if (removed == 0) throw new NotFoundException("Игра не найдена");
    }

    /**
     * Сохраняет черновик мероприятия целиком в транзакции. Сначала валидирует этапы и настройки
     * динамического баланса. При revision == 0 создаёт новое мероприятие; повтор той же записи с тем же
     * идентификатором и содержимым идемпотентно возвращает существующий черновик (защита от потерянного
     * ответа), иначе сообщает, что идентификатор занят. При revision != 0 блокирует строку (FOR UPDATE)
     * и сверяет ревизию: при конфликте с уже изменённым черновиком выбрасывается исключение.
     * Этапы перезаписываются целиком; для старых клиентов без настроек квиза существующие настройки
     * квиза сохраняются.
     *
     * @param id      идентификатор мероприятия (при создании — новый)
     * @param owner   идентификатор владельца
     * @param request содержимое черновика: название, этапы, стартовый баланс, настройки перехода и
     *                динамического баланса, а также ожидаемая ревизия
     * @return актуальный черновик мероприятия после сохранения
     * @throws IllegalArgumentException если данные невалидны, идентификатор уже занят или ревизия устарела
     * @throws NotFoundException        если при обновлении мероприятие не найдено или не принадлежит владельцу
     */
    @Transactional
    public Draft save(UUID id, Long owner, SaveRequest request) {
        checkStages(request.stages());
        if (request.dynamicBalance() != null && request.dynamicBalance().reductionEnabled() && request.dynamicBalance().leadThresholdPercent() == null) throw new IllegalArgumentException("Укажите порог отрыва лидера");

        if (request.revision() == 0) {
            int inserted = db.update("""
                INSERT INTO events (id, owner_id, title, revision, updated_at) VALUES (?, ?, ?, 1, now())
                ON CONFLICT (id) DO NOTHING
                """, id, owner, request.title());
            if (inserted == 1) {
                var transition = request.transition() == null ? new GameModels.TransitionSettings(false, 10) : request.transition();
                db.update("INSERT INTO event_game_settings (event_id, initial_balance, auto_advance_enabled, auto_advance_delay) VALUES (?, ?, ?, ?)", id, request.initialBalance() == null ? 0 : request.initialBalance(), transition.enabled(), transition.delay());
                saveDynamicBalance(id, request.dynamicBalance() == null ? GameModels.DynamicBalance.defaults() : request.dynamicBalance());
                saveStages(id, request.stages());
                return get(id, owner);
            }

            // A lost response can be retried with the same ID and original contents.
            Draft existing = draftReader.find(id, owner).orElse(null);
            if (existing != null && existing.revision() == 1 && existing.title().equals(request.title())
                && normalizeStages(existing.stages()).equals(normalizeStages(request.stages()))
                && existing.initialBalance() == (request.initialBalance() == null ? 0 : request.initialBalance())
                && (request.transition() == null || existing.transition().equals(request.transition()))
                && (request.dynamicBalance() == null || existing.dynamicBalance().equals(request.dynamicBalance()))) {
                return existing;
            }
            throw new IllegalArgumentException("Идентификатор мероприятия уже занят");
        }

        lockDraft(id, owner, request.revision());
        // Older clients omit quiz settings; retain them for matching existing stages.
        var oldStages = get(id, owner).stages();
        var retained = request.stages().stream().map(stage -> {
            if (!stage.type().equals("QUIZ") || stage.quiz() != null) return stage;
            return oldStages.stream().filter(old -> old.id().equals(stage.id()) && old.type().equals("QUIZ"))
                .findFirst().map(old -> new Stage(stage.id(), stage.type(), stage.title(), stage.deckId(), old.quiz(), null))
                .orElse(stage);
        }).toList();
        db.update("UPDATE events SET title = ?, revision = revision + 1, updated_at = now() WHERE id = ?",
            request.title(), id);
        if (request.initialBalance() != null) db.update("UPDATE event_game_settings SET initial_balance=? WHERE event_id=?", request.initialBalance(), id);
        if (request.transition() != null) db.update("UPDATE event_game_settings SET auto_advance_enabled=?, auto_advance_delay=? WHERE event_id=?", request.transition().enabled(), request.transition().delay(), id);
        if (request.dynamicBalance() != null) saveDynamicBalance(id, request.dynamicBalance());
        db.update("DELETE FROM event_draft_stages WHERE event_id = ?", id);
        saveStages(id, retained);
        return get(id, owner);
    }

    /**
     * Сохраняет настройки динамического баланса мероприятия и модификаторы очков по трём призовым местам.
     * Обе таблицы перезаписываются через UPSERT, поэтому метод безопасен для повторного вызова
     * в рамках одной транзакции сохранения.
     *
     * @param event    идентификатор мероприятия
     * @param settings настройки динамического баланса: включение, порог отрыва лидера, штрафы лидера и бонусы отстающим
     */
    private void saveDynamicBalance(UUID event, GameModels.DynamicBalance settings) {
        db.update("""
            INSERT INTO event_dynamic_balance(event_id,enabled,reduction_enabled,lead_threshold_percent,reduction_faces)
            VALUES (?,?,?,?,?) ON CONFLICT(event_id) DO UPDATE SET enabled=excluded.enabled,
            reduction_enabled=excluded.reduction_enabled, lead_threshold_percent=excluded.lead_threshold_percent, reduction_faces=excluded.reduction_faces
            """, event, settings.enabled(), settings.reductionEnabled(), settings.leadThresholdPercent(), settings.reductionFaces());
        db.update("""
            INSERT INTO event_rank_modifiers(event_id,position,leader_penalty,trailing_bonus)
            VALUES (?,1,?,?), (?,2,?,?), (?,3,?,?)
            ON CONFLICT(event_id,position) DO UPDATE SET leader_penalty=excluded.leader_penalty,trailing_bonus=excluded.trailing_bonus
            """, event, settings.leaderPenalties().get(0), settings.trailingBonuses().get(0),
            event, settings.leaderPenalties().get(1), settings.trailingBonuses().get(1),
            event, settings.leaderPenalties().get(2), settings.trailingBonuses().get(2));
    }

    /**
     * Нормализует список этапов для сравнения при идемпотентной проверке повторной записи: подставляет
     * настройки квиза по умолчанию и упорядочивает цены категорий «Своей игры» по идентификатору карточки.
     * Результат эквивалентен исходному списку для целей сравнения, но не зависит от порядка в данных.
     *
     * @param stages исходный список этапов
     * @return нормализованный список этапов
     */
    private List<Stage> normalizeStages(List<Stage> stages) {
        return stages.stream().map(stage -> {
            if (stage.type().equals("QUIZ") && stage.quiz() == null) return new Stage(stage.id(), stage.type(), stage.title(), stage.deckId(), new GameModels.QuizSettings(30, 100, 0, 0), null);
            if (stage.type().equals("JEOPARDY") && stage.jeopardy() != null) {
                var categories = stage.jeopardy().categories().stream().map(c -> new GameModels.JeopardyCategory(c.id(), c.title(), c.deckId(), c.prices().stream().sorted(java.util.Comparator.comparing(GameModels.JeopardyPrice::cardId)).toList())).toList();
                return new Stage(stage.id(), stage.type(), stage.title(), stage.deckId(), null, null, new GameModels.JeopardySettings(categories, stage.jeopardy().seconds(), stage.jeopardy().wrongPenalty(), stage.jeopardy().answerMode(), stage.jeopardy().manualBonusPercent(), stage.jeopardy().selectionMode(), stage.jeopardy().voteCloseMode()));
            }
            return stage;
        }).toList();
    }

    /**
     * Проверяет список этапов перед сохранением: допустимость типов этапов, настройки кейса, рулетки,
     * аукциона, «Своей игры» и рынка прогнозов, а также отсутствие повторяющихся идентификаторов этапов.
     * Вызывается до любых изменений в базе.
     *
     * @param stages список этапов сценария
     * @throws IllegalArgumentException если тип неизвестен, настройки невалидны или этап повторяется
     */
    private void checkStages(List<Stage> stages) {
        var ids = new HashSet<UUID>();
        for (Stage stage : stages) {
            if (!List.of("QUIZ", "MARKET", "JEOPARDY", "AUCTION", "ROULETTE", "CASE").contains(stage.type())) throw new IllegalArgumentException("Неизвестный тип этапа");
            if (stage.type().equals("CASE")) checkCase(stage.caseSettings());
            if (stage.type().equals("ROULETTE")) {
                var r = stage.roulette();
                if (r == null || r.weights() == null || r.weights().size() != 37 || r.multipliers() == null || r.multipliers().size() != 5 || r.minBet() < 1 || r.maxBet() < r.minBet() || r.weights().stream().mapToLong(Integer::longValue).sum() == 0) throw new IllegalArgumentException("Проверьте веса секторов, коэффициенты и ограничения ставок");
            }
            if (stage.type().equals("AUCTION")) {
                if (stage.auction() == null || stage.auction().lots() == null) throw new IllegalArgumentException("Проверьте настройки аукциона");
                var lotIds = new HashSet<UUID>();
                for (var lot : stage.auction().lots()) if (!lotIds.add(lot.id())) throw new IllegalArgumentException("Лот повторяется");
            }
            if (stage.type().equals("JEOPARDY")) {
                if (stage.jeopardy() == null || stage.jeopardy().categories() == null) throw new IllegalArgumentException("Проверьте категории");
                var categoryIds = new HashSet<UUID>();
                for (var category : stage.jeopardy().categories()) {
                    if (!categoryIds.add(category.id())) throw new IllegalArgumentException("Категория повторяется");
                    var cardIds = new HashSet<String>();
                    for (var price : category.prices()) if (!cardIds.add(price.cardId())) throw new IllegalArgumentException("Карточка повторяется в категории");
                }
            }
            if (stage.type().equals("MARKET")) {
                var m = stage.market();
                if (m == null || m.question() == null || m.outcomeA() == null || m.outcomeB() == null || m.minBet() > m.maxBet()
                    || (m.presetOutcome() != null && m.presetOutcome() != 0 && m.presetOutcome() != 1)
                    || (m.videoId() != null && m.presetOutcome() == null)
                    || m.noWinners() == null || !List.of("NONE", "RETURN", "REWARD", "PENALTY").contains(m.noWinners())
                    || m.noBets() == null || !List.of("NONE", "REWARD", "PENALTY").contains(m.noBets())) throw new IllegalArgumentException("Проверьте настройки рынка прогнозов");
            }
            if (!ids.add(stage.id())) {
                throw new IllegalArgumentException("В сценарии повторяется один и тот же этап");
            }
        }
    }

    /**
     * Проверяет настройки кейса: от 1 до 50 секторов, допустимый режим запуска, уникальные идентификаторы
     * и непустые названия секторов, корректные эффекты POINTS/PERCENT и суммарный вес больше нуля.
     * Используется и при сохранении черновика, и при публикации версии.
     *
     * @param settings настройки кейса этапа
     * @throws IllegalArgumentException если настройки кейса невалидны
     */
    static void checkCase(GameModels.CaseSettings settings) {
        if (settings == null || settings.sectors() == null || settings.sectors().isEmpty() || settings.sectors().size() > 50) throw new IllegalArgumentException("Добавьте от одного до 50 секторов кейса");
        if (settings.launchMode() == null || !List.of("AUTO", "HOST").contains(settings.launchMode())) throw new IllegalArgumentException("Выберите режим запуска кейса");
        var sectorIds = new HashSet<UUID>();
        long totalWeight = 0;
        for (var sector : settings.sectors()) {
            if (sector.id() == null || !sectorIds.add(sector.id()) || sector.title() == null || sector.title().isBlank() || sector.title().length() > 200) throw new IllegalArgumentException("Проверьте названия секторов кейса");
            totalWeight += sector.weight();
            if ("POINTS".equals(sector.kind())) {
                if (sector.amount() == null || sector.amount() < -1_000_000_000L || sector.amount() > 1_000_000_000L || sector.minPercent() != null || sector.maxPercent() != null) throw new IllegalArgumentException("Проверьте сумму сектора кейса");
            } else if ("PERCENT".equals(sector.kind())) {
                if (sector.amount() != null || sector.minPercent() == null || sector.maxPercent() == null || sector.minPercent() < -100 || sector.maxPercent() > 1000 || sector.minPercent() > sector.maxPercent()) throw new IllegalArgumentException("Проверьте процентный диапазон сектора кейса");
            } else throw new IllegalArgumentException("Неизвестный эффект сектора кейса");
        }
        if (totalWeight <= 0) throw new IllegalArgumentException("Хотя бы один сектор кейса должен иметь вес больше нуля");
    }

    /**
     * Записывает этапы сценария в таблицы черновика (event_draft_stages и настройки по типам этапов),
     * полностью перезаписывая предыдущее состояние. Вызывается внутри транзакции сохранения; этапы
     * должны быть уже проверены {@link #checkStages}. Для рынка прогнозов дополнительно проверяется,
     * что видео принадлежит этому мероприятию.
     *
     * @param id     идентификатор мероприятия
     * @param stages список этапов для записи в черновик
     * @throws IllegalArgumentException если видео рынка не принадлежит мероприятию
     */
    private void saveStages(UUID id, List<Stage> stages) {
        for (int position = 0; position < stages.size(); position++) {
            Stage stage = stages.get(position);
            db.update("""
                INSERT INTO event_draft_stages (event_id, id, position, type, title, deck_id)
                VALUES (?, ?, ?, ?, ?, ?)
                """, id, stage.id(), position, stage.type(), stage.title(), stage.deckId());
            if (stage.type().equals("QUIZ")) {
                var q = stage.quiz() == null ? new GameModels.QuizSettings(30, 100, 0, 0) : stage.quiz();
                db.update("INSERT INTO event_draft_quiz_settings VALUES (?, ?, ?, ?, ?, ?)", id, stage.id(), q.seconds(), q.points(), q.speedBonus(), q.wrongPenalty());
            } else if (stage.type().equals("JEOPARDY")) {
                db.update("INSERT INTO event_draft_jeopardy_settings(event_id,stage_id,seconds,wrong_penalty,answer_mode,manual_bonus_percent,selection_mode,vote_close_mode) VALUES (?,?,?,?,?,?,?,?)", id, stage.id(), stage.jeopardy().seconds(), stage.jeopardy().wrongPenalty(), stage.jeopardy().answerMode(), stage.jeopardy().manualBonusPercent(), stage.jeopardy().selectionMode(), stage.jeopardy().voteCloseMode());
                int categoryPosition = 0;
                for (var c : stage.jeopardy().categories()) {
                    db.update("INSERT INTO event_draft_jeopardy_categories(event_id,stage_id,id,position,title,deck_id) VALUES (?,?,?,?,?,?)", id, stage.id(), c.id(), categoryPosition++, c.title(), c.deckId());
                    for (var price : c.prices()) db.update("INSERT INTO event_draft_jeopardy_prices VALUES (?,?,?,?,?)", id, stage.id(), c.id(), price.cardId(), price.points());
                }
            } else if (stage.type().equals("CASE")) {
                var c = stage.caseSettings();
                db.update("INSERT INTO event_draft_case_settings(event_id, stage_id, launch_mode) VALUES (?,?,?)", id, stage.id(), c.launchMode());
                CaseSectorWriter.draft(db, id, stage.id(), c.sectors());
            } else if (stage.type().equals("ROULETTE")) {
                var r = stage.roulette();
                db.update("INSERT INTO event_draft_roulette_settings VALUES (?,?,?,?,?)", id, stage.id(), r.seconds(), r.minBet(), r.maxBet());
                RouletteSectorWriter.draft(db, id, stage.id(), r.weights());
                // All five fixed bet types form one atomic draft snapshot.
                db.update("""
                    INSERT INTO event_draft_roulette_multipliers (event_id,stage_id,kind,multiplier)
                    VALUES (?,?,'NUMBER',?), (?,?,'RED',?), (?,?,'BLACK',?), (?,?,'EVEN',?), (?,?,'ODD',?)
                    """, id, stage.id(), r.multipliers().get(0), id, stage.id(), r.multipliers().get(1),
                    id, stage.id(), r.multipliers().get(2), id, stage.id(), r.multipliers().get(3),
                    id, stage.id(), r.multipliers().get(4));
            } else if (stage.type().equals("AUCTION")) {
                var a = stage.auction();
                db.update("INSERT INTO event_draft_auction_settings (event_id,stage_id,seconds,minimum_step,extension_seconds,close_mode,step_type,dispute_method,no_bid_action) VALUES (?,?,?,?,?,?,?,?,?)",
                    id, stage.id(), a.seconds(), a.minimumStep(), a.extensionSeconds(), a.closeMode(), a.stepType(), a.disputeMethod(), a.noBidAction());
                AuctionLotWriter.draft(db, id, stage.id(), a.lots());
            } else {
                var m = stage.market();
                if (m.videoId() != null && db.queryForObject("SELECT count(*) FROM market_video_assets WHERE event_id=? AND id=?", Integer.class, id, m.videoId()) == 0) throw new IllegalArgumentException("Видео не принадлежит этой игре");
                db.update("INSERT INTO event_draft_market_settings (event_id,stage_id,question,outcome_a,outcome_b,seconds,min_bet,max_bet,allow_change,show_pool,no_winners,no_winners_amount,no_bets,no_bets_amount,image_id,preset_outcome,video_id) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)", id, stage.id(), m.question(), m.outcomeA(), m.outcomeB(), m.seconds(), m.minBet(), m.maxBet(), m.allowChange(), m.showPool(), m.noWinners(), m.noWinnersAmount(), m.noBets(), m.noBetsAmount(), m.imageId(), m.presetOutcome(), m.videoId());
            }
        }
    }

    /**
     * Блокирует строку мероприятия на время транзакции (SELECT ... FOR UPDATE) и сверяет текущую ревизию
     * с ожидаемой: так черновик защищён от конкурентных изменений и устаревших клиентов. Проверка владения
     * выполняется вместе с блокировкой.
     *
     * @param id               идентификатор мероприятия
     * @param owner            идентификатор владельца
     * @param expectedRevision ревизия черновика, которую клиент считает актуальной
     * @throws NotFoundException        если мероприятие не найдено или не принадлежит владельцу
     * @throws IllegalArgumentException если черновик уже изменён (конфликт ревизий)
     */
    private void lockDraft(UUID id, Long owner, long expectedRevision) {
        long revision = db.query("SELECT revision FROM events WHERE id = ? AND owner_id = ? FOR UPDATE",
            (rows, row) -> rows.getLong(1), id, owner).stream().findFirst()
            .orElseThrow(() -> new NotFoundException("Мероприятие не найдено"));
        if (revision != expectedRevision) {
            throw new IllegalArgumentException("Черновик уже изменён. Обновите игру и повторите действие");
        }
    }

    /**
     * Публикует черновик мероприятия в версию сценария в транзакции. Если эта ревизия уже опубликована,
     * повторный вызов ничего не меняет и возвращает текущий черновик (идемпотентность).
     *
     * @param id       идентификатор мероприятия
     * @param owner    идентификатор владельца
     * @param revision публикуемая ревизия черновика
     * @return актуальный черновик мероприятия
     * @throws IllegalArgumentException если сценарий пуст или содержимое невалидно
     * @throws NotFoundException        если мероприятие не найдено или не принадлежит владельцу
     */
    @Transactional
    public Draft publish(UUID id, Long owner, long revision) {
        return publish(id, owner, revision, false);
    }

    /**
     * Принудительно публикует черновик заново, даже если эта ревизия уже была опубликована ранее:
     * создаёт новую версию сценария и переназначает её мероприятию. Работает в транзакции.
     *
     * @param id       идентификатор мероприятия
     * @param owner    идентификатор владельца
     * @param revision публикуемая ревизия черновика
     * @return актуальный черновик мероприятия
     * @throws IllegalArgumentException если сценарий пуст или содержимое невалидно
     * @throws NotFoundException        если мероприятие не найдено или не принадлежит владельцу
     */
    @Transactional
    public Draft publishFresh(UUID id, Long owner, long revision) {
        return publish(id, owner, revision, true);
    }

    /**
     * Общая реализация публикации: блокирует черновик и сверяет ревизию, проверяет наличие этапов,
     * затем берёт транзакционные advisory-блокировки на все используемые коллекции в отсортированном
     * порядке (чтобы параллельные публикации пересекающихся наборов не вызывали взаимные блокировки),
     * записывает неизменяемую версию сценария через {@link GameVersionWriter} и привязывает её
     * к мероприятию как опубликованную.
     *
     * @param id       идентификатор мероприятия
     * @param owner    идентификатор владельца
     * @param revision публикуемая ревизия черновика
     * @param fresh    если true — публиковать заново даже при совпадении уже опубликованной ревизии
     * @return актуальный черновик мероприятия
     * @throws IllegalArgumentException если сценарий пуст или содержимое невалидно
     * @throws NotFoundException        если мероприятие не найдено или не принадлежит владельцу
     */
    private Draft publish(UUID id, Long owner, long revision, boolean fresh) {
        lockDraft(id, owner, revision);
        Draft draft = get(id, owner);
        if (!fresh && Objects.equals(draft.publishedRevision(), revision)) return draft;
        if (draft.stages().isEmpty()) throw new IllegalArgumentException("Добавьте хотя бы один этап");

        // Content writers use the same transaction-scoped lock. Sort IDs to avoid deadlocks
        // when two games publish overlapping collections in a different stage order.
        var deckIds = new java.util.TreeSet<String>();
        for (Stage stage : draft.stages()) {
            if (stage.deckId() != null && !stage.deckId().isBlank()) deckIds.add(stage.deckId());
            if (stage.jeopardy() != null && stage.jeopardy().categories() != null) {
                for (var category : stage.jeopardy().categories()) {
                    if (category.deckId() != null && !category.deckId().isBlank()) deckIds.add(category.deckId());
                }
            }
        }
        for (String deckId : deckIds) {
            db.query("SELECT pg_advisory_xact_lock(hashtextextended(?, 674321))", rs -> {}, deckId);
        }

        UUID version = versionWriter.write(id, revision, draft, owner);
        db.update("UPDATE events SET published_version_id = ?, published_revision = ? WHERE id = ?", version, revision, id);
        return get(id, owner);
    }
}
