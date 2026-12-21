package com.cards.modules.games.engine;

import com.cards.modules.games.persistence.PlayRepository;

import com.cards.modules.games.cache.PublishedQuestionCache;

import com.cards.modules.games.persistence.PlayRepository.*;
import com.cards.modules.games.model.play.*;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.ObjectMapper;

/**
 * Строит ролевой снимок текущего игрового состояния из снимка БД текущей
 * транзакции: выбирает форму представления по типу этапа (JEOPARDY, AUCTION,
 * CASE, ROULETTE, MARKET) и фазе раунда, скрывая зрителю данные, которые ему
 * ещё не показаны.
 *
 * <p>Инварианты: правильные ответы, изображение-ответ и варианты викторины
 * раскрываются только в фазе RESULT (для «Своей игры» варианты не раскрываются
 * вообще); статистика рынка видна наблюдателю или при открытой конфигурации
 * показа пула; все запросы выполняются в транзакции вызывающего кода.
 */
public final class PlayViewReader {
    /**
     * Ответ игрока: legacy-выбор одного варианта и полный список отмеченных вариантов.
     *
     * @param option позиция выбранного варианта
     * @param options список вариантов ответа
     */
    private record SelectedAnswer(int option, List<Integer> options) {}
    private final JdbcTemplate db;
    private final ObjectMapper json;
    private final PlayRepository repository;
    private PublishedQuestionCache questionCache;

    /**
     * Создаёт читатель ролевых снимков игры.
     *
     * @param db         шаблон JdbcTemplate для выполнения запросов
     * @param json       JSON-маппер для разбора содержимого вопросов
     * @param repository репозиторий сессий, раундов, этапов и рынка
     */
    PlayViewReader(JdbcTemplate db, ObjectMapper json, PlayRepository repository) {
        this.db = db;
        this.json = json;
        this.repository = repository;
    }

    /**
     * Устанавливает кэш опубликованных вопросов, чтобы не перечитывать
     * неизменяемые поля вопроса при каждом показе.
     *
     * @param cache кэш вопросов или null для отключения кэширования
     */
    void setQuestionCache(PublishedQuestionCache cache) { this.questionCache = cache; }

