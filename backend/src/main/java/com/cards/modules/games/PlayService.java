package com.cards.modules.games;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Supplier;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.JdbcTransactionManager;
import org.springframework.stereotype.Service;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.ObjectMapper;

/** Server-authoritative rounds. Commands take the session row lock; ordinary reads use a snapshot without it. */
@Service
public class PlayService {
    private static final java.security.SecureRandom ROULETTE_RANDOM = new java.security.SecureRandom();
    private static final java.security.SecureRandom CASE_RANDOM = new java.security.SecureRandom();
    private static final java.util.Set<Integer> RED_NUMBERS = java.util.Set.of(1,3,5,7,9,12,14,16,18,19,21,23,25,27,30,32,34,36);
    private final JdbcTemplate db;
    private final ObjectMapper json;
    private final TransactionTemplate readTx;
    private final TransactionTemplate writeTx;
    private PublishedQuestionCache questionCache;

    @org.springframework.beans.factory.annotation.Autowired
    void setQuestionCache(PublishedQuestionCache questionCache) {
        this.questionCache = questionCache;
    }
    public PlayService(JdbcTemplate db, ObjectMapper json) {
        this.db = db;
        this.json = json;
        var dataSource = db.getDataSource();
        if (dataSource == null) {
            readTx = null;
            writeTx = null;
        } else {
            var manager = new JdbcTransactionManager(dataSource);
            readTx = new TransactionTemplate(manager);
            readTx.setReadOnly(true);
            readTx.setIsolationLevel(TransactionDefinition.ISOLATION_REPEATABLE_READ);
            writeTx = new TransactionTemplate(manager);
        }
    }

    /** Read-only requests never wait for the room lock unless a deadline actually needs settling. */
    private <T> T inRead(Supplier<T> action) {
        return readTx == null ? action.get() : readTx.execute(status -> action.get());
    }

    private void settleLocked(UUID session) {
        Runnable settle = () -> {
            Session locked = lock(session);
            if (locked.status().equals("RUNNING")) settleDue(session);
        };
        if (writeTx == null) settle.run();
        else writeTx.executeWithoutResult(status -> settle.run());
    }

    private boolean needsSettlement(UUID session) {
        return Boolean.TRUE.equals(db.queryForObject("""
            SELECT EXISTS (
              SELECT 1 FROM game_sessions s
              JOIN game_rounds r ON r.id=(SELECT r2.id FROM game_rounds r2 WHERE r2.session_id=s.id ORDER BY r2.sequence_no DESC LIMIT 1)
              JOIN event_version_stages st ON st.id=r.stage_id
              WHERE s.id=? AND s.status='RUNNING' AND (
                (r.phase='PREPARING' AND r.opened_at <= clock_timestamp())
                OR (r.phase='BOARD' AND st.type='JEOPARDY' AND EXISTS (
                  SELECT 1 FROM event_version_jeopardy_settings j WHERE j.stage_id=st.id AND j.selection_mode='VOTE' AND j.vote_close_mode='ALL'
                ) AND EXISTS (SELECT 1 FROM game_jeopardy_votes v JOIN session_players p ON p.id=v.player_id WHERE v.round_id=r.id AND p.left_at IS NULL AND p.kicked_at IS NULL)
                AND NOT EXISTS (SELECT 1 FROM session_players p WHERE p.session_id=s.id AND p.left_at IS NULL AND p.kicked_at IS NULL AND NOT EXISTS (SELECT 1 FROM game_jeopardy_votes v WHERE v.round_id=r.id AND v.player_id=p.id)))
                OR (r.phase='OPEN' AND (
                  (st.type='AUCTION' AND r.deadline IS NOT NULL AND r.deadline <= clock_timestamp()
                    AND EXISTS (SELECT 1 FROM event_version_auction_settings c WHERE c.stage_id=r.stage_id AND c.close_mode='TIMED'))
                  OR (st.type='JEOPARDY' AND r.deadline IS NOT NULL AND r.deadline <= clock_timestamp())
                  OR (st.type IN ('QUIZ','MARKET') AND r.question_id IS NULL AND r.deadline IS NOT NULL AND r.deadline <= clock_timestamp())
                  OR (st.type='QUIZ' AND r.question_id IS NOT NULL AND (
                    (r.deadline IS NOT NULL AND r.deadline <= clock_timestamp())
                    OR (SELECT count(*) FROM game_quiz_answers a JOIN session_players p ON p.id=a.player_id WHERE a.round_id=r.id AND p.kicked_at IS NULL AND p.left_at IS NULL)
                       >= (SELECT count(*) FROM session_players p WHERE p.session_id=s.id AND p.kicked_at IS NULL AND p.left_at IS NULL)
                  ))
                ))
              )
            )
            """, Boolean.class, session));
    }

    public record Option(int position, String text) {}
    public record PlayerScore(UUID id, String name, long balance, long change) {}
    public record Adjustment(UUID id, UUID playerId, String playerName, long authorId, long amount, String reason, Instant createdAt) {}
    public record BoardQuestion(UUID id, int points, boolean played) {}
    public record BoardCategory(UUID id, String title, List<BoardQuestion> questions) {}
    public record AuctionLot(UUID id, String title, String description, String reward, long startPrice, UUID imageId) {}
    public record AuctionBid(UUID id, UUID playerId, String playerName, long amount, Instant acceptedAt) {}
    public record AuctionState(UUID roundId, String phase, AuctionLot lot, Long currentBid, UUID leaderId,
                               String leaderName, long minimumBid, Instant opensAt, Instant deadline, String closeMode,
                               UUID winnerId, String winnerName, Long winningBid, UUID viewerId, Long myBid,
                               Long balance, List<AuctionBid> bids, Instant serverNow) {}
    public record JeopardyState(UUID roundId, String phase, List<BoardCategory> categories, UUID respondentId, String respondentName, Object answer, Boolean correct, Integer correctOption, String answerMode, boolean canAnswer, List<Integer> correctOptions, String selectionMode, String voteCloseMode, UUID selectorId, String selectorName, UUID myVote, int votes, int voters, boolean canSelect) {}
    public record ImageRef(String scope, UUID id) {}
    public record AutoAdvance(Integer seconds, int delay) {}
    public record MarketStats(int playersA, int playersB, long amountA, long amountB, boolean visibleToPlayers) {}
    public record MarketVideo(UUID eventId, UUID videoId) {}
    public record View(String status, UUID roundId, String phase, String type, String stageTitle,
                       Object question, List<Option> options, Instant opensAt, Instant deadline, Integer correctOption,
                       Integer chosenOption, long betA, long betB, long betRevisionA, long betRevisionB, Long pool, boolean allowChange,
                       int minBet, int maxBet, List<PlayerScore> scores, Instant serverNow, Long availableBalance, ImageRef image, DynamicBalance.Draw leaderDraw, String answerRule, List<Integer> correctOptions, List<Integer> chosenOptions, MarketStats marketStats, boolean presetOutcomeEnabled, boolean marketVideoAvailable, boolean marketVideoStarted, UUID marketVideoId) {}
    public record RouletteBet(UUID id, String kind, Integer number, long amount) {}
    public record RouletteState(UUID roundId, String phase, Integer result, long minBet, long maxBet, Long availableBalance, Long change, List<RouletteBet> bets, Instant deadline, Instant serverNow) {}
    public record CaseSectorView(UUID id, String title, int weight, String kind, Long amount, Integer minPercent, Integer maxPercent) {}
    /** baseAmount is the sector effect before rank modifiers; change is the final amount written to the score log. */
    public record CaseResult(UUID playerId, String playerName, UUID sectorId, String sectorTitle, String kind, Long amount, Integer minPercent, Integer maxPercent, Integer percent, long baseAmount, long change, long balance) {}
    public record CaseState(UUID roundId, String phase, String launchMode, String stageTitle, List<CaseSectorView> sectors, List<CaseResult> results, CaseResult myResult, Instant opensAt, Instant serverNow) {}
    private record Session(UUID version, String status, Instant expires) {}
    private record Round(UUID id, UUID stageId, UUID questionId, int sequence, String phase, Instant opened, Instant deadline, Integer result) {}
    private record Item(UUID stageId, UUID questionId, String type, int seconds, String title) {}
    private record Market(String question, String a, String b, int min, int max, boolean change, boolean showPool,
                          String noWinners, int noWinnersAmount, String noBets, int noBetsAmount) {}
    private record AuctionConfig(int minimumStep, int extensionSeconds, String closeMode, String stepType) {}

    @Transactional
    public View start(UUID id, long owner) {
        Session session = hostLock(id, owner);
        if (session.status().equals("RUNNING") || session.status().equals("FINISHED")) return view(id, null);
        if (!session.status().equals("LOBBY") || !dbNow().isBefore(session.expires())) throw conflict("Лобби недоступно для запуска");
        var players = activePlayerIds(id);
        if (players.isEmpty()) throw conflict("Для начала игры нужен хотя бы один игрок");
        int initial = db.queryForObject("SELECT initial_balance FROM event_version_game_settings WHERE version_id=?", Integer.class, session.version());
        for (UUID player : players) db.update("INSERT INTO game_score_entries (session_id, player_id, kind, amount) VALUES (?, ?, 'INITIAL', ?) ON CONFLICT DO NOTHING", id, player, initial);
        db.update("UPDATE game_sessions SET status='RUNNING' WHERE id=?", id);
        openNext(id, session.version(), null);
        return view(id, null);
    }

    /** Manual changes are serialized with bets and recorded once per client command. */
    @Transactional
    public View adjust(UUID id, long owner, UUID commandId, UUID playerId, long amount, String reason) {
        Session session = hostLock(id, owner);
        String clean = reason == null ? "" : reason.strip();
        if (amount == 0 || amount < -1_000_000_000L || amount > 1_000_000_000L || clean.isEmpty() || clean.length() > 500) throw conflict("Укажите ненулевую сумму и причину до 500 символов");
        var previous = db.query("SELECT session_id, player_id, author_id, amount, reason FROM game_manual_adjustments WHERE id=?",
            (rs, row) -> new Object[] {rs.getObject(1, UUID.class), rs.getObject(2, UUID.class), rs.getLong(3), rs.getLong(4), rs.getString(5)}, commandId).stream().findFirst();
        if (previous.isPresent()) {
            Object[] saved = previous.get();
            if (!saved[0].equals(id) || !saved[1].equals(playerId) || !saved[2].equals(owner) || !saved[3].equals(amount) || !saved[4].equals(clean)) throw conflict("Идентификатор действия уже использован");
            return view(id, null);
        }
        if (!session.status().equals("RUNNING")) throw conflict("Корректировать баллы можно только во время игры");
        if (!playerIds(id).contains(playerId)) throw conflict("Игрок не найден в этой сессии");
        Round round = current(id);
        long reserved = reserved(id, playerId, round);
        long updated;
        try { updated = Math.addExact(balance(id, playerId), amount); }
        catch (ArithmeticException ex) { throw conflict("Сумма превышает допустимый баланс"); }
        if (reserved > 0 && updated < reserved) throw conflict("Нельзя уменьшить баланс ниже суммы действующих ставок");
        if (round != null && !round.phase().equals("RESULT") && stageType(round).equals("ROULETTE")) {
            java.math.BigDecimal possible = db.queryForObject("SELECT coalesce(sum(b.amount * m.multiplier),0) FROM game_roulette_bets b JOIN event_version_roulette_multipliers m ON m.stage_id=? AND m.kind=b.kind WHERE b.round_id=? AND b.player_id=?", java.math.BigDecimal.class, round.stageId(), round.id(), playerId);
            if (possible.add(java.math.BigDecimal.valueOf(updated)).compareTo(java.math.BigDecimal.valueOf(Long.MAX_VALUE)) > 0) throw conflict("Возможная выплата превышает допустимый баланс");
        }
        db.update("INSERT INTO game_manual_adjustments(id, session_id, player_id, author_id, amount, reason) VALUES (?, ?, ?, ?, ?, ?)", commandId, id, playerId, owner, amount, clean);
        db.update("INSERT INTO game_score_entries(session_id, player_id, round_id, kind, amount) VALUES (?, ?, ?, 'MANUAL', ?)", id, playerId, round == null ? null : round.id(), amount);
        return view(id, null);
    }

