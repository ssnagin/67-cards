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

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

@Service
public class GameService {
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
    private final GameVersionWriter versionWriter;

    public GameService(JdbcTemplate db, CardService cards, AccessService access, ObjectMapper json) {
        this.db = db;
        this.versionWriter = new GameVersionWriter(db, cards, access, json);
    }

    public List<Draft> list(Long owner) {
        return db.query(DRAFT_ROWS + " ORDER BY e.updated_at DESC, e.id, s.position", this::readDrafts, owner);
    }

    public Draft get(UUID id, Long owner) {
        return db.query(DRAFT_ROWS + " AND e.id = ? ORDER BY s.position", this::readDrafts, owner, id).stream()
            .findFirst().orElseThrow(() -> new NotFoundException("Мероприятие не найдено"));
    }

    private List<Draft> readDrafts(ResultSet rows) throws SQLException {
        var drafts = new ArrayList<Draft>();
        Draft current = null;
        while (rows.next()) {
            UUID id = rows.getObject("id", UUID.class);
            if (current == null || !current.id().equals(id)) {
                current = new Draft(id, rows.getString("title"), rows.getTimestamp("updated_at").toInstant(),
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
                current.stages().add(new Stage(stageId, type, rows.getString("stage_title"), rows.getString("deck_id"), quiz, market, null));
            }
        }
        var ids = drafts.stream().flatMap(d -> d.stages().stream()).filter(stage -> stage.type().equals("JEOPARDY")).map(Stage::id).toList();
        if (!ids.isEmpty()) {
            String placeholders = String.join(",", java.util.Collections.nCopies(ids.size(), "?"));
            record CategoryRow(UUID event, UUID stage, UUID id, String title, String deck) {}
            var rowsByCategory = db.query("SELECT event_id,stage_id,id,title,deck_id FROM event_draft_jeopardy_categories WHERE stage_id IN (" + placeholders + ") ORDER BY position", (rs, row) -> new CategoryRow(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class), rs.getObject(3, UUID.class), rs.getString(4), rs.getString(5)), ids.toArray());
            record SettingsRow(UUID event, UUID stage, int seconds, Integer penalty, String answerMode, int bonus, String selectionMode, String voteCloseMode) {}
            var settings = db.query("SELECT event_id,stage_id,seconds,wrong_penalty,answer_mode,manual_bonus_percent,selection_mode,vote_close_mode FROM event_draft_jeopardy_settings WHERE stage_id IN (" + placeholders + ")", (rs, row) -> new SettingsRow(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class), rs.getInt(3), rs.getObject(4, Integer.class), rs.getString(5), rs.getInt(6), rs.getString(7), rs.getString(8)), ids.toArray());
            record PriceRow(UUID event, UUID stage, UUID category, GameModels.JeopardyPrice price) {}
            var prices = db.query("SELECT event_id,stage_id,category_id,source_card_id,points FROM event_draft_jeopardy_prices WHERE stage_id IN (" + placeholders + ") ORDER BY source_card_id", (rs, row) -> new PriceRow(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class), rs.getObject(3, UUID.class), new GameModels.JeopardyPrice(rs.getString(4), rs.getInt(5))), ids.toArray());
            for (Draft draft : drafts) for (int i = 0; i < draft.stages().size(); i++) {
                Stage stage = draft.stages().get(i);
                if (!stage.type().equals("JEOPARDY")) continue;
                var categories = rowsByCategory.stream().filter(c -> c.event().equals(draft.id()) && c.stage().equals(stage.id())).map(c -> new GameModels.JeopardyCategory(c.id(), c.title(), c.deck(), prices.stream().filter(p -> p.event().equals(c.event()) && p.stage().equals(c.stage()) && p.category().equals(c.id())).map(PriceRow::price).toList())).toList();
                var config = settings.stream().filter(c -> c.event().equals(draft.id()) && c.stage().equals(stage.id())).findFirst().orElse(new SettingsRow(draft.id(), stage.id(), 30, null, "MANUAL", 100, "HOST", "ALL"));
                draft.stages().set(i, new Stage(stage.id(), stage.type(), stage.title(), stage.deckId(), stage.quiz(), stage.market(), new GameModels.JeopardySettings(categories, config.seconds(), config.penalty(), config.answerMode(), config.bonus(), config.selectionMode(), config.voteCloseMode())));
            }
        }
        for (Draft draft : drafts) for (int i = 0; i < draft.stages().size(); i++) {
            Stage stage = draft.stages().get(i);
            if (!stage.type().equals("AUCTION")) continue;
            var lots = db.query("SELECT id,title,description,reward,start_price,image_id FROM event_draft_auction_lots WHERE event_id=? AND stage_id=? ORDER BY position",
                (rs, row) -> new GameModels.AuctionLot(rs.getObject(1, UUID.class), rs.getString(2), rs.getString(3), rs.getString(4), rs.getLong(5), rs.getObject(6, UUID.class)), draft.id(), stage.id());
            var settings = db.queryForObject("SELECT seconds,minimum_step,extension_seconds,close_mode,step_type,dispute_method,no_bid_action FROM event_draft_auction_settings WHERE event_id=? AND stage_id=?",
                (rs, row) -> new GameModels.AuctionSettings(rs.getInt(1), rs.getInt(2), rs.getInt(3), rs.getString(4), rs.getString(5), rs.getString(6), rs.getString(7), lots), draft.id(), stage.id());
            draft.stages().set(i, new Stage(stage.id(), stage.type(), stage.title(), stage.deckId(), null, null, null, settings));
        }
        for (Draft draft : drafts) for (int i = 0; i < draft.stages().size(); i++) {
            Stage stage = draft.stages().get(i);
            if (!stage.type().equals("ROULETTE")) continue;
            var weights = db.queryForList("SELECT weight FROM event_draft_roulette_sectors WHERE event_id=? AND stage_id=? ORDER BY number", Integer.class, draft.id(), stage.id());
            var multipliers = db.queryForList("SELECT multiplier FROM event_draft_roulette_multipliers WHERE event_id=? AND stage_id=? ORDER BY array_position(ARRAY['NUMBER','RED','BLACK','EVEN','ODD'],kind)", java.math.BigDecimal.class, draft.id(), stage.id());
            var config = db.queryForObject("SELECT seconds,min_bet,max_bet FROM event_draft_roulette_settings WHERE event_id=? AND stage_id=?", (rs, row) -> new GameModels.RouletteSettings(rs.getInt(1), rs.getLong(2), rs.getLong(3), weights, multipliers), draft.id(), stage.id());
            draft.stages().set(i, new Stage(stage.id(), stage.type(), stage.title(), stage.deckId(), null, null, null, null, config));
        }
        for (Draft draft : drafts) for (int i = 0; i < draft.stages().size(); i++) {
            Stage stage = draft.stages().get(i);
            if (!stage.type().equals("CASE")) continue;
            String launchMode = db.queryForObject("SELECT launch_mode FROM event_draft_case_settings WHERE event_id=? AND stage_id=?", String.class, draft.id(), stage.id());
            var sectors = db.query("SELECT id,title,weight,kind,amount,min_percent,max_percent FROM event_draft_case_sectors WHERE event_id=? AND stage_id=? ORDER BY position",
                (rs, row) -> new GameModels.CaseSector(rs.getObject(1, UUID.class), rs.getString(2), rs.getInt(3), rs.getString(4), rs.getObject(5, Long.class), rs.getObject(6, Integer.class), rs.getObject(7, Integer.class)), draft.id(), stage.id());
            draft.stages().set(i, new Stage(stage.id(), stage.type(), stage.title(), stage.deckId(), null, null, null, null, null, new GameModels.CaseSettings(launchMode, sectors)));
        }
        return drafts;
    }

    @Transactional
    public void delete(UUID id, long owner) {
        int removed = db.update("DELETE FROM events WHERE id=? AND owner_id=?", id, owner);
        if (removed == 0) throw new NotFoundException("Игра не найдена");
    }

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
            Draft existing = db.query(DRAFT_ROWS + " AND e.id = ? ORDER BY s.position", this::readDrafts, owner, id)
                .stream().findFirst().orElse(null);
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

    private void saveDynamicBalance(UUID event, GameModels.DynamicBalance settings) {
        db.update("""
            INSERT INTO event_dynamic_balance(event_id,enabled,reduction_enabled,lead_threshold_percent,reduction_faces)
            VALUES (?,?,?,?,?) ON CONFLICT(event_id) DO UPDATE SET enabled=excluded.enabled,
            reduction_enabled=excluded.reduction_enabled, lead_threshold_percent=excluded.lead_threshold_percent, reduction_faces=excluded.reduction_faces
            """, event, settings.enabled(), settings.reductionEnabled(), settings.leadThresholdPercent(), settings.reductionFaces());
        for (int i = 0; i < 3; i++) db.update("""
            INSERT INTO event_rank_modifiers(event_id,position,leader_penalty,trailing_bonus) VALUES (?,?,?,?)
            ON CONFLICT(event_id,position) DO UPDATE SET leader_penalty=excluded.leader_penalty,trailing_bonus=excluded.trailing_bonus
            """, event, i + 1, settings.leaderPenalties().get(i), settings.trailingBonuses().get(i));
    }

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
                for (int i = 0; i < c.sectors().size(); i++) {
                    var s = c.sectors().get(i);
                    db.update("INSERT INTO event_draft_case_sectors(event_id,stage_id,id,position,title,weight,kind,amount,min_percent,max_percent) VALUES (?,?,?,?,?,?,?,?,?,?)",
                        id, stage.id(), s.id(), i, s.title(), s.weight(), s.kind(), s.amount(), s.minPercent(), s.maxPercent());
                }
            } else if (stage.type().equals("ROULETTE")) {
                var r = stage.roulette();
                db.update("INSERT INTO event_draft_roulette_settings VALUES (?,?,?,?,?)", id, stage.id(), r.seconds(), r.minBet(), r.maxBet());
                for (int i = 0; i < 37; i++) db.update("INSERT INTO event_draft_roulette_sectors VALUES (?,?,?,?)", id, stage.id(), i, r.weights().get(i));
                var kinds = List.of("NUMBER", "RED", "BLACK", "EVEN", "ODD");
                for (int i = 0; i < kinds.size(); i++) db.update("INSERT INTO event_draft_roulette_multipliers VALUES (?,?,?,?)", id, stage.id(), kinds.get(i), r.multipliers().get(i));
            } else if (stage.type().equals("AUCTION")) {
                var a = stage.auction();
                db.update("INSERT INTO event_draft_auction_settings (event_id,stage_id,seconds,minimum_step,extension_seconds,close_mode,step_type,dispute_method,no_bid_action) VALUES (?,?,?,?,?,?,?,?,?)",
                    id, stage.id(), a.seconds(), a.minimumStep(), a.extensionSeconds(), a.closeMode(), a.stepType(), a.disputeMethod(), a.noBidAction());
                for (int i = 0; i < a.lots().size(); i++) {
                    var lot = a.lots().get(i);
                    db.update("INSERT INTO event_draft_auction_lots (event_id,stage_id,id,position,title,description,reward,start_price,image_id) VALUES (?,?,?,?,?,?,?,?,?)",
                        id, stage.id(), lot.id(), i, lot.title(), lot.description(), lot.reward(), lot.startPrice(), lot.imageId());
                }
            } else {
                var m = stage.market();
                if (m.videoId() != null && db.queryForObject("SELECT count(*) FROM market_video_assets WHERE event_id=? AND id=?", Integer.class, id, m.videoId()) == 0) throw new IllegalArgumentException("Видео не принадлежит этой игре");
                db.update("INSERT INTO event_draft_market_settings (event_id,stage_id,question,outcome_a,outcome_b,seconds,min_bet,max_bet,allow_change,show_pool,no_winners,no_winners_amount,no_bets,no_bets_amount,image_id,preset_outcome,video_id) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)", id, stage.id(), m.question(), m.outcomeA(), m.outcomeB(), m.seconds(), m.minBet(), m.maxBet(), m.allowChange(), m.showPool(), m.noWinners(), m.noWinnersAmount(), m.noBets(), m.noBetsAmount(), m.imageId(), m.presetOutcome(), m.videoId());
            }
        }
    }

    private void lockDraft(UUID id, Long owner, long expectedRevision) {
        long revision = db.query("SELECT revision FROM events WHERE id = ? AND owner_id = ? FOR UPDATE",
            (rows, row) -> rows.getLong(1), id, owner).stream().findFirst()
            .orElseThrow(() -> new NotFoundException("Мероприятие не найдено"));
        if (revision != expectedRevision) {
            throw new IllegalArgumentException("Черновик уже изменён. Обновите игру и повторите действие");
        }
    }

    @Transactional
    public Draft publish(UUID id, Long owner, long revision) {
        return publish(id, owner, revision, false);
    }

    @Transactional
    public Draft publishFresh(UUID id, Long owner, long revision) {
        return publish(id, owner, revision, true);
    }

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