    /**
     * Собирает представление текущего состояния игры для конкретного зрителя:
     * фаза и тип этапа, блоки вопроса, дедлайны, счёт игроков, ставки рынка
     * и итоги раунда — состав полей зависит от типа этапа, фазы и роли зрителя.
     *
     * @param sessionId идентификатор игровой сессии
     * @param player    идентификатор игрока-зрителя или null для наблюдателя
     * @return представление состояния игры
     * @throws org.springframework.dao.DataAccessException при ошибке доступа к БД
     */
    public View view(UUID sessionId, UUID player) {
        Session session = repository.session(sessionId, false);
        Round round = repository.current(sessionId);
        List<PlayerScore> scores = db.query("""
            SELECT p.id, p.name, coalesce(sum(e.amount),0), coalesce(sum(e.amount) FILTER (WHERE e.round_id=?),0) FROM session_players p
            LEFT JOIN game_score_entries e ON e.session_id=p.session_id AND e.player_id=p.id
            WHERE p.session_id=? AND p.kicked_at IS NULL GROUP BY p.id,p.name,p.seat ORDER BY coalesce(sum(e.amount),0) DESC,p.seat
            """, (rs, row) -> { UUID id = rs.getObject(1, UUID.class); return new PlayerScore(id, rs.getString(2), AvatarRegistry.get(id), rs.getLong(3), round != null && round.phase().equals("RESULT") ? rs.getLong(4) : 0); }, round == null ? null : round.id(), sessionId);
        DynamicBalance.Draw leaderDraw = round != null && round.phase().equals("RESULT") ? new DynamicBalance(db).get(round.id()) : null;
        if (round == null || session.status().equals("FINISHED") || session.status().equals("CLOSED")) return new View(session.status(), null, null, null, null, null, List.of(), null, null, null, null, 0, 0, 0, 0, null, false, 0, 0, scores, repository.dbNow(), player == null ? null : repository.balance(sessionId, player), null, leaderDraw, null, List.of(), List.of(), null, false, false, false, null);
        Item stage = db.queryForObject("SELECT id, type, seconds, title FROM event_version_stages WHERE id=?", (rs, row) -> new Item(rs.getObject(1, UUID.class), round.questionId(), rs.getString(2), rs.getInt(3), rs.getString(4)), round.stageId());
        if (stage.type().equals("JEOPARDY") && round.phase().equals("BOARD")) return new View(session.status(), round.id(), round.phase(), stage.type(), stage.title(), null, List.of(), null, null, null, null, 0, 0, 0, 0, null, false, 0, 0, scores, repository.dbNow(), player == null ? null : repository.balance(sessionId, player), null, leaderDraw, null, List.of(), List.of(), null, false, false, false, null);
        if (stage.type().equals("AUCTION")) {
            ImageRef auctionImage = db.query("""
                SELECT l.image_id, s.event_id FROM game_rounds r
                JOIN game_auction_rounds ar ON ar.round_id=r.id
                JOIN event_version_auction_lots l ON l.stage_id=ar.stage_id AND l.id=ar.lot_id
                JOIN game_sessions s ON s.id=r.session_id
                WHERE r.id=? AND l.image_id IS NOT NULL
                """, (rs, row) -> new ImageRef("events/" + rs.getObject(2, UUID.class), rs.getObject(1, UUID.class)), round.id()).stream().findFirst().orElse(null);
            return new View(session.status(), round.id(), round.phase(), stage.type(), stage.title(), null, List.of(), round.opened(), round.deadline(), null, null, 0, 0, 0, 0, null, false, 0, 0, scores, repository.dbNow(), player == null ? null : repository.balance(sessionId, player), auctionImage, leaderDraw, null, List.of(), List.of(), null, false, false, false, null);
        }
        if (stage.type().equals("CASE")) return new View(session.status(), round.id(), round.phase(), stage.type(), stage.title(), null, List.of(), round.opened(), null, null, null, 0, 0, 0, 0, null, false, 0, 0, scores, repository.dbNow(), player == null ? null : repository.balance(sessionId, player), null, leaderDraw, null, List.of(), List.of(), null, false, false, false, null);
        // The shared countdown is public, but the question is withheld until the start time.
        if (round.phase().equals("PREPARING")) return new View(session.status(), round.id(), round.phase(), stage.type(), stage.title(), null, List.of(), round.opened(), round.deadline(), null, null, 0, 0, 0, 0, null, false, 0, 0, scores, repository.dbNow(), player == null ? null : repository.balance(sessionId, player), null, leaderDraw, null, List.of(), List.of(), null, false, false, false, null);
        if (round.questionId() != null) {
            Supplier<PublishedQuestionCache.Question> loadQuestion = () -> {
                // Immutable question fields share a row and can be read together on a cache miss.
                var question = db.queryForObject("SELECT question::text, answer_rule FROM event_version_questions WHERE id=?",
                    (rs, row) -> new String[] {rs.getString(1), rs.getString(2)}, round.questionId());
                var options = db.query("SELECT position, text FROM event_version_options WHERE question_id=? ORDER BY position",
                    (rs, row) -> new Option(rs.getInt(1), rs.getString(2)), round.questionId());
                return new PublishedQuestionCache.Question(question[0], options, question[1]);
            };
            var question = questionCache == null ? loadQuestion.get() : questionCache.get(round.questionId(), loadQuestion);
            Object blocks = json.readValue(question.blocks(), Object.class);
            List<Option> options = question.options();
            // Oral questions do not disclose the source card’s quiz options to players.
            if (stage.type().equals("JEOPARDY")) options = List.of();
            // Preserve the legacy first option and the separately sorted list from one read.
            List<Integer> correctPositions = round.phase().equals("RESULT")
                ? db.query("SELECT position FROM event_version_options WHERE question_id=? AND correct", (rs, row) -> rs.getInt(1), round.questionId())
                : List.of();
            Integer correct = correctPositions.stream().findFirst().orElse(null);
            // Both representations belong to the same player's answer in this snapshot.
            SelectedAnswer selected = player == null ? null : db.query(
                "SELECT option_position, coalesce(option_positions, ARRAY[option_position]) FROM game_quiz_answers WHERE round_id=? AND player_id=?",
                (rs, row) -> new SelectedAnswer(rs.getInt(1), java.util.Arrays.asList((Integer[]) rs.getArray(2).getArray())),
                round.id(), player).stream().findFirst().orElse(null);
            // An answer image must never be disclosed before the result is revealed.
            ImageRef image = round.phase().equals("RESULT") ? db.query("SELECT image_id, source_deck_id FROM event_version_questions WHERE id=? AND image_id IS NOT NULL AND source_deck_id IS NOT NULL", (rs, row) -> new ImageRef("decks/" + rs.getString(2), rs.getObject(1, UUID.class)), round.questionId()).stream().findFirst().orElse(null) : null;
            return new View(session.status(), round.id(), round.phase(), stage.type(), stage.title(), blocks, options, round.opened(), round.deadline(), correct, selected == null ? null : selected.option(), 0, 0, 0, 0, null, false, 0, 0, scores, repository.dbNow(), player == null ? null : repository.balance(sessionId, player), image, leaderDraw, question.answerRule(),
                correctPositions.stream().sorted().toList(),
                selected == null ? List.of() : selected.options(), null, false, false, false, null);
        }
        if (stage.type().equals("ROULETTE")) return new View(session.status(), round.id(), round.phase(), stage.type(), stage.title(), null, List.of(), round.opened(), round.deadline(), null, null, 0, 0, 0, 0, null, false, 0, 0, scores, repository.dbNow(), player == null ? null : repository.balance(sessionId, player), null, leaderDraw, null, List.of(), List.of(), null, false, false, false, null);
        Market m = repository.market(stage.stageId());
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
        Long available = player == null ? null : repository.balance(sessionId, player) - (round.phase().equals("RESULT") ? 0 : bets[0] + bets[1]);
        ImageRef image = db.query("SELECT m.image_id, s.event_id FROM event_version_market_settings m JOIN game_sessions s ON s.id=? WHERE m.stage_id=? AND m.image_id IS NOT NULL", (rs, row) -> new ImageRef("events/" + rs.getObject(2, UUID.class), rs.getObject(1, UUID.class)), sessionId, round.stageId()).stream().findFirst().orElse(null);
        UUID video = db.queryForObject("SELECT video_id FROM event_version_market_settings WHERE stage_id=?", UUID.class, round.stageId());
        boolean videoStarted = Boolean.TRUE.equals(db.queryForObject("SELECT EXISTS (SELECT 1 FROM game_market_reveals WHERE round_id=?)", Boolean.class, round.id()));
        return new View(session.status(), round.id(), round.phase(), stage.type(), stage.title(), m.question(), List.of(new Option(0, m.a()), new Option(1, m.b())), round.opened(), round.deadline(), round.phase().equals("RESULT") ? round.result() : null, null, bets[0], bets[1], revisions[0], revisions[1], pool, m.change(), m.min(), m.max(), scores, repository.dbNow(), available, image, leaderDraw, null, List.of(), List.of(), stats, Boolean.TRUE.equals(db.queryForObject("SELECT preset_outcome IS NOT NULL FROM event_version_market_settings WHERE stage_id=?", Boolean.class, round.stageId())), video != null, videoStarted, player == null && videoStarted ? video : null);
    }

}
