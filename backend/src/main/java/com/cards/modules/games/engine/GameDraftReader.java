package com.cards.modules.games.engine;

import com.cards.modules.games.model.GameModels;
import com.cards.commons.web.NotFoundException;
import org.springframework.jdbc.core.JdbcTemplate;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Читает черновики мероприятий из реляционных таблиц draft-слоя (events, event_draft_stages,
 * event_game_settings, event_dynamic_balance и настроек по типам этапов) и собирает их в модель
 * {@link GameModels.Draft}, которую API мероприятий отдаёт клиенту в JSON-ответах.
 * Класс пакетный и создаётся только внутри {@link GameService}: наружу читатель не экспортируется.
 *
 * <p>Инварианты чтения: любой запрос фильтруется по владельцу (owner_id), чужие черновики не читаются;
 * для старых черновиков без части настроек подставляются значения по умолчанию (coalesce в
 * {@link #DRAFT_ROWS} и запасной конфиг «Своей игры»); дочерние коллекции — категории с ценами
 * «Своей игры», лоты аукциона, сектора и множители рулетки, сектора кейса — догружаются пакетными
 * запросами по паре (мероприятие, этап); отсутствие настроек аукциона, рулетки или кейса
 * считается ошибкой целостности данных.
 */
final class GameDraftReader {
    /**
     * Ключ пары (мероприятие, этап): изолирует одинаковые идентификаторы стадий разных мероприятий.
     *
     * @param event идентификатор события
     * @param stage стадия события
     */
    private record DraftStageKey(UUID event, UUID stage) {}
    private static final String DRAFT_ROWS = """
        SELECT e.id, e.title, e.updated_at, e.revision, e.published_version_id, e.published_revision, coalesce(gs.initial_balance, 0) AS initial_balance,
               coalesce(gs.auto_advance_enabled, false) AS auto_advance_enabled, coalesce(gs.auto_advance_delay, 10) AS auto_advance_delay,
               coalesce(dyn.enabled, false) AS dynamic_enabled, coalesce(dyn.reduction_enabled, false) AS reduction_enabled,
               dyn.lead_threshold_percent AS lead_threshold_percent, coalesce(dyn.reduction_faces, 1) AS reduction_faces,
               coalesce((SELECT array_agg(r.leader_penalty ORDER BY r.position) FROM event_rank_modifiers r WHERE r.event_id=e.id), ARRAY[15,10,5]) AS leader_penalties,
               coalesce((SELECT array_agg(r.trailing_bonus ORDER BY r.position) FROM event_rank_modifiers r WHERE r.event_id=e.id), ARRAY[50,25,15]) AS trailing_bonuses,
               s.id AS stage_id, s.type, s.title AS stage_title, s.deck_id,
               q.seconds AS q_seconds, q.points AS q_points, q.speed_bonus, q.wrong_penalty,
               m.question AS market_question, m.outcome_a, m.outcome_b, m.seconds AS market_seconds,
               m.min_bet, m.max_bet, m.allow_change, m.show_pool, m.no_winners, m.no_winners_amount, m.no_bets, m.no_bets_amount, m.image_id AS market_image_id, m.preset_outcome, m.video_id AS market_video_id
        FROM events e LEFT JOIN event_draft_stages s ON s.event_id = e.id
        LEFT JOIN event_game_settings gs ON gs.event_id=e.id
        LEFT JOIN event_dynamic_balance dyn ON dyn.event_id=e.id
        LEFT JOIN event_draft_quiz_settings q ON q.event_id=s.event_id AND q.stage_id=s.id
        LEFT JOIN event_draft_market_settings m ON m.event_id=s.event_id AND m.stage_id=s.id
        WHERE e.owner_id = ?
        """;

    private final JdbcTemplate db;

    /**
     * Создаёт читатель черновиков.
     *
     * @param db шаблон JDBC для чтения мероприятий и их draft-настроек
     */
    GameDraftReader(JdbcTemplate db) {
        this.db = db;
    }

    /**
     * Возвращает все черновики мероприятий указанного владельца, отсортированные по дате обновления
     * (сначала более свежие); этапы внутри черновика идут в порядке своих позиций.
     *
     * @param owner идентификатор владельца; чужие мероприятия в выборку не попадают
     * @return список черновиков мероприятий
     */
    public List<GameModels.Draft> list(Long owner) {
        return db.query(DRAFT_ROWS + " ORDER BY e.updated_at DESC, e.id, s.position", this::readDrafts, owner);
    }

    /**
     * Возвращает черновик мероприятия по идентификатору вместе со всеми этапами и настройками.
     *
     * @param id    идентификатор мероприятия
     * @param owner идентификатор владельца; проверка владения выполняется на уровне запроса к базе
     * @return черновик мероприятия
     * @throws NotFoundException если мероприятие не найдено или принадлежит другому пользователю
     */
    public GameModels.Draft get(UUID id, Long owner) {
        return find(id, owner).orElseThrow(() -> new NotFoundException("Мероприятие не найдено"));
    }

    /**
     * Ищет черновик мероприятия среди мероприятий указанного владельца.
     *
     * @param id    идентификатор мероприятия
     * @param owner идентификатор владельца
     * @return черновик мероприятия или пустой {@link Optional}, если мероприятие не найдено или чужое
     */
    Optional<GameModels.Draft> find(UUID id, Long owner) {
        return db.query(DRAFT_ROWS + " AND e.id = ? ORDER BY s.position", this::readDrafts, owner, id).stream()
            .findFirst();
    }

    /**
     * Разбивает идентификаторы мероприятий, у которых есть этапы указанного типа, на пачки не более
     * 500 элементов и вызывает действие для каждой пачки: так пакетные выборки лотов, секторов,
     * категорий и настроек не раздувают список параметров IN. Идентификаторы берутся из черновиков,
     * уже отфильтрованных по владельцу.
     *
     * @param drafts черновики, отобранные для текущего владельца
     * @param type   тип этапа, ради которого нужны мероприятия (например, AUCTION, ROULETTE или CASE)
     * @param action действие, принимающее пачку идентификаторов мероприятий
     */
    private void forEventBatches(List<GameModels.Draft> drafts, String type, java.util.function.Consumer<List<UUID>> action) {
        var events = drafts.stream().filter(d -> d.stages().stream().anyMatch(s -> s.type().equals(type)))
            .map(GameModels.Draft::id).distinct().toList();
        for (int start = 0; start < events.size(); start += 500)
            action.accept(events.subList(start, Math.min(start + 500, events.size())));
    }

    /**
     * Собирает черновики из строк запроса (используется как RowMapper): каждая строка — одна стадия,
     * строки одного мероприятия объединяются в {@link GameModels.Draft} с настройками перехода,
     * динамического баланса и настройками квиза и рынка; затем для этапов «Своей игры», аукциона,
     * рулетки и кейса догружаются категории с ценами, лоты, сектора, множители и настройки
     * пакетными запросами. Для старых черновиков без настроек «Своей игры» подставляется запасной
     * конфиг по умолчанию; отсутствие настроек аукциона, рулетки или кейса считается повреждёнными данными.
     *
     * @param rows курсор результатов запроса черновиков
     * @return список собранных черновиков мероприятий
     * @throws SQLException                                     если ошибка чтения из базы
     * @throws org.springframework.dao.EmptyResultDataAccessException если у этапа аукциона, рулетки или кейса нет строки настроек
     */
    private List<GameModels.Draft> readDrafts(ResultSet rows) throws SQLException {
        var drafts = new ArrayList<GameModels.Draft>();
        GameModels.Draft current = null;
        while (rows.next()) {
            UUID id = rows.getObject("id", UUID.class);
            if (current == null || !current.id().equals(id)) {
                current = new GameModels.Draft(id, rows.getString("title"), rows.getTimestamp("updated_at").toInstant(),
                    rows.getLong("revision"), new ArrayList<>(), rows.getObject("published_version_id", UUID.class),
                    rows.getObject("published_revision", Long.class), rows.getInt("initial_balance"),
                    new GameModels.TransitionSettings(rows.getBoolean("auto_advance_enabled"), rows.getInt("auto_advance_delay")),
                    new GameModels.DynamicBalance(rows.getBoolean("dynamic_enabled"), java.util.Arrays.asList((Integer[]) rows.getArray("leader_penalties").getArray()), java.util.Arrays.asList((Integer[]) rows.getArray("trailing_bonuses").getArray()), rows.getBoolean("reduction_enabled"), rows.getObject("lead_threshold_percent", Long.class), rows.getInt("reduction_faces")));
                drafts.add(current);
            }
            UUID stageId = rows.getObject("stage_id", UUID.class);
            if (stageId != null) {
                String type = rows.getString("type");
                var quiz = rows.getObject("q_seconds") == null ? null : new GameModels.QuizSettings(rows.getInt("q_seconds"), rows.getInt("q_points"), rows.getInt("speed_bonus"), rows.getInt("wrong_penalty"));
                var market = rows.getObject("market_seconds") == null ? null : new GameModels.MarketSettings(rows.getString("market_question"), rows.getString("outcome_a"), rows.getString("outcome_b"), rows.getInt("market_seconds"), rows.getInt("min_bet"), rows.getInt("max_bet"), rows.getBoolean("allow_change"), rows.getBoolean("show_pool"), rows.getString("no_winners"), rows.getInt("no_winners_amount"), rows.getString("no_bets"), rows.getInt("no_bets_amount"), rows.getObject("market_image_id", UUID.class), rows.getObject("preset_outcome", Integer.class), rows.getObject("market_video_id", UUID.class));
                current.stages().add(new GameModels.Stage(stageId, type, rows.getString("stage_title"), rows.getString("deck_id"), quiz, market, null));
            }
        }
        var ids = drafts.stream().flatMap(d -> d.stages().stream()).filter(stage -> stage.type().equals("JEOPARDY")).map(GameModels.Stage::id).toList();
        if (!ids.isEmpty()) {
            String placeholders = String.join(",", java.util.Collections.nCopies(ids.size(), "?"));
            record CategoryRow(UUID event, UUID stage, UUID id, String title, String deck) {}
            var rowsByCategory = db.query("SELECT event_id,stage_id,id,title,deck_id FROM event_draft_jeopardy_categories WHERE stage_id IN (" + placeholders + ") ORDER BY position", (rs, row) -> new CategoryRow(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class), rs.getObject(3, UUID.class), rs.getString(4), rs.getString(5)), ids.toArray());
            record SettingsRow(UUID event, UUID stage, int seconds, Integer penalty, String answerMode, int bonus, String selectionMode, String voteCloseMode) {}
            var settings = db.query("SELECT event_id,stage_id,seconds,wrong_penalty,answer_mode,manual_bonus_percent,selection_mode,vote_close_mode FROM event_draft_jeopardy_settings WHERE stage_id IN (" + placeholders + ")", (rs, row) -> new SettingsRow(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class), rs.getInt(3), rs.getObject(4, Integer.class), rs.getString(5), rs.getInt(6), rs.getString(7), rs.getString(8)), ids.toArray());
            record PriceRow(UUID event, UUID stage, UUID category, GameModels.JeopardyPrice price) {}
            var prices = db.query("SELECT event_id,stage_id,category_id,source_card_id,points FROM event_draft_jeopardy_prices WHERE stage_id IN (" + placeholders + ") ORDER BY source_card_id", (rs, row) -> new PriceRow(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class), rs.getObject(3, UUID.class), new GameModels.JeopardyPrice(rs.getString(4), rs.getInt(5))), ids.toArray());
            for (GameModels.Draft draft : drafts) for (int i = 0; i < draft.stages().size(); i++) {
                GameModels.Stage stage = draft.stages().get(i);
                if (!stage.type().equals("JEOPARDY")) continue;
                var categories = rowsByCategory.stream().filter(c -> c.event().equals(draft.id()) && c.stage().equals(stage.id())).map(c -> new GameModels.JeopardyCategory(c.id(), c.title(), c.deck(), prices.stream().filter(p -> p.event().equals(c.event()) && p.stage().equals(c.stage()) && p.category().equals(c.id())).map(PriceRow::price).toList())).toList();
                var config = settings.stream().filter(c -> c.event().equals(draft.id()) && c.stage().equals(stage.id())).findFirst().orElse(new SettingsRow(draft.id(), stage.id(), 30, null, "MANUAL", 100, "HOST", "ALL"));
                draft.stages().set(i, new GameModels.Stage(stage.id(), stage.type(), stage.title(), stage.deckId(), stage.quiz(), stage.market(), new GameModels.JeopardySettings(categories, config.seconds(), config.penalty(), config.answerMode(), config.bonus(), config.selectionMode(), config.voteCloseMode())));
            }
        }
        record AuctionConfig(int seconds, int step, int extension, String close, String stepType, String dispute, String noBid) {}
        var auctionLots = new java.util.HashMap<DraftStageKey, List<GameModels.AuctionLot>>();
        var auctionSettings = new java.util.HashMap<DraftStageKey, AuctionConfig>();
        forEventBatches(drafts, "AUCTION", events -> {
            var placeholders = String.join(",", java.util.Collections.nCopies(events.size(), "?"));
            // Events came from the owner-filtered draft query; the composite key isolates reused stage IDs.
            db.query("SELECT event_id,stage_id,id,title,description,reward,start_price,image_id FROM event_draft_auction_lots WHERE event_id IN (" + placeholders + ") ORDER BY event_id,stage_id,position",
                rs -> { var key = new DraftStageKey(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class));
                    auctionLots.computeIfAbsent(key, ignored -> new ArrayList<>()).add(new GameModels.AuctionLot(rs.getObject(3, UUID.class), rs.getString(4), rs.getString(5), rs.getString(6), rs.getLong(7), rs.getObject(8, UUID.class))); },
                events.toArray());
            db.query("SELECT event_id,stage_id,seconds,minimum_step,extension_seconds,close_mode,step_type,dispute_method,no_bid_action FROM event_draft_auction_settings WHERE event_id IN (" + placeholders + ")",
                rs -> { var key = new DraftStageKey(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class));
                    auctionSettings.put(key, new AuctionConfig(rs.getInt(3), rs.getInt(4), rs.getInt(5), rs.getString(6), rs.getString(7), rs.getString(8), rs.getString(9))); },
                events.toArray());
        });
        for (GameModels.Draft draft : drafts) for (int i = 0; i < draft.stages().size(); i++) {
            GameModels.Stage stage = draft.stages().get(i);
            if (!stage.type().equals("AUCTION")) continue;
            var key = new DraftStageKey(draft.id(), stage.id());
            var config = auctionSettings.get(key);
            if (config == null) throw new org.springframework.dao.EmptyResultDataAccessException(1);
            var settings = new GameModels.AuctionSettings(config.seconds(), config.step(), config.extension(), config.close(), config.stepType(), config.dispute(), config.noBid(), auctionLots.getOrDefault(key, List.of()));
            draft.stages().set(i, new GameModels.Stage(stage.id(), stage.type(), stage.title(), stage.deckId(), null, null, null, settings));
        }
        var rouletteWeights = new java.util.HashMap<DraftStageKey, List<Integer>>();
        var rouletteMultipliers = new java.util.HashMap<DraftStageKey, List<java.math.BigDecimal>>();
        record RouletteConfig(int seconds, long minBet, long maxBet) {}
        var rouletteSettings = new java.util.HashMap<DraftStageKey, RouletteConfig>();
        forEventBatches(drafts, "ROULETTE", events -> {
            var placeholders = String.join(",", java.util.Collections.nCopies(events.size(), "?"));
            db.query("SELECT event_id,stage_id,weight FROM event_draft_roulette_sectors WHERE event_id IN (" + placeholders + ") ORDER BY event_id,stage_id,number",
                rs -> { var key = new DraftStageKey(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class));
                    rouletteWeights.computeIfAbsent(key, ignored -> new ArrayList<>()).add(rs.getInt(3)); }, events.toArray());
            db.query("SELECT event_id,stage_id,multiplier FROM event_draft_roulette_multipliers WHERE event_id IN (" + placeholders + ") ORDER BY event_id,stage_id,array_position(ARRAY['NUMBER','RED','BLACK','EVEN','ODD'],kind)",
                rs -> { var key = new DraftStageKey(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class));
                    rouletteMultipliers.computeIfAbsent(key, ignored -> new ArrayList<>()).add(rs.getBigDecimal(3)); }, events.toArray());
            db.query("SELECT event_id,stage_id,seconds,min_bet,max_bet FROM event_draft_roulette_settings WHERE event_id IN (" + placeholders + ")",
                rs -> { var key = new DraftStageKey(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class));
                    rouletteSettings.put(key, new RouletteConfig(rs.getInt(3), rs.getLong(4), rs.getLong(5))); }, events.toArray());
        });
        for (GameModels.Draft draft : drafts) for (int i = 0; i < draft.stages().size(); i++) {
            GameModels.Stage stage = draft.stages().get(i);
            if (!stage.type().equals("ROULETTE")) continue;
            var key = new DraftStageKey(draft.id(), stage.id());
            var settings = rouletteSettings.get(key);
            if (settings == null) throw new org.springframework.dao.EmptyResultDataAccessException(1);
            var config = new GameModels.RouletteSettings(settings.seconds(), settings.minBet(), settings.maxBet(),
                rouletteWeights.getOrDefault(key, List.of()), rouletteMultipliers.getOrDefault(key, List.of()));
            draft.stages().set(i, new GameModels.Stage(stage.id(), stage.type(), stage.title(), stage.deckId(), null, null, null, null, config));
        }
        var caseSectors = new java.util.HashMap<DraftStageKey, List<GameModels.CaseSector>>();
        var caseSettings = new java.util.HashMap<DraftStageKey, String>();
        forEventBatches(drafts, "CASE", events -> {
            var placeholders = String.join(",", java.util.Collections.nCopies(events.size(), "?"));
            db.query("SELECT event_id,stage_id,id,title,weight,kind,amount,min_percent,max_percent FROM event_draft_case_sectors WHERE event_id IN (" + placeholders + ") ORDER BY event_id,stage_id,position",
                rs -> { var key = new DraftStageKey(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class));
                    caseSectors.computeIfAbsent(key, ignored -> new ArrayList<>()).add(new GameModels.CaseSector(rs.getObject(3, UUID.class), rs.getString(4), rs.getInt(5), rs.getString(6), rs.getObject(7, Long.class), rs.getObject(8, Integer.class), rs.getObject(9, Integer.class))); },
                events.toArray());
            db.query("SELECT event_id,stage_id,launch_mode FROM event_draft_case_settings WHERE event_id IN (" + placeholders + ")",
                rs -> { caseSettings.put(new DraftStageKey(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class)), rs.getString(3)); },
                events.toArray());
        });
        for (GameModels.Draft draft : drafts) for (int i = 0; i < draft.stages().size(); i++) {
            GameModels.Stage stage = draft.stages().get(i);
            if (!stage.type().equals("CASE")) continue;
            var key = new DraftStageKey(draft.id(), stage.id());
            String launchMode = caseSettings.get(key);
            if (launchMode == null) throw new org.springframework.dao.EmptyResultDataAccessException(1);
            var sectors = caseSectors.getOrDefault(key, List.of());
            draft.stages().set(i, new GameModels.Stage(stage.id(), stage.type(), stage.title(), stage.deckId(), null, null, null, null, null, new GameModels.CaseSettings(launchMode, sectors)));
        }
        return drafts;
    }
}