    @Transactional
    public List<Adjustment> adjustments(UUID id, long owner) {
        hostLock(id, owner);
        return db.query("SELECT a.id, a.player_id, p.name, a.author_id, a.amount, a.reason, a.created_at FROM game_manual_adjustments a JOIN session_players p ON p.id=a.player_id WHERE a.session_id=? ORDER BY a.created_at, a.id",
            (rs, row) -> new Adjustment(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class), rs.getString(3), rs.getLong(4), rs.getLong(5), rs.getString(6), rs.getTimestamp(7).toInstant()), id);
    }

    public View hostView(UUID id, long owner) {
        Session session = hostSession(id, owner);
        if (session.status().equals("RUNNING") && needsSettlement(id)) settleLocked(id);
        return inRead(() -> view(id, null));
    }

    @Transactional
    public AutoAdvance autoAdvance(UUID id, long owner, Integer seconds, boolean update) {
        return autoAdvance(id, owner, seconds, null, update);
    }

    @Transactional
    public AutoAdvance autoAdvance(UUID id, long owner, Integer seconds, Integer delay, boolean update) {
        Session session = hostLock(id, owner);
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

    public View guestView(UUID id, String token) {
        Session session = session(id, false);
        UUID player = player(id, token);
        if (session.status().equals("CLOSED") || session.status().equals("EXPIRED")) throw new LobbyException(HttpStatus.GONE, "Игра закрыта");
        if (session.status().equals("RUNNING") && needsSettlement(id)) settleLocked(id);
        return inRead(() -> view(id, player));
    }

    public ImageRef hostImage(UUID id, long owner, UUID imageId) {
        Session session = hostSession(id, owner);
        if (session.status().equals("RUNNING") && needsSettlement(id)) settleLocked(id);
        return inRead(() -> requireImage(id, imageId));
    }

    public ImageRef guestImage(UUID id, String token, UUID imageId) {
        Session session = session(id, false);
        player(id, token);
        if (session.status().equals("CLOSED") || session.status().equals("EXPIRED")) throw new LobbyException(HttpStatus.GONE, "Игра закрыта");
        if (session.status().equals("RUNNING") && needsSettlement(id)) settleLocked(id);
        return inRead(() -> requireImage(id, imageId));
    }

    private ImageRef requireImage(UUID sessionId, UUID imageId) {
        ImageRef available = currentImage(sessionId);
        if (available == null || !available.id().equals(imageId)) throw new com.cards.commons.web.NotFoundException("Изображение недоступно");
        return available;
    }

    /** Mirrors the image visibility rules of view() without loading scores, questions or board data. */
    private ImageRef currentImage(UUID sessionId) {
        Session session = session(sessionId, false);
        if (session.status().equals("FINISHED") || session.status().equals("CLOSED") || session.status().equals("EXPIRED")) return null;
        Round round = current(sessionId);
        if (round == null) return null;
        String type = stageType(round);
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

    @Transactional
    public View next(UUID id, long owner, UUID expected) {
        Session session = hostLock(id, owner);
        if (!session.status().equals("RUNNING") && !session.status().equals("FINISHED")) throw conflict("Игра не идёт");
        settleDue(id);
        Round round = current(id);
        // A replay of an already accepted command returns the current state without advancing twice.
        if (round == null || !round.id().equals(expected) || session.status().equals("FINISHED")) return view(id, null);
        if (!round.phase().equals("RESULT")) throw conflict("Сначала завершите текущий раунд");
        openNext(id, session.version(), round);
        return view(id, null);
    }

    @Transactional
    public View resolve(UUID id, long owner, UUID expected, int outcome) {
        Session session = hostLock(id, owner);
        if (!session.status().equals("RUNNING")) throw conflict("Игра не идёт");
        if (outcome != 0 && outcome != 1) throw conflict("Выберите один из исходов");
        settleDue(id);
        Round round = current(id);
        if (round == null || !round.id().equals(expected)) return view(id, null);
        if (round.phase().equals("RESULT")) {
            if (!Objects.equals(round.result(), outcome)) throw conflict("Результат уже зафиксирован");
            return view(id, null);
        }
        if (!round.phase().equals("AWAIT_RESULT")) throw conflict("Дождитесь закрытия ставок");
        if (!stageType(round).equals("MARKET")) throw conflict("Сейчас не рынок прогнозов");
        Integer preset = db.queryForObject("SELECT preset_outcome FROM event_version_market_settings WHERE stage_id=?", Integer.class, round.stageId());
        if (preset != null) throw conflict("Исход задан заранее: используйте раскрытие результата");
        return settleMarket(id, round, outcome);
    }

    @Transactional
    public View revealPresetMarket(UUID id, long owner, UUID expected) {
        Session session = hostLock(id, owner);
        if (!session.status().equals("RUNNING")) throw conflict("Игра не идёт");
        settleDue(id);
        Round round = current(id);
        if (round == null || !round.id().equals(expected) || !stageType(round).equals("MARKET")) throw conflict("Раунд изменился");
        Integer outcome = db.queryForObject("SELECT preset_outcome FROM event_version_market_settings WHERE stage_id=?", Integer.class, round.stageId());
        if (outcome == null) throw conflict("Исход заранее не задан");
        if (round.phase().equals("RESULT")) return view(id, null);
        if (!round.phase().equals("AWAIT_RESULT")) throw conflict("Дождитесь закрытия ставок");
        Boolean hasVideo = db.queryForObject("SELECT video_id IS NOT NULL FROM event_version_market_settings WHERE stage_id=?", Boolean.class, round.stageId());
        if (Boolean.TRUE.equals(hasVideo)) throw conflict("Запустите видео или подтвердите раскрытие без него");
        return settleMarket(id, round, outcome);
    }

    @Transactional
    public View startMarketVideo(UUID id, long owner, UUID expected) {
        if (!"RUNNING".equals(hostLock(id, owner).status())) throw conflict("Игра не идёт");
        settleDue(id);
        Round round = current(id);
        if (round == null || !round.id().equals(expected) || !stageType(round).equals("MARKET")) throw conflict("Раунд изменился");
        if (round.phase().equals("RESULT")) return view(id, null);
        if (!round.phase().equals("AWAIT_RESULT")) throw conflict("Дождитесь закрытия ставок");
        Boolean available = db.queryForObject("SELECT video_id IS NOT NULL AND preset_outcome IS NOT NULL FROM event_version_market_settings WHERE stage_id=?", Boolean.class, round.stageId());
        if (!Boolean.TRUE.equals(available)) throw conflict("Видео или заданный исход отсутствует");
        db.update("INSERT INTO game_market_reveals(round_id) VALUES (?) ON CONFLICT DO NOTHING", round.id());
        return view(id, null);
    }

    @Transactional
    public View finishMarketVideo(UUID id, long owner, UUID expected, boolean skip) {
        if (!"RUNNING".equals(hostLock(id, owner).status())) throw conflict("Игра не идёт");
        Round round = current(id);
        if (round == null || !round.id().equals(expected) || !stageType(round).equals("MARKET")) throw conflict("Раунд изменился");
        if (round.phase().equals("RESULT")) return view(id, null);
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

    public MarketVideo marketVideo(UUID id, long owner, UUID video) {
        Session session = hostSession(id, owner);
        if (!session.status().equals("RUNNING")) throw conflict("Игра не идёт");
        return db.query("SELECT s.event_id, m.video_id FROM game_sessions s JOIN game_rounds r ON r.session_id=s.id JOIN event_version_market_settings m ON m.stage_id=r.stage_id JOIN game_market_reveals v ON v.round_id=r.id WHERE s.id=? AND r.phase='AWAIT_RESULT' AND m.video_id=? AND NOT EXISTS (SELECT 1 FROM game_rounds n WHERE n.session_id=s.id AND n.sequence_no>r.sequence_no)", (rs, row) -> new MarketVideo(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class)), id, video).stream().findFirst().orElseThrow(() -> new com.cards.commons.web.NotFoundException("Видео недоступно"));
    }

    private View settleMarket(UUID id, Round round, int outcome) {
        Market market = market(round.stageId());
        List<EconomyRules.Bet> bets = db.query("SELECT player_id, outcome, amount FROM game_market_bets WHERE round_id=? AND amount > 0", (rs, row) -> new EconomyRules.Bet(rs.getObject(1, UUID.class), rs.getInt(2), rs.getLong(3)), round.id());
        Map<UUID, Long> changes = EconomyRules.market(playerIds(id), bets, outcome, market.noWinners(), market.noWinnersAmount(), market.noBets(), market.noBetsAmount());
        changes.forEach((player, amount) -> score(id, player, round.id(), "MARKET", amount));
        new DynamicBalance(db).draw(id, round.id());
        db.update("UPDATE game_rounds SET phase='RESULT', result=?, result_at=clock_timestamp() WHERE id=?", outcome, round.id());
        return view(id, null);
    }

    @Transactional
    public View closeRound(UUID id, long owner, UUID expected) {
        Session session = hostLock(id, owner);
        if (!session.status().equals("RUNNING")) throw conflict("Игра не идёт");
        Round round = current(id);
        if (round == null || !round.id().equals(expected)) return view(id, null);
        if (stageType(round).equals("AUCTION")) throw conflict("Завершите торги в панели аукциона");
        settleDue(id, true);
        return view(id, null);
    }

    @Transactional
    public void settleTimed(UUID id) {
        // A busy room must not stall processing of other overdue sessions.
        db.execute("SET LOCAL lock_timeout = '250ms'");
        Session session = lock(id);
        if (session.status().equals("RUNNING")) {
            settleDue(id);
            Round round = current(id);
            if (round != null && round.questionId() != null && round.phase().equals("RESULT") && stageType(round).equals("QUIZ")) {
                Boolean due = db.queryForObject("SELECT s.auto_advance_seconds IS NOT NULL AND r.result_at IS NOT NULL AND r.result_at + s.auto_advance_seconds * interval '1 second' <= clock_timestamp() FROM game_sessions s JOIN game_rounds r ON r.session_id=s.id WHERE s.id=? AND r.id=?", Boolean.class, id, round.id());
                if (Boolean.TRUE.equals(due)) openNext(id, session.version(), round);
            }
        }
    }

    @Transactional
    public View answer(UUID id, String token, UUID expected, int option) { return answer(id, token, expected, List.of(option)); }

    @Transactional
    public View answer(UUID id, String token, UUID expected, List<Integer> options) {
        lockRunning(id);
        UUID player = player(id, token);
        settleDue(id);
        Round round = current(id);
        if (round == null || !round.id().equals(expected) || round.questionId() == null || !stageType(round).equals("QUIZ")) throw conflict("Этот вопрос уже завершён");
        List<Integer> selected = normalizeSelection(options);
        var previous = db.query("SELECT coalesce(option_positions, ARRAY[option_position]) FROM game_quiz_answers WHERE round_id=? AND player_id=?", (rs, row) -> java.util.Arrays.asList((Integer[])rs.getArray(1).getArray()), round.id(), player).stream().findFirst().orElse(null);
        if (previous != null) { if (!previous.equals(selected)) throw conflict("Ответ уже принят"); return view(id, player); }
        Instant now = dbNow();
        if (!round.phase().equals("OPEN") || !now.isBefore(round.deadline())) throw conflict("Время ответа истекло");
        boolean correct = checkSelection(round.questionId(), selected);
        db.update("INSERT INTO game_quiz_answers(round_id,player_id,option_position,received_at,option_positions,correct) VALUES (?,?,?,?,?,?)", round.id(), player, selected.getFirst(), Timestamp.from(now), selected.toArray(Integer[]::new), correct);
        settleDue(id);
        return view(id, player);
    }

    private List<Integer> normalizeSelection(List<Integer> options) {
        if (options == null || options.isEmpty() || options.size() > 100 || options.stream().anyMatch(i -> i == null || i < 0)) throw conflict("Выберите вариант ответа");
        var sorted = options.stream().distinct().sorted().toList();
        if (sorted.size() != options.size()) throw conflict("Варианты ответа повторяются");
        return sorted;
    }

    private boolean checkSelection(UUID question, List<Integer> selected) {
        var correct = db.query("SELECT position FROM event_version_options WHERE question_id=? AND correct ORDER BY position", (rs, row) -> rs.getInt(1), question);
        var available = db.query("SELECT position FROM event_version_options WHERE question_id=?", (rs, row) -> rs.getInt(1), question);
        if (!available.containsAll(selected)) throw conflict("Вариант ответа не найден");
        String rule = db.queryForObject("SELECT answer_rule FROM event_version_questions WHERE id=?", String.class, question);
        if ("ANY".equals(rule) && selected.size() != 1) throw conflict("Выберите один вариант");
        return "ALL".equals(rule) ? selected.equals(correct) : correct.contains(selected.getFirst());
    }

    @Transactional
    public View bet(UUID id, String token, UUID expected, int outcome, long amount, long expectedRevision) {
        lockRunning(id);
        UUID player = player(id, token);
        settleDue(id);
        Round round = current(id);
        if (round == null || !round.id().equals(expected) || round.questionId() != null || !stageType(round).equals("MARKET")) throw conflict("Приём ставок закрыт");
        if (outcome < 0 || outcome > 1 || amount < 0 || expectedRevision < 0) throw conflict("Некорректная ставка");
        Market config = market(round.stageId());
        long[] existing = db.query("SELECT amount, revision FROM game_market_bets WHERE round_id=? AND player_id=? AND outcome=?", (rs, row) -> new long[] {rs.getLong(1), rs.getLong(2)}, round.id(), player, outcome).stream().findFirst().orElse(new long[] {0, 0});
        long previous = existing[0];
        if (previous == amount) return view(id, player);
        if (existing[1] != expectedRevision) throw conflict("Ставка изменилась. Проверьте сумму и повторите");
        if (!round.phase().equals("OPEN") || !dbNow().isBefore(round.deadline())) throw conflict("Приём ставок закрыт");
        if (existing[1] != 0 && !config.change()) throw conflict("Изменение ставки отключено");
        if (amount > 0 && (amount < config.min() || amount > config.max())) throw conflict("Ставка вне разрешённых границ");
        long other = db.queryForObject("SELECT coalesce(sum(amount),0) FROM game_market_bets WHERE round_id=? AND player_id=? AND outcome<>?", Long.class, round.id(), player, outcome);
        if (amount > balance(id, player) - other) throw conflict("Недостаточно баллов для ставки");
        db.update("INSERT INTO game_market_bets (round_id,player_id,outcome,amount,revision) VALUES (?, ?, ?, ?, 1) ON CONFLICT (round_id, player_id, outcome) DO UPDATE SET amount=excluded.amount, revision=game_market_bets.revision+1", round.id(), player, outcome, amount);
        return view(id, player);
    }

    private void settleDue(UUID session) { settleDue(session, false); }
    private void settleDue(UUID session, boolean forced) {
        Round round = current(session);
        if (round == null) return;
        if (round.phase().equals("BOARD") && stageType(round).equals("JEOPARDY") && needsSettlement(session)) {
            finishJeopardyVote(session, round);
            return;
        }
        Instant now = dbNow();
        if (round.phase().equals("PREPARING")) {
            if (now.isBefore(round.opened())) return;
            if (stageType(round).equals("CASE")) { settleCase(session, round); return; }
            db.update("UPDATE game_rounds SET phase='OPEN' WHERE id=?", round.id());
            round = current(session);
        }
        if (!round.phase().equals("OPEN")) return;
        if (stageType(round).equals("CASE")) return;
        if (stageType(round).equals("ROULETTE")) {
            if (forced || !now.isBefore(round.deadline())) settleRoulette(session, round);
            return;
        }
        if (stageType(round).equals("AUCTION")) {
            // Host-closed auctions have no deadline and are finished only by an explicit host command.
            AuctionConfig config = auctionConfig(round.stageId());
            if ("TIMED".equals(config.closeMode()) && round.deadline() != null && !now.isBefore(round.deadline())) closeAuctionRound(session, round);
            return;
        }
        if (stageType(round).equals("JEOPARDY")) {
            if (forced || !now.isBefore(round.deadline())) db.update("UPDATE game_rounds SET phase='AWAIT_RESULT' WHERE id=?", round.id());
            return;
        }
        if (round.questionId() == null) {
            if (forced || !now.isBefore(round.deadline())) db.update("UPDATE game_rounds SET phase='AWAIT_RESULT' WHERE id=?", round.id());
            return;
        }
        int answered = db.queryForObject("SELECT count(*)::integer FROM game_quiz_answers a JOIN session_players p ON p.id=a.player_id WHERE a.round_id=? AND p.kicked_at IS NULL AND p.left_at IS NULL", Integer.class, round.id());
        if (!forced && now.isBefore(round.deadline()) && answered < activePlayerIds(session).size()) return;
        record Answer(UUID player, boolean correct, Instant received) {}
        var answers = db.query("SELECT a.player_id, coalesce(a.correct, o.correct), a.received_at FROM game_quiz_answers a JOIN event_version_options o ON o.question_id=? AND o.position=a.option_position WHERE a.round_id=?",
            (rs, row) -> new Answer(rs.getObject(1, UUID.class), rs.getBoolean(2), rs.getTimestamp(3).toInstant()), round.questionId(), round.id());
        int[] values = db.queryForObject("SELECT s.points, q.speed_bonus, q.wrong_penalty FROM event_version_stages s JOIN event_version_quiz_settings q ON q.stage_id=s.id WHERE s.id=?", (rs, row) -> new int[] {rs.getInt(1), rs.getInt(2), rs.getInt(3)}, round.stageId());
        long duration = java.time.Duration.between(round.opened(), round.deadline()).toMillis();
        for (Answer answer : answers) {
            long elapsed = Math.max(0, java.time.Duration.between(round.opened(), answer.received()).toMillis());
            score(session, answer.player(), round.id(), "QUIZ", new DynamicBalance(db).reward(session, round.id(), answer.player(), EconomyRules.quiz(answer.correct(), values[0], values[1], values[2], elapsed, duration)));
        }
        new DynamicBalance(db).draw(session, round.id());
        db.update("UPDATE game_rounds SET phase='RESULT', result_at=clock_timestamp() WHERE id=?", round.id());
    }

    private void openNext(UUID sessionId, UUID version, Round previous) {
        List<Item> items = db.query("""
            SELECT s.id, q.id, s.type, s.seconds, s.title FROM event_version_stages s
            LEFT JOIN event_version_questions q ON q.stage_id=s.id AND s.type='QUIZ'
            WHERE s.version_id=? ORDER BY s.position, q.position
            """, (rs, row) -> new Item(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class), rs.getString(3), rs.getInt(4), rs.getString(5)), version);
        int index = 0;
        if (previous != null && stageType(previous).equals("AUCTION")) {
            var nextLot = db.query("SELECT id FROM event_version_auction_lots l WHERE l.stage_id=? AND NOT EXISTS (SELECT 1 FROM game_auction_rounds ar JOIN game_rounds r ON r.id=ar.round_id WHERE r.session_id=? AND ar.lot_id=l.id) ORDER BY position LIMIT 1", (rs, row) -> rs.getObject(1, UUID.class), previous.stageId(), sessionId).stream().findFirst();
            if (nextLot.isPresent()) { openAuction(sessionId, previous.stageId(), previous.sequence() + 1, nextLot.get()); return; }
        }
        if (previous != null && stageType(previous).equals("JEOPARDY")) {
            int remaining = db.queryForObject("SELECT count(*)::integer FROM event_version_jeopardy_questions q WHERE q.stage_id=? AND NOT EXISTS (SELECT 1 FROM game_rounds r WHERE r.session_id=? AND r.question_id=q.question_id)", Integer.class, previous.stageId(), sessionId);
            if (remaining > 0) { openBoard(sessionId, previous.stageId(), previous.sequence() + 1); return; }
        }
        if (previous != null) {
            index = -1;
            for (int i = 0; i < items.size(); i++) if (items.get(i).stageId().equals(previous.stageId()) && (Objects.equals(items.get(i).questionId(), previous.questionId()) || items.get(i).type().equals("JEOPARDY"))) { index = i + 1; break; }
            if (index < 0) throw new IllegalStateException("Current round is absent from version");
        }
        if (index >= items.size()) { db.update("UPDATE game_sessions SET status='FINISHED' WHERE id=?", sessionId); return; }
        Item item = items.get(index);
        if (item.type().equals("JEOPARDY")) { openBoard(sessionId, item.stageId(), previous == null ? 0 : previous.sequence() + 1); return; }
        if (item.type().equals("AUCTION")) {
            UUID lot = db.queryForObject("SELECT id FROM event_version_auction_lots WHERE stage_id=? ORDER BY position LIMIT 1", UUID.class, item.stageId());
            openAuction(sessionId, item.stageId(), previous == null ? 0 : previous.sequence() + 1, lot);
            return;
        }
        if (item.type().equals("CASE")) {
            openCase(sessionId, item.stageId(), previous == null ? 0 : previous.sequence() + 1);
            return;
        }
        if (item.type().equals("QUIZ") && item.questionId() == null) throw conflict("В викторине нет вопросов");
        // The shared preparation period gives polling clients time to receive the question before the clock begins.
        Instant opens = dbNow().plusSeconds(6);
        UUID roundId = UUID.randomUUID();
        db.update("INSERT INTO game_rounds (id, session_id, stage_id, question_id, sequence_no, phase, opened_at, deadline, result) VALUES (?, ?, ?, ?, ?, 'PREPARING', ?, ?, NULL)", roundId, sessionId, item.stageId(), item.questionId(), previous == null ? 0 : previous.sequence() + 1, Timestamp.from(opens), Timestamp.from(opens.plusSeconds(item.seconds())));
        new DynamicBalance(db).snapshot(sessionId, roundId);
    }

    private View view(UUID sessionId, UUID player) {
        Session session = session(sessionId, false);
        Round round = current(sessionId);
        List<PlayerScore> scores = db.query("""
            SELECT p.id, p.name, coalesce(sum(e.amount),0), coalesce(sum(e.amount) FILTER (WHERE e.round_id=?),0) FROM session_players p
            LEFT JOIN game_score_entries e ON e.session_id=p.session_id AND e.player_id=p.id
            WHERE p.session_id=? AND p.kicked_at IS NULL GROUP BY p.id,p.name,p.seat ORDER BY coalesce(sum(e.amount),0) DESC,p.seat
            """, (rs, row) -> new PlayerScore(rs.getObject(1, UUID.class), rs.getString(2), rs.getLong(3), round != null && round.phase().equals("RESULT") ? rs.getLong(4) : 0), round == null ? null : round.id(), sessionId);
        DynamicBalance.Draw leaderDraw = round != null && round.phase().equals("RESULT") ? new DynamicBalance(db).get(round.id()) : null;
        if (round == null || session.status().equals("FINISHED") || session.status().equals("CLOSED")) return new View(session.status(), null, null, null, null, null, List.of(), null, null, null, null, 0, 0, 0, 0, null, false, 0, 0, scores, dbNow(), player == null ? null : balance(sessionId, player), null, leaderDraw, null, List.of(), List.of(), null, false, false, false, null);
        Item stage = db.queryForObject("SELECT id, type, seconds, title FROM event_version_stages WHERE id=?", (rs, row) -> new Item(rs.getObject(1, UUID.class), round.questionId(), rs.getString(2), rs.getInt(3), rs.getString(4)), round.stageId());
        if (stage.type().equals("JEOPARDY") && round.phase().equals("BOARD")) return new View(session.status(), round.id(), round.phase(), stage.type(), stage.title(), null, List.of(), null, null, null, null, 0, 0, 0, 0, null, false, 0, 0, scores, dbNow(), player == null ? null : balance(sessionId, player), null, leaderDraw, null, List.of(), List.of(), null, false, false, false, null);
        if (stage.type().equals("AUCTION")) {
            ImageRef auctionImage = db.query("""
                SELECT l.image_id, s.event_id FROM game_rounds r
                JOIN game_auction_rounds ar ON ar.round_id=r.id
                JOIN event_version_auction_lots l ON l.stage_id=ar.stage_id AND l.id=ar.lot_id
                JOIN game_sessions s ON s.id=r.session_id
                WHERE r.id=? AND l.image_id IS NOT NULL
                """, (rs, row) -> new ImageRef("events/" + rs.getObject(2, UUID.class), rs.getObject(1, UUID.class)), round.id()).stream().findFirst().orElse(null);
            return new View(session.status(), round.id(), round.phase(), stage.type(), stage.title(), null, List.of(), round.opened(), round.deadline(), null, null, 0, 0, 0, 0, null, false, 0, 0, scores, dbNow(), player == null ? null : balance(sessionId, player), auctionImage, leaderDraw, null, List.of(), List.of(), null, false, false, false, null);
        }
        if (stage.type().equals("CASE")) return new View(session.status(), round.id(), round.phase(), stage.type(), stage.title(), null, List.of(), round.opened(), null, null, null, 0, 0, 0, 0, null, false, 0, 0, scores, dbNow(), player == null ? null : balance(sessionId, player), null, leaderDraw, null, List.of(), List.of(), null, false, false, false, null);
        // The shared countdown is public, but the question is withheld until the start time.
        if (round.phase().equals("PREPARING")) return new View(session.status(), round.id(), round.phase(), stage.type(), stage.title(), null, List.of(), round.opened(), round.deadline(), null, null, 0, 0, 0, 0, null, false, 0, 0, scores, dbNow(), player == null ? null : balance(sessionId, player), null, leaderDraw, null, List.of(), List.of(), null, false, false, false, null);
        if (round.questionId() != null) {
            Supplier<PublishedQuestionCache.Question> loadQuestion = () -> new PublishedQuestionCache.Question(
                db.queryForObject("SELECT question::text FROM event_version_questions WHERE id=?", String.class, round.questionId()),
                db.query("SELECT position, text FROM event_version_options WHERE question_id=? ORDER BY position", (rs, row) -> new Option(rs.getInt(1), rs.getString(2)), round.questionId()),
                db.queryForObject("SELECT answer_rule FROM event_version_questions WHERE id=?", String.class, round.questionId()));
            var question = questionCache == null ? loadQuestion.get() : questionCache.get(round.questionId(), loadQuestion);
            Object blocks = json.readValue(question.blocks(), Object.class);
            List<Option> options = question.options();
            // Oral questions do not disclose the source card’s quiz options to players.
            if (stage.type().equals("JEOPARDY")) options = List.of();
            Integer correct = round.phase().equals("RESULT") ? db.query("SELECT position FROM event_version_options WHERE question_id=? AND correct", (rs, row) -> rs.getInt(1), round.questionId()).stream().findFirst().orElse(null) : null;
            Integer selected = player == null ? null : db.query("SELECT option_position FROM game_quiz_answers WHERE round_id=? AND player_id=?", (rs, row) -> rs.getInt(1), round.id(), player).stream().findFirst().orElse(null);
            // An answer image must never be disclosed before the result is revealed.
            ImageRef image = round.phase().equals("RESULT") ? db.query("SELECT image_id, source_deck_id FROM event_version_questions WHERE id=? AND image_id IS NOT NULL AND source_deck_id IS NOT NULL", (rs, row) -> new ImageRef("decks/" + rs.getString(2), rs.getObject(1, UUID.class)), round.questionId()).stream().findFirst().orElse(null) : null;
            return new View(session.status(), round.id(), round.phase(), stage.type(), stage.title(), blocks, options, round.opened(), round.deadline(), correct, selected, 0, 0, 0, 0, null, false, 0, 0, scores, dbNow(), player == null ? null : balance(sessionId, player), image, leaderDraw, question.answerRule(),
                round.phase().equals("RESULT") ? db.query("SELECT position FROM event_version_options WHERE question_id=? AND correct ORDER BY position", (rs, row) -> rs.getInt(1), round.questionId()) : List.of(),
                player == null ? List.of() : db.query("SELECT coalesce(option_positions, ARRAY[option_position]) FROM game_quiz_answers WHERE round_id=? AND player_id=?", (rs, row) -> java.util.Arrays.asList((Integer[])rs.getArray(1).getArray()), round.id(), player).stream().findFirst().orElse(List.of()), null, false, false, false, null);
        }
        if (stage.type().equals("ROULETTE")) return new View(session.status(), round.id(), round.phase(), stage.type(), stage.title(), null, List.of(), round.opened(), round.deadline(), null, null, 0, 0, 0, 0, null, false, 0, 0, scores, dbNow(), player == null ? null : balance(sessionId, player), null, leaderDraw, null, List.of(), List.of(), null, false, false, false, null);
        Market m = market(stage.stageId());
        // Counts describe accepted positive bets; one player may contribute to both outcomes.
        MarketStats stats = player == null || m.showPool() ? db.queryForObject("""
            SELECT count(*) FILTER (WHERE outcome=0 AND amount>0)::integer,
                   count(*) FILTER (WHERE outcome=1 AND amount>0)::integer,
                   coalesce(sum(amount) FILTER (WHERE outcome=0),0),
                   coalesce(sum(amount) FILTER (WHERE outcome=1),0)
            FROM game_market_bets WHERE round_id=?
            """, (rs, row) -> new MarketStats(rs.getInt(1), rs.getInt(2), rs.getLong(3), rs.getLong(4), m.showPool()), round.id()) : null;
        Long pool = stats == null ? null : stats.amountA() + stats.amountB();
        long[] bets = {0, 0};
        long[] revisions = {0, 0};
        if (player != null) db.query("SELECT outcome, amount, revision FROM game_market_bets WHERE round_id=? AND player_id=?", rs -> { int outcome = rs.getInt(1); bets[outcome] = rs.getLong(2); revisions[outcome] = rs.getLong(3); }, round.id(), player);
        Long available = player == null ? null : balance(sessionId, player) - (round.phase().equals("RESULT") ? 0 : bets[0] + bets[1]);
        ImageRef image = db.query("SELECT m.image_id, s.event_id FROM event_version_market_settings m JOIN game_sessions s ON s.id=? WHERE m.stage_id=? AND m.image_id IS NOT NULL", (rs, row) -> new ImageRef("events/" + rs.getObject(2, UUID.class), rs.getObject(1, UUID.class)), sessionId, round.stageId()).stream().findFirst().orElse(null);
        UUID video = db.queryForObject("SELECT video_id FROM event_version_market_settings WHERE stage_id=?", UUID.class, round.stageId());
        boolean videoStarted = Boolean.TRUE.equals(db.queryForObject("SELECT EXISTS (SELECT 1 FROM game_market_reveals WHERE round_id=?)", Boolean.class, round.id()));
        return new View(session.status(), round.id(), round.phase(), stage.type(), stage.title(), m.question(), List.of(new Option(0, m.a()), new Option(1, m.b())), round.opened(), round.deadline(), round.phase().equals("RESULT") ? round.result() : null, null, bets[0], bets[1], revisions[0], revisions[1], pool, m.change(), m.min(), m.max(), scores, dbNow(), available, image, leaderDraw, null, List.of(), List.of(), stats, Boolean.TRUE.equals(db.queryForObject("SELECT preset_outcome IS NOT NULL FROM event_version_market_settings WHERE stage_id=?", Boolean.class, round.stageId())), video != null, videoStarted, player == null && videoStarted ? video : null);
    }

    @Transactional
    public RouletteState rouletteHost(UUID id, long owner) { hostLock(id, owner); settleDue(id); return rouletteState(id, null); }
    @Transactional
    public RouletteState rouletteGuest(UUID id, String token) { lockRunning(id); UUID player = player(id, token); settleDue(id); return rouletteState(id, player); }
    private RouletteState rouletteState(UUID id, UUID player) {
        Round round = current(id);
        if (round == null || !stageType(round).equals("ROULETTE")) throw conflict("Сейчас не рулетка");
        long[] limits = db.queryForObject("SELECT min_bet,max_bet FROM event_version_roulette_settings WHERE stage_id=?", (rs, row) -> new long[]{rs.getLong(1),rs.getLong(2)}, round.stageId());
        var bets = player == null ? List.<RouletteBet>of() : db.query("SELECT id,kind,number,amount FROM game_roulette_bets WHERE round_id=? AND player_id=? ORDER BY id", (rs, row) -> new RouletteBet(rs.getObject(1, UUID.class),rs.getString(2),rs.getObject(3, Integer.class),rs.getLong(4)), round.id(), player);
        long reserved = bets.stream().mapToLong(RouletteBet::amount).sum();
        Long available = player == null ? null : balance(id, player) - (round.phase().equals("RESULT") ? 0 : reserved);
        Long change = player == null || !round.phase().equals("RESULT") ? null : db.query("SELECT amount FROM game_score_entries WHERE round_id=? AND player_id=? AND kind='ROULETTE'", (rs, row) -> rs.getLong(1), round.id(), player).stream().findFirst().orElse(0L);
        return new RouletteState(round.id(),round.phase(),round.result(),limits[0],limits[1],available,change,bets,round.deadline(),dbNow());
    }
    @Transactional
    public RouletteState rouletteBet(UUID id, String token, UUID roundId, UUID commandId, String kind, Integer number, long amount) {
        lockRunning(id); UUID player = player(id, token); settleDue(id); Round round = current(id);
        if (round == null || !round.id().equals(roundId) || !stageType(round).equals("ROULETTE")) throw conflict("Раунд изменился");
        var previous = db.query("SELECT player_id,kind,number,amount FROM game_roulette_bets WHERE id=? AND round_id=?", (rs, row) -> new Object[]{rs.getObject(1, UUID.class),rs.getString(2),rs.getObject(3, Integer.class),rs.getLong(4)}, commandId, roundId).stream().findFirst().orElse(null);
        if (previous != null) {
            if (!player.equals(previous[0]) || !Objects.equals(kind,previous[1]) || !Objects.equals(number,previous[2]) || !Objects.equals(amount,previous[3])) throw conflict("Идентификатор ставки уже использован");
            return rouletteState(id, player);
        }
        if (db.queryForObject("SELECT count(*)::integer FROM game_roulette_bets WHERE id=?", Integer.class, commandId) > 0) throw conflict("Идентификатор ставки уже использован");
        if (!round.phase().equals("OPEN") || !dbNow().isBefore(round.deadline())) throw conflict("Приём ставок закрыт");
        if (!List.of("NUMBER","RED","BLACK","EVEN","ODD").contains(kind) || (kind.equals("NUMBER") ? number == null || number < 0 || number > 36 : number != null)) throw conflict("Выберите ставку");
        long[] limits = db.queryForObject("SELECT min_bet,max_bet FROM event_version_roulette_settings WHERE stage_id=?", (rs, row) -> new long[]{rs.getLong(1),rs.getLong(2)}, round.stageId());
        if (amount < limits[0] || amount > limits[1]) throw conflict("Ставка вне разрешённых границ");
        int count = db.queryForObject("SELECT count(*)::integer FROM game_roulette_bets WHERE round_id=? AND player_id=?", Integer.class, roundId, player);
        if (count >= 100) throw conflict("Достигнут предел ставок на этот раунд");
        long reserved = db.queryForObject("SELECT coalesce(sum(amount),0) FROM game_roulette_bets WHERE round_id=? AND player_id=?", Long.class, roundId, player);
        long currentBalance = balance(id, player);
        if (amount > currentBalance - reserved) throw conflict("Недостаточно баллов");
        // Bound even the sum of all possible payouts before accepting the stake.
        java.math.BigDecimal possiblePayout = db.queryForObject("SELECT coalesce(sum(b.amount * m.multiplier),0) FROM game_roulette_bets b JOIN event_version_roulette_multipliers m ON m.stage_id=? AND m.kind=b.kind WHERE b.round_id=? AND b.player_id=?", java.math.BigDecimal.class, round.stageId(), roundId, player);
        java.math.BigDecimal multiplier = db.queryForObject("SELECT multiplier FROM event_version_roulette_multipliers WHERE stage_id=? AND kind=?", java.math.BigDecimal.class, round.stageId(), kind);
        if (possiblePayout.add(java.math.BigDecimal.valueOf(amount).multiply(multiplier)).add(java.math.BigDecimal.valueOf(currentBalance)).compareTo(java.math.BigDecimal.valueOf(Long.MAX_VALUE)) > 0) throw conflict("Возможная выплата превышает допустимый баланс");
        int inserted = db.update("INSERT INTO game_roulette_bets(id,round_id,player_id,kind,number,amount) VALUES (?,?,?,?,?,?) ON CONFLICT (id) DO NOTHING", commandId,roundId,player,kind,number,amount);
        if (inserted == 0) throw conflict("Идентификатор ставки уже использован");
        return rouletteState(id, player);
    }
    private void settleRoulette(UUID session, Round round) {
        var weights = db.queryForList("SELECT weight FROM event_version_roulette_sectors WHERE stage_id=? ORDER BY number", Integer.class, round.stageId());
        long total = weights.stream().mapToLong(Integer::longValue).sum();
        if (weights.size() != 37 || total <= 0) throw new IllegalStateException("Invalid roulette weights");
        long draw = ROULETTE_RANDOM.nextLong(total); int winner = 0;
        for (int n = 0; n < weights.size(); n++) { draw -= weights.get(n); if (draw < 0) { winner = n; break; } }
        final int result = winner;
        var multipliers = new java.util.HashMap<String,java.math.BigDecimal>();
        db.query("SELECT kind,multiplier FROM event_version_roulette_multipliers WHERE stage_id=?", rs -> { multipliers.put(rs.getString(1),rs.getBigDecimal(2)); }, round.stageId());
        var changes = new java.util.HashMap<UUID,Long>();
        db.query("SELECT player_id,kind,number,amount FROM game_roulette_bets WHERE round_id=?", rs -> {
            UUID player = rs.getObject(1, UUID.class); String kind = rs.getString(2); Integer number = rs.getObject(3, Integer.class); long amount = rs.getLong(4);
            boolean wins = switch (kind) { case "NUMBER" -> Objects.equals(number,result); case "RED" -> RED_NUMBERS.contains(result); case "BLACK" -> result != 0 && !RED_NUMBERS.contains(result); case "EVEN" -> result != 0 && result % 2 == 0; case "ODD" -> result % 2 == 1; default -> false; };
            changes.merge(player, wins ? java.math.BigDecimal.valueOf(amount).multiply(multipliers.get(kind)).setScale(0, java.math.RoundingMode.FLOOR).longValueExact() - amount : -amount, Math::addExact);
        }, round.id());
        changes.forEach((player, amount) -> score(session, player, round.id(), "ROULETTE", amount));
        new DynamicBalance(db).draw(session, round.id());
        db.update("UPDATE game_rounds SET phase='RESULT', result=?, result_at=clock_timestamp() WHERE id=?", result, round.id());
    }

    private String stageType(Round round) { return db.queryForObject("SELECT type FROM event_version_stages WHERE id=?", String.class, round.stageId()); }
    private AuctionConfig auctionConfig(UUID stage) {
        return db.queryForObject("SELECT minimum_step,extension_seconds,close_mode,step_type FROM event_version_auction_settings WHERE stage_id=?",
            (rs, row) -> new AuctionConfig(rs.getInt(1), rs.getInt(2), rs.getString(3), rs.getString(4)), stage);
    }

    /** AUTO keeps the shared six-second countdown and reveals the stored roll by itself; HOST waits for spinCase. */
    private void openCase(UUID session, UUID stage, int sequence) {
        String launchMode = db.queryForObject("SELECT launch_mode FROM event_version_case_settings WHERE stage_id=?", String.class, stage);
        Instant now = dbNow();
        Instant opens = now.plusSeconds(6);
        UUID roundId = UUID.randomUUID();
        if ("HOST".equals(launchMode)) {
            db.update("INSERT INTO game_rounds(id,session_id,stage_id,sequence_no,phase,opened_at,deadline) VALUES (?,?,?,?,'AWAIT_RESULT',?,?)", roundId, session, stage, sequence, Timestamp.from(now), Timestamp.from(now));
        } else {
            db.update("INSERT INTO game_rounds(id,session_id,stage_id,sequence_no,phase,opened_at,deadline) VALUES (?,?,?,?,'PREPARING',?,?)", roundId, session, stage, sequence, Timestamp.from(opens), Timestamp.from(opens));
        }
        new DynamicBalance(db).snapshot(session, roundId);
    }

    /** Every active player gets an independent weighted roll, then the positive result goes through rank modifiers. */
    private void settleCase(UUID session, Round round) {
        record Sector(UUID id, String title, int weight, String kind, Long amount, Integer minPercent, Integer maxPercent) {}
        var sectors = db.query("SELECT id,title,weight,kind,amount,min_percent,max_percent FROM event_version_case_sectors WHERE stage_id=? ORDER BY position",
            (rs, row) -> new Sector(rs.getObject(1, UUID.class), rs.getString(2), rs.getInt(3), rs.getString(4), rs.getObject(5, Long.class), rs.getObject(6, Integer.class), rs.getObject(7, Integer.class)), round.stageId());
        long total = sectors.stream().mapToLong(Sector::weight).sum();
        if (sectors.isEmpty() || total <= 0) throw new IllegalStateException("Invalid case sector weights");
        var weights = sectors.stream().map(Sector::weight).toList();
        var dynamic = new DynamicBalance(db);
        for (UUID player : activePlayerIds(session)) {
            Sector sector = sectors.get(CaseRules.pick(CASE_RANDOM.nextLong(total), weights));
            Integer percent = null;
            long base;
            if ("PERCENT".equals(sector.kind())) {
                percent = CaseRules.percent(sector.minPercent(), sector.maxPercent(), CASE_RANDOM.nextInt(sector.maxPercent() - sector.minPercent() + 1));
                base = CaseRules.percentDelta(balance(session, player), percent);
            } else {
                base = sector.amount();
            }
            long change = dynamic.reward(session, round.id(), player, base);
            int inserted = db.update("INSERT INTO game_case_results(round_id,player_id,sector_id,percent,base_amount,amount) VALUES (?,?,?,?,?,?) ON CONFLICT DO NOTHING", round.id(), player, sector.id(), percent, base, change);
            if (inserted == 1) score(session, player, round.id(), "CASE", change);
        }
        dynamic.draw(session, round.id());
        db.update("UPDATE game_rounds SET phase='RESULT', result_at=clock_timestamp() WHERE id=?", round.id());
    }

    public CaseState caseHost(UUID id, long owner) {
        Session session = hostSession(id, owner);
        if (session.status().equals("RUNNING") && needsSettlement(id)) settleLocked(id);
        return inRead(() -> caseState(id, null));
    }

    public CaseState caseGuest(UUID id, String token) {
        Session session = session(id, false);
        if (!session.status().equals("RUNNING")) throw conflict("Игра не идёт");
        UUID player = player(id, token);
        if (needsSettlement(id)) settleLocked(id);
        return inRead(() -> caseState(id, player));
    }

    @Transactional
    public CaseState spinCase(UUID id, long owner, UUID expected) {
        Session session = hostLock(id, owner);
        if (!session.status().equals("RUNNING")) throw conflict("Игра не идёт");
        Round round = current(id);
        if (round == null || !stageType(round).equals("CASE")) throw conflict("Сейчас не кейс");
        if (!round.id().equals(expected)) throw conflict("Раунд изменился");
        if (round.phase().equals("RESULT")) return caseState(id, null);
        String launchMode = db.queryForObject("SELECT launch_mode FROM event_version_case_settings WHERE stage_id=?", String.class, round.stageId());
        if (!"HOST".equals(launchMode)) throw conflict("Кейс запускается автоматически");
        if (!round.phase().equals("AWAIT_RESULT")) throw conflict("Дождитесь запуска кейса");
        settleCase(id, round);
        return caseState(id, null);
    }

    private CaseState caseState(UUID session, UUID viewer) {
        Round round = current(session);
        if (round == null || !stageType(round).equals("CASE")) throw conflict("Сейчас не кейс");
        String launchMode = db.queryForObject("SELECT launch_mode FROM event_version_case_settings WHERE stage_id=?", String.class, round.stageId());
        String title = db.queryForObject("SELECT title FROM event_version_stages WHERE id=?", String.class, round.stageId());
        var sectors = db.query("SELECT id,title,weight,kind,amount,min_percent,max_percent FROM event_version_case_sectors WHERE stage_id=? ORDER BY position",
            (rs, row) -> new CaseSectorView(rs.getObject(1, UUID.class), rs.getString(2), rs.getInt(3), rs.getString(4), rs.getObject(5, Long.class), rs.getObject(6, Integer.class), rs.getObject(7, Integer.class)), round.stageId());
        List<CaseResult> results = List.of();
        CaseResult myResult = null;
        if (round.phase().equals("RESULT")) {
            String sql = """
                SELECT r.player_id, p.name, r.sector_id, s.title, s.kind, s.amount, s.min_percent, s.max_percent, r.percent, r.base_amount, r.amount
                FROM game_case_results r
                JOIN session_players p ON p.id=r.player_id
                JOIN event_version_case_sectors s ON s.id=r.sector_id
                WHERE r.round_id=?
                """ + (viewer == null ? "" : " AND r.player_id=?") + " ORDER BY p.seat";
            Object[] args = viewer == null ? new Object[]{round.id()} : new Object[]{round.id(), viewer};
            var rows = db.query(sql, (rs, row) -> {
                UUID playerId = rs.getObject(1, UUID.class);
                return new CaseResult(playerId, rs.getString(2), rs.getObject(3, UUID.class), rs.getString(4), rs.getString(5), rs.getObject(6, Long.class), rs.getObject(7, Integer.class), rs.getObject(8, Integer.class), rs.getObject(9, Integer.class), rs.getLong(10), rs.getLong(11), balance(session, playerId));
            }, args);
            if (viewer == null) results = rows;
            else myResult = rows.stream().findFirst().orElse(null);
        }
        return new CaseState(round.id(), round.phase(), launchMode, title, sectors, results, myResult, round.opened(), dbNow());
    }

    private void openAuction(UUID session, UUID stage, int sequence, UUID lot) {
        Instant opens = dbNow().plusSeconds(6);
        int seconds = db.queryForObject("SELECT seconds FROM event_version_stages WHERE id=?", Integer.class, stage);
        AuctionConfig config = auctionConfig(stage);
        Timestamp deadline = "TIMED".equals(config.closeMode()) ? Timestamp.from(opens.plusSeconds(seconds)) : null;
        UUID round = UUID.randomUUID();
        db.update("INSERT INTO game_rounds(id,session_id,stage_id,sequence_no,phase,opened_at,deadline) VALUES (?,?,?,?,'PREPARING',?,?)", round, session, stage, sequence, Timestamp.from(opens), deadline);
        db.update("INSERT INTO game_auction_rounds(round_id,stage_id,lot_id) VALUES (?,?,?)", round, stage, lot);
    }

    public AuctionState auctionHost(UUID session, long owner) {
        Session opened = hostSession(session, owner);
        if (opened.status().equals("RUNNING") && needsSettlement(session)) settleLocked(session);
        return inRead(() -> auctionState(session, null));
    }

    public AuctionState auctionGuest(UUID session, String token) {
        Session opened = session(session, false);
        if (!opened.status().equals("RUNNING")) throw conflict("Игра не идёт");
        UUID playerId = player(session, token);
        if (needsSettlement(session)) settleLocked(session);
        return inRead(() -> auctionState(session, playerId));
    }

    @Transactional
    public AuctionState auctionBid(UUID session, String token, UUID roundId, UUID commandId, long amount) {
        lockRunning(session);
        UUID playerId = player(session, token);
        var existing = db.query("SELECT r.session_id,b.round_id,b.player_id,b.amount FROM game_auction_bids b JOIN game_rounds r ON r.id=b.round_id WHERE b.id=?", (rs, row) -> new Object[]{rs.getObject(1,UUID.class),rs.getObject(2,UUID.class),rs.getObject(3,UUID.class),rs.getLong(4)}, commandId).stream().findFirst();
        if (existing.isPresent()) {
            var old = existing.get();
            if (!old[0].equals(session) || !old[1].equals(roundId) || !old[2].equals(playerId) || !old[3].equals(amount)) throw conflict("Идентификатор ставки уже использован");
            return auctionState(session, playerId);
        }
        settleDue(session);
        Round round = current(session);
        if (round == null || !round.id().equals(roundId) || !stageType(round).equals("AUCTION") || !round.phase().equals("OPEN")) throw conflict("Торги закрыты");
        AuctionConfig config = auctionConfig(round.stageId());
        Instant now = dbNow();
        if ("TIMED".equals(config.closeMode()) && (round.deadline() == null || !now.isBefore(round.deadline()))) throw conflict("Торги закрыты");
        AuctionState state = auctionState(session, playerId);
        if (amount < state.minimumBid()) throw conflict("Ставка ниже минимальной следующей ставки");
        if (amount > state.balance()) throw conflict("Недостаточно баллов для ставки");
        db.update("INSERT INTO game_auction_bids(id,round_id,player_id,amount) VALUES (?,?,?,?)", commandId, roundId, playerId, amount);
        Instant extended = AuctionRules.extendedDeadline(now, round.deadline(), config.extensionSeconds(), config.closeMode());
        if (extended != null && !extended.equals(round.deadline())) db.update("UPDATE game_rounds SET deadline=? WHERE id=?", Timestamp.from(extended), roundId);
        return auctionState(session, playerId);
    }

    @Transactional
    public AuctionState auctionClose(UUID session, long owner, UUID expected) {
        Session locked = hostLock(session, owner);
        if (!locked.status().equals("RUNNING")) throw conflict("Игра не идёт");
        Round round = current(session);
        if (round == null || !round.id().equals(expected) || !stageType(round).equals("AUCTION")) throw conflict("Раунд изменился");
        if (round.phase().equals("RESULT")) return auctionState(session, null);
        if (!round.phase().equals("OPEN")) throw conflict("Торги пока не открыты");
        closeAuctionRound(session, round);
        return auctionState(session, null);
    }

    private void closeAuctionRound(UUID session, Round round) {
        // The highest accepted bid of an active participant always wins and sets the payment.
        AuctionBid selected = topActiveBid(round.id());
        if (selected != null) {
            if (balance(session, selected.playerId()) < selected.amount()) throw conflict("У победителя недостаточно баллов для оплаты лота");
            score(session, selected.playerId(), round.id(), "AUCTION", -selected.amount());
            db.update("UPDATE game_auction_rounds SET winner_id=?,winning_bid=? WHERE round_id=?", selected.playerId(), selected.amount(), round.id());
        }
        db.update("UPDATE game_rounds SET phase='RESULT',result_at=clock_timestamp() WHERE id=?", round.id());
    }

    private AuctionBid topActiveBid(UUID roundId) {
        return activeBids(roundId).stream().findFirst().orElse(null);
    }

    private List<AuctionBid> activeBids(UUID roundId) {
        return db.query("""
            SELECT b.id,b.player_id,p.name,b.amount,b.accepted_at FROM game_auction_bids b
            JOIN session_players p ON p.id=b.player_id
            WHERE b.round_id=? AND p.left_at IS NULL AND p.kicked_at IS NULL
            ORDER BY b.amount DESC,b.accepted_at,b.id
            """, (rs, row) -> new AuctionBid(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class), rs.getString(3), rs.getLong(4), rs.getTimestamp(5).toInstant()), roundId);
    }

    private AuctionState auctionState(UUID session, UUID viewer) {
        Round round = current(session);
        if (round == null || !stageType(round).equals("AUCTION")) throw conflict("Сейчас не аукцион");
        AuctionLot lot = db.queryForObject("""
            SELECT l.id,l.title,l.description,l.reward,l.start_price,l.image_id
            FROM game_auction_rounds ar JOIN event_version_auction_lots l ON l.stage_id=ar.stage_id AND l.id=ar.lot_id
            WHERE ar.round_id=?
            """, (rs, row) -> new AuctionLot(rs.getObject(1, UUID.class), rs.getString(2), rs.getString(3), rs.getString(4), rs.getLong(5), rs.getObject(6, UUID.class)), round.id());
        AuctionConfig config = auctionConfig(round.stageId());
        List<AuctionBid> bids = activeBids(round.id());
        AuctionBid top = bids.isEmpty() ? null : bids.getFirst();
        int accepted = db.queryForObject("SELECT count(*)::integer FROM game_auction_bids WHERE round_id=?", Integer.class, round.id());
        long minimum = AuctionRules.minimumBid(lot.startPrice(), top == null ? null : top.amount(), accepted, config.minimumStep(), config.stepType());
        record Winner(UUID id, String name, Long bid) {}
        var winner = db.query("SELECT ar.winner_id,w.name,ar.winning_bid FROM game_auction_rounds ar LEFT JOIN session_players w ON w.id=ar.winner_id WHERE ar.round_id=?",
            (rs, row) -> new Winner(rs.getObject(1, UUID.class), rs.getString(2), rs.getObject(3, Long.class)), round.id()).stream().findFirst().orElse(new Winner(null, null, null));
        Long myBid = null;
        Long viewerBalance = null;
        if (viewer != null) {
            viewerBalance = balance(session, viewer);
            myBid = db.query("SELECT amount FROM game_auction_bids WHERE round_id=? AND player_id=? ORDER BY amount DESC LIMIT 1", (rs, row) -> rs.getLong(1), round.id(), viewer).stream().findFirst().orElse(null);
        }
        return new AuctionState(round.id(), round.phase(), lot, top == null ? null : top.amount(),
            top == null ? null : top.playerId(), top == null ? null : top.playerName(), minimum,
            round.opened(), round.deadline(), config.closeMode(), winner.id(), winner.name(), winner.bid(),
            viewer, myBid, viewerBalance, viewer == null ? bids : List.of(), dbNow());
    }

    /** Market bets reserve the whole balance until the outcome is known; an auction reserves only the leading bid. */
    private long reserved(UUID session, UUID player, Round round) {
        if (round == null || round.phase().equals("RESULT")) return 0;
        if (stageType(round).equals("ROULETTE")) return db.queryForObject("SELECT coalesce(sum(amount),0) FROM game_roulette_bets WHERE round_id=? AND player_id=?", Long.class, round.id(), player);
        if (stageType(round).equals("AUCTION")) {
            AuctionBid top = topActiveBid(round.id());
            return top != null && top.playerId().equals(player) ? top.amount() : 0;
        }
        return db.queryForObject("SELECT coalesce(sum(amount),0) FROM game_market_bets WHERE round_id=? AND player_id=?", Long.class, round.id(), player);
    }
    private void openBoard(UUID session, UUID stage, int sequence) {
        Instant now = dbNow();
        db.update("INSERT INTO game_rounds(id,session_id,stage_id,sequence_no,phase,opened_at,deadline) VALUES (?, ?, ?, ?, 'BOARD', ?, ?)", UUID.randomUUID(), session, stage, sequence, Timestamp.from(now), Timestamp.from(now));
    }
    @Transactional
    public View selectJeopardy(UUID id, long owner, UUID expected, UUID question) {
        Session session = hostLock(id, owner);
        if (!session.status().equals("RUNNING")) throw conflict("Игра не идёт");
        Round round = current(id);
        if (round == null || !round.id().equals(expected) || !stageType(round).equals("JEOPARDY")) throw conflict("Поле изменилось");
        if (!"HOST".equals(selectionMode(round))) throw conflict("Вопрос выбирают игроки");
        return chooseJeopardy(id, round, question, null);
    }
    private String selectionMode(Round round) {
        return db.query("SELECT selection_mode FROM event_version_jeopardy_settings WHERE stage_id=?", (rs, row) -> rs.getString(1), round.stageId()).stream().findFirst().orElse("HOST");
    }
    private UUID nextSelector(UUID session, Round round) {
        Integer previousSeat = db.query("SELECT p.seat FROM game_jeopardy_selectors s JOIN game_rounds r ON r.id=s.round_id JOIN session_players p ON p.id=s.player_id WHERE r.session_id=? AND r.stage_id=? AND r.sequence_no<? ORDER BY r.sequence_no DESC LIMIT 1", (rs, row) -> rs.getInt(1), session, round.stageId(), round.sequence()).stream().findFirst().orElse(0);
        return db.query("SELECT id FROM session_players WHERE session_id=? AND left_at IS NULL AND kicked_at IS NULL ORDER BY CASE WHEN seat>? THEN 0 ELSE 1 END, seat LIMIT 1", (rs, row) -> rs.getObject(1, UUID.class), session, previousSeat).stream().findFirst().orElse(null);
    }
    private View chooseJeopardy(UUID id, Round round, UUID question, UUID selector) {
        if (Objects.equals(round.questionId(), question)) return view(id, null);
        if (!round.phase().equals("BOARD")) throw conflict("Вопрос уже выбран");
        int found = db.queryForObject("SELECT count(*)::integer FROM event_version_jeopardy_questions q WHERE q.stage_id=? AND q.question_id=? AND NOT EXISTS (SELECT 1 FROM game_rounds r WHERE r.session_id=? AND r.question_id=q.question_id)", Integer.class, round.stageId(), question, id);
        if (found == 0) throw conflict("Вопрос недоступен");
        int seconds = db.queryForObject("SELECT seconds FROM event_version_stages WHERE id=?", Integer.class, round.stageId());
        Instant opens = dbNow().plusSeconds(6);
        db.update("UPDATE game_rounds SET question_id=?, phase='PREPARING', opened_at=?, deadline=? WHERE id=?", question, Timestamp.from(opens), Timestamp.from(opens.plusSeconds(seconds)), round.id());
        if (selector != null) db.update("INSERT INTO game_jeopardy_selectors(round_id,player_id) VALUES (?,?)", round.id(), selector);
        new DynamicBalance(db).snapshot(id, round.id());
        return view(id, null);
    }
    @Transactional
    public View selectJeopardyPlayer(UUID id, String token, UUID expected, UUID question) {
        lockRunning(id);
        UUID voter = player(id, token);
        Round round = current(id);
        if (round == null || !round.id().equals(expected) || !stageType(round).equals("JEOPARDY")) throw conflict("Поле изменилось");
        if (!"BOARD".equals(round.phase())) {
            boolean accepted = Boolean.TRUE.equals(db.queryForObject("SELECT EXISTS (SELECT 1 FROM game_jeopardy_votes WHERE round_id=? AND player_id=? AND question_id=?) OR EXISTS (SELECT 1 FROM game_jeopardy_selectors WHERE round_id=? AND player_id=? AND ?=?)", Boolean.class, round.id(), voter, question, round.id(), voter, question, round.questionId()));
            if (accepted) return view(id, voter);
            throw conflict("Поле изменилось");
        }
        String mode = selectionMode(round);
        if ("ROUND_ROBIN".equals(mode)) {
            if (!voter.equals(nextSelector(id, round))) throw conflict("Сейчас выбирает другой игрок");
            chooseJeopardy(id, round, question, voter);
        } else if ("VOTE".equals(mode)) {
            int valid = db.queryForObject("SELECT count(*)::integer FROM event_version_jeopardy_questions q WHERE q.stage_id=? AND q.question_id=? AND NOT EXISTS (SELECT 1 FROM game_rounds r WHERE r.session_id=? AND r.question_id=q.question_id)", Integer.class, round.stageId(), question, id);
            if (valid == 0) throw conflict("Вопрос недоступен");
            db.update("INSERT INTO game_jeopardy_votes(round_id,player_id,question_id) VALUES (?,?,?) ON CONFLICT (round_id,player_id) DO NOTHING", round.id(), voter, question);
            UUID recorded = db.queryForObject("SELECT question_id FROM game_jeopardy_votes WHERE round_id=? AND player_id=?", UUID.class, round.id(), voter);
            if (!question.equals(recorded)) throw conflict("Ваш голос уже принят");
            String closeMode = db.queryForObject("SELECT vote_close_mode FROM event_version_jeopardy_settings WHERE stage_id=?", String.class, round.stageId());
            int remaining = db.queryForObject("SELECT count(*)::integer FROM session_players p WHERE p.session_id=? AND p.left_at IS NULL AND p.kicked_at IS NULL AND NOT EXISTS (SELECT 1 FROM game_jeopardy_votes v WHERE v.round_id=? AND v.player_id=p.id)", Integer.class, id, round.id());
            if ("ALL".equals(closeMode) && remaining == 0) finishJeopardyVote(id, round);
        } else throw conflict("Вопрос выбирает ведущий");
        return view(id, voter);
    }
    @Transactional
    public View closeJeopardyVote(UUID id, long owner, UUID expected) {
        if (!"RUNNING".equals(hostLock(id, owner).status())) throw conflict("Игра не идёт");
        Round round = current(id);
        if (round == null || !round.id().equals(expected) || !"BOARD".equals(round.phase()) || !"VOTE".equals(selectionMode(round))) throw conflict("Голосование уже завершено");
        finishJeopardyVote(id, round);
        return view(id, null);
    }
    private void finishJeopardyVote(UUID id, Round round) {
        // The random winner is selected once while holding the room lock.
        UUID winner = db.query("SELECT v.question_id FROM game_jeopardy_votes v JOIN session_players p ON p.id=v.player_id WHERE v.round_id=? AND p.left_at IS NULL AND p.kicked_at IS NULL GROUP BY v.question_id ORDER BY count(*) DESC, random() LIMIT 1", (rs, row) -> rs.getObject(1, UUID.class), round.id()).stream().findFirst().orElseThrow(() -> conflict("Нет голосов для выбора вопроса"));
        chooseJeopardy(id, round, winner, null);
    }
    @Transactional
    public JeopardyBuzzer.Receipt readyJeopardy(UUID id, String token, UUID round) { return new JeopardyBuzzer(db).press(id, token, round); }
    @Transactional
    public View judgeJeopardy(UUID id, long owner, UUID expected, boolean correct) { return judgeJeopardy(id, owner, expected, correct, null, false); }

    @Transactional
    public View judgeJeopardy(UUID id, long owner, UUID expected, boolean correct, UUID expectedPlayer, boolean checkPlayer) {
        Session session = hostLock(id, owner);
        if (!session.status().equals("RUNNING")) throw conflict("Игра не идёт");
        Round round = current(id);
        if (round == null || !round.id().equals(expected) || !stageType(round).equals("JEOPARDY")) throw conflict("Раунд изменился");
        if (round.phase().equals("RESULT")) { if (!Objects.equals(round.result(), correct ? 1 : 0)) throw conflict("Оценка уже сохранена"); return view(id, null); }
        if (!round.phase().equals("OPEN") && !round.phase().equals("AWAIT_RESULT")) throw conflict("Оценка пока недоступна");
        UUID respondent = currentRespondent(round.id());
        if (checkPlayer && respondent != null && questionAnswerMode(round).equals("CHOICE")) throw conflict("Игрок выбирает вариант ответа самостоятельно");
        if (checkPlayer && !Objects.equals(respondent, expectedPlayer)) throw conflict("Очередь ответа изменилась. Обновите оценку");
        if (respondent == null && (correct || !round.phase().equals("AWAIT_RESULT"))) throw conflict("Игроки ещё не нажали «Готов»");
        if (respondent != null) db.update("INSERT INTO game_jeopardy_answers(round_id, player_id, correct) VALUES (?,?,?)", round.id(), respondent, correct);
        return finishJeopardy(id, round, respondent, correct);
    }

    @Transactional
    public View answerJeopardy(UUID id, String token, UUID expected, int option) { return answerJeopardy(id, token, expected, List.of(option)); }

    @Transactional
    public View answerJeopardy(UUID id, String token, UUID expected, List<Integer> options) {
        lockRunning(id);
        UUID player = player(id, token);
        Round round = current(id);
        if (round == null || !round.id().equals(expected) || !stageType(round).equals("JEOPARDY")) throw conflict("Раунд изменился");
        if (questionAnswerMode(round).equals("MANUAL")) throw conflict("Ответ оценивает ведущий");
        List<Integer> selected = normalizeSelection(options);
        var prior = db.query("SELECT coalesce(option_positions, ARRAY[option_position]) FROM game_jeopardy_answers WHERE round_id=? AND player_id=? AND option_position IS NOT NULL", (rs, row) -> java.util.Arrays.asList((Integer[])rs.getArray(1).getArray()), round.id(), player).stream().findFirst().orElse(null);
        if (prior != null) { if (!prior.equals(selected)) throw conflict("Ответ уже принят"); return view(id, player); }
        if (!"CHOICE".equals(questionAnswerMode(round)) || !(round.phase().equals("OPEN") || round.phase().equals("AWAIT_RESULT"))) throw conflict("Ответ сейчас недоступен");
        if (!player.equals(currentRespondent(round.id()))) throw conflict("Право ответа принадлежит другому игроку");
        boolean correct = checkSelection(round.questionId(), selected);
        db.update("INSERT INTO game_jeopardy_answers(round_id,player_id,option_position,option_positions,correct) VALUES (?,?,?,?,?)", round.id(), player, selected.getFirst(), selected.toArray(Integer[]::new), correct);
        finishJeopardy(id, round, player, correct);
        return view(id, player);
    }

    private View finishJeopardy(UUID id, Round round, UUID respondent, boolean correct) {
        // An unset penalty preserves the historical rule: deduct the question value.
        int[] values = db.queryForObject("SELECT q.points, coalesce(s.wrong_penalty, q.points), coalesce(s.manual_bonus_percent,100) FROM event_version_jeopardy_questions q LEFT JOIN event_version_jeopardy_settings s ON s.stage_id=q.stage_id WHERE q.question_id=?", (rs, row) -> new int[] {rs.getInt(1), rs.getInt(2), rs.getInt(3)}, round.questionId());
        if (respondent != null) score(id, respondent, round.id(), "JEOPARDY", new DynamicBalance(db).reward(id, round.id(), respondent, correct ? (long) values[0] * values[2] / 100 : -values[1]));
        // A wrong answer passes control to the next registered player.
        if (!correct && currentRespondent(round.id()) != null) return view(id, null);
        new DynamicBalance(db).draw(id, round.id());
        db.update("UPDATE game_rounds SET phase='RESULT', result=?, result_at=clock_timestamp() WHERE id=?", correct ? 1 : 0, round.id());
        return view(id, null);
    }

    private UUID currentRespondent(UUID round) {
        return db.query("SELECT b.player_id FROM game_jeopardy_presses b JOIN session_players p ON p.id=b.player_id WHERE b.round_id=? AND p.left_at IS NULL AND p.kicked_at IS NULL AND NOT EXISTS (SELECT 1 FROM game_jeopardy_answers a WHERE a.round_id=b.round_id AND a.player_id=b.player_id) ORDER BY b.position LIMIT 1", (rs, row) -> rs.getObject(1, UUID.class), round).stream().findFirst().orElse(null);
    }
    public JeopardyState jeopardyDisplay(UUID id, long owner) {
        Session session = hostSession(id, owner);
        if (session.status().equals("RUNNING") && needsSettlement(id)) settleLocked(id);
        return inRead(() -> jeopardyState(id, false, null));
    }
    private String questionAnswerMode(Round round) {
        return "MANUAL";
    }
    public JeopardyState jeopardyHost(UUID id, long owner) {
        Session session = hostSession(id, owner);
        if (session.status().equals("RUNNING") && needsSettlement(id)) settleLocked(id);
        return inRead(() -> jeopardyState(id, true, null));
    }
    public JeopardyState jeopardyGuest(UUID id, String token) {
        Session session = session(id, false);
        UUID player = player(id, token);
        if (session.status().equals("CLOSED") || session.status().equals("EXPIRED")) throw conflict("Игра закрыта");
        if (session.status().equals("RUNNING") && needsSettlement(id)) settleLocked(id);
        return inRead(() -> jeopardyState(id, false, player));
    }
    private JeopardyState jeopardyState(UUID id, boolean host, UUID player) {
        Round round = current(id);
        if (round == null || !stageType(round).equals("JEOPARDY")) throw conflict("Сейчас не «Своя игра»");
        var grouped = new java.util.LinkedHashMap<UUID, BoardCategory>();
        db.query("""
            SELECT c.id, c.title, q.question_id, q.points,
              EXISTS(SELECT 1 FROM game_rounds r WHERE r.session_id=? AND r.question_id=q.question_id) AS played
            FROM event_version_jeopardy_categories c
            LEFT JOIN event_version_jeopardy_questions q ON q.category_id=c.id
            LEFT JOIN event_version_questions v ON v.id=q.question_id
            WHERE c.stage_id=? ORDER BY c.position, v.position
            """, rs -> {
                UUID category = rs.getObject(1, UUID.class);
                BoardCategory entry = grouped.computeIfAbsent(category, key -> {
                    try { return new BoardCategory(key, rs.getString(2), new java.util.ArrayList<>()); }
                    catch (java.sql.SQLException ex) { throw new IllegalStateException(ex); }
                });
                UUID question = rs.getObject(3, UUID.class);
                if (question != null) entry.questions().add(new BoardQuestion(question, rs.getInt(4), rs.getBoolean(5)));
            }, id, round.stageId());
        List<BoardCategory> categories = List.copyOf(grouped.values());
        var respondent = db.query("SELECT p.id,p.name FROM game_jeopardy_presses b JOIN session_players p ON p.id=b.player_id WHERE b.round_id=? AND ((? = 'RESULT' AND EXISTS (SELECT 1 FROM game_jeopardy_answers a WHERE a.round_id=b.round_id AND a.player_id=b.player_id)) OR (? <> 'RESULT' AND p.left_at IS NULL AND p.kicked_at IS NULL AND NOT EXISTS (SELECT 1 FROM game_jeopardy_answers a WHERE a.round_id=b.round_id AND a.player_id=b.player_id))) ORDER BY CASE WHEN ? = 'RESULT' THEN b.position END DESC, b.position LIMIT 1", (rs, n) -> new Object[]{rs.getObject(1, UUID.class),rs.getString(2)}, round.id(), round.phase(), round.phase(), round.phase()).stream().findFirst().orElse(null);
        Object answer = (round.phase().equals("RESULT") || host && (round.phase().equals("OPEN") || round.phase().equals("AWAIT_RESULT"))) ? json.readValue(db.queryForObject("SELECT answer::text FROM event_version_questions WHERE id=?", String.class, round.questionId()), Object.class) : null;
        // Published legacy questions may have stored their correct answer only as a choice.
        if (answer != null && !QuizQuestion.hasText(answer)) {
            var correctText = db.query("SELECT text FROM event_version_options WHERE question_id=? AND correct ORDER BY position", (rs, row) -> rs.getString(1), round.questionId());
            if (!correctText.isEmpty()) answer = List.of(java.util.Map.of("type", "text", "content", String.join(", ", correctText)));
        }
        Integer correctOption = round.questionId() != null && (round.phase().equals("RESULT") || host && (round.phase().equals("OPEN") || round.phase().equals("AWAIT_RESULT"))) ? db.query("SELECT position FROM event_version_options WHERE question_id=? AND correct", (rs, row) -> rs.getInt(1), round.questionId()).stream().findFirst().orElse(null) : null;
        String mode = questionAnswerMode(round);
        boolean canAnswer = player != null && respondent != null && player.equals(respondent[0]) && "CHOICE".equals(mode) && (round.phase().equals("OPEN") || round.phase().equals("AWAIT_RESULT"));
        String selection = selectionMode(round);
        String voteClose = db.query("SELECT vote_close_mode FROM event_version_jeopardy_settings WHERE stage_id=?", (rs, row) -> rs.getString(1), round.stageId()).stream().findFirst().orElse("ALL");
        UUID selector = "BOARD".equals(round.phase()) && "ROUND_ROBIN".equals(selection) ? nextSelector(id, round) : null;
        String selectorName = selector == null ? null : db.queryForObject("SELECT name FROM session_players WHERE id=?", String.class, selector);
        UUID myVote = player == null ? null : db.query("SELECT question_id FROM game_jeopardy_votes WHERE round_id=? AND player_id=?", (rs, n) -> rs.getObject(1, UUID.class), round.id(), player).stream().findFirst().orElse(null);
        int votes = db.queryForObject("SELECT count(*)::integer FROM game_jeopardy_votes v JOIN session_players p ON p.id=v.player_id WHERE v.round_id=? AND p.left_at IS NULL AND p.kicked_at IS NULL", Integer.class, round.id());
        int voters = db.queryForObject("SELECT count(*)::integer FROM session_players WHERE session_id=? AND left_at IS NULL AND kicked_at IS NULL", Integer.class, id);
        return new JeopardyState(round.id(), round.phase(), categories, respondent == null ? null : (UUID)respondent[0], respondent == null ? null : (String)respondent[1], answer, round.result() == null ? null : round.result() == 1, correctOption, mode, canAnswer, round.questionId() != null && (round.phase().equals("RESULT") || host && (round.phase().equals("OPEN") || round.phase().equals("AWAIT_RESULT"))) ? db.query("SELECT position FROM event_version_options WHERE question_id=? AND correct ORDER BY position", (rs, row) -> rs.getInt(1), round.questionId()) : List.of(), selection, voteClose, selector, selectorName, myVote, votes, voters, player != null && ("VOTE".equals(selection) && myVote == null || "ROUND_ROBIN".equals(selection) && player.equals(selector)));
    }

    private Session hostLock(UUID id, long owner) {
        Session session = lock(id);
        if (!ownsGame(id, owner)) throw new LobbyException(HttpStatus.NOT_FOUND, "Игра не найдена");
        return session;
    }
    private Session hostSession(UUID id, long owner) {
        Session session = session(id, false);
        if (!ownsGame(id, owner)) throw new LobbyException(HttpStatus.NOT_FOUND, "Игра не найдена");
        return session;
    }
    private boolean ownsGame(UUID id, long owner) {
        return db.queryForObject("SELECT count(*)::integer FROM game_sessions s JOIN events e ON e.id=s.event_id WHERE s.id=? AND e.owner_id=?", Integer.class, id, owner) > 0;
    }
    private Session lock(UUID id) { return session(id, true); }
    private Session lockRunning(UUID id) { Session s = lock(id); if (!s.status().equals("RUNNING")) throw conflict("Игра не идёт"); return s; }
    private Session session(UUID id, boolean lock) {
        return db.query("SELECT event_version_id, status, expires_at FROM game_sessions WHERE id=?" + (lock ? " FOR UPDATE" : ""),
            (rs, row) -> new Session(rs.getObject(1, UUID.class), rs.getString(2), rs.getTimestamp(3).toInstant()), id)
            .stream().findFirst().orElseThrow(() -> new LobbyException(HttpStatus.NOT_FOUND, "Игра не найдена"));
    }
    private UUID player(UUID id, String token) {
        if (LobbyService.decodeToken(token) == null) throw new LobbyException(HttpStatus.UNAUTHORIZED, "Подключитесь к лобби заново");
        return db.query("SELECT id FROM session_players WHERE session_id=? AND token_hash=? AND kicked_at IS NULL AND left_at IS NULL", (rs, row) -> rs.getObject(1, UUID.class), id, LobbyService.hash(token)).stream().findFirst()
            .orElseThrow(() -> new LobbyException(HttpStatus.UNAUTHORIZED, "Доступ к игре недействителен"));
    }
    private List<UUID> playerIds(UUID session) { return db.query("SELECT id FROM session_players WHERE session_id=? AND kicked_at IS NULL ORDER BY seat", (rs, row) -> rs.getObject(1, UUID.class), session); }
    private List<UUID> activePlayerIds(UUID session) { return db.query("SELECT id FROM session_players WHERE session_id=? AND kicked_at IS NULL AND left_at IS NULL ORDER BY seat", (rs, row) -> rs.getObject(1, UUID.class), session); }
    private long balance(UUID session, UUID player) { return db.queryForObject("SELECT coalesce(sum(amount),0) FROM game_score_entries WHERE session_id=? AND player_id=?", Long.class, session, player); }
    private void score(UUID session, UUID player, UUID round, String kind, long amount) { db.update("INSERT INTO game_score_entries (session_id, player_id, round_id, kind, amount) VALUES (?, ?, ?, ?, ?) ON CONFLICT DO NOTHING", session, player, round, kind, amount); }
    private Instant dbNow() { return db.queryForObject("SELECT clock_timestamp()", Timestamp.class).toInstant(); }
    private Round current(UUID session) { return db.query("SELECT id,stage_id,question_id,sequence_no,phase,opened_at,deadline,result FROM game_rounds WHERE session_id=? ORDER BY sequence_no DESC LIMIT 1", (rs, row) -> new Round(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class), rs.getObject(3, UUID.class), rs.getInt(4), rs.getString(5), rs.getTimestamp(6).toInstant(), rs.getTimestamp(7) == null ? null : rs.getTimestamp(7).toInstant(), rs.getObject(8, Integer.class)), session).stream().findFirst().orElse(null); }
    private Market market(UUID id) { return db.queryForObject("SELECT question,outcome_a,outcome_b,min_bet,max_bet,allow_change,show_pool,no_winners,no_winners_amount,no_bets,no_bets_amount FROM event_version_market_settings WHERE stage_id=?", (rs, row) -> new Market(rs.getString(1),rs.getString(2),rs.getString(3),rs.getInt(4),rs.getInt(5),rs.getBoolean(6),rs.getBoolean(7),rs.getString(8),rs.getInt(9),rs.getString(10),rs.getInt(11)), id); }
    private static LobbyException conflict(String message) { return new LobbyException(HttpStatus.CONFLICT, message); }
}
