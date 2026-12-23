package com.cards.modules.games.engine;

import com.cards.modules.games.persistence.PlayRepository;

import com.cards.modules.games.cache.PublishedQuestionCache;

import com.cards.modules.games.persistence.PlayRepository.*;
import com.cards.modules.games.model.play.*;
import java.util.List;
import java.util.UUID;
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
    private final JdbcTemplate db;
    private final PlayRepository repository;
    private final QuizPlayViewReader quizReader;
    private final MarketPlayViewReader marketReader;

    /**
     * Создаёт читатель ролевых снимков игры.
     *
     * @param db         шаблон JdbcTemplate для выполнения запросов
     * @param json       JSON-маппер для разбора содержимого вопросов
     * @param repository репозиторий сессий, раундов, этапов и рынка
     */
    PlayViewReader(JdbcTemplate db, ObjectMapper json, PlayRepository repository) {
        this.db = db;
        this.repository = repository;
        this.quizReader = new QuizPlayViewReader(db, json);
        this.marketReader = new MarketPlayViewReader(db, repository);
    }

    /**
     * Устанавливает кэш опубликованных вопросов, чтобы не перечитывать
     * неизменяемые поля вопроса при каждом показе.
     *
     * @param cache кэш вопросов или null для отключения кэширования
     */
    void setQuestionCache(PublishedQuestionCache cache) { quizReader.setQuestionCache(cache); }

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
        var context = readContext(sessionId);
        Session session = context.session();
        Round round = context.round();
        if (round == null || session.status().equals("FINISHED") || session.status().equals("CLOSED")) {
            return finish(PlayViewSnapshot.withoutRound(context), sessionId, player);
        }
        Item stage = db.queryForObject("SELECT id, type, seconds, title FROM event_version_stages WHERE id=?", (rs, row) -> new Item(rs.getObject(1, UUID.class), round.questionId(), rs.getString(2), rs.getInt(3), rs.getString(4)), round.stageId());
        var snapshot = PlayViewSnapshot.forRound(context, stage);
        if (stage.type().equals("JEOPARDY") && round.phase().equals("BOARD")) {
            snapshot.opensAt = null;
            snapshot.deadline = null;
            return finish(snapshot, sessionId, player);
        }
        if (stage.type().equals("AUCTION")) {
            snapshot.image = db.query("""
                SELECT l.image_id, s.event_id FROM game_rounds r
                JOIN game_auction_rounds ar ON ar.round_id=r.id
                JOIN event_version_auction_lots l ON l.stage_id=ar.stage_id AND l.id=ar.lot_id
                JOIN game_sessions s ON s.id=r.session_id
                WHERE r.id=? AND l.image_id IS NOT NULL
                """, (rs, row) -> new ImageRef("events/" + rs.getObject(2, UUID.class), rs.getObject(1, UUID.class)), round.id()).stream().findFirst().orElse(null);
            return finish(snapshot, sessionId, player);
        }
        if (stage.type().equals("CASE")) {
            snapshot.deadline = null;
            return finish(snapshot, sessionId, player);
        }
        // The shared countdown is public, but the question is withheld until the start time.
        if (round.phase().equals("PREPARING")) return finish(snapshot, sessionId, player);
        if (round.questionId() != null) {
            quizReader.read(snapshot, round, stage, player);
            return finish(snapshot, sessionId, player);
        }
        if (stage.type().equals("ROULETTE")) return finish(snapshot, sessionId, player);
        return marketReader.read(snapshot, sessionId, round, stage, player);
    }

    /**
     * Читает общие данные один раз в транзакции вызывающего кода.
     *
     * @param sessionId идентификатор сессии
     * @return контекст с сессией, раундом, баллами и броском лидера
     */
    private PlayViewSnapshot.Context readContext(UUID sessionId) {
        Session session = repository.session(sessionId, false);
        Round round = repository.current(sessionId);
        List<PlayerScore> scores = db.query("""
            SELECT p.id, p.name, coalesce(sum(e.amount),0), coalesce(sum(e.amount) FILTER (WHERE e.round_id=?),0) FROM session_players p
            LEFT JOIN game_score_entries e ON e.session_id=p.session_id AND e.player_id=p.id
            WHERE p.session_id=? AND p.kicked_at IS NULL GROUP BY p.id,p.name,p.seat ORDER BY coalesce(sum(e.amount),0) DESC,p.seat
            """, (rs, row) -> { UUID id = rs.getObject(1, UUID.class); return new PlayerScore(id, rs.getString(2), AvatarRegistry.get(id), rs.getLong(3), round != null && round.phase().equals("RESULT") ? rs.getLong(4) : 0); }, round == null ? null : round.id(), sessionId);
        DynamicBalance.Draw leaderDraw = round != null && round.phase().equals("RESULT") ? new DynamicBalance(db).get(round.id()) : null;
        return new PlayViewSnapshot.Context(session, round, scores, leaderDraw);
    }

    /**
     * Завершает общий снимок временем сервера и личным балансом.
     *
     * @param snapshot собранные данные ответа
     * @param sessionId идентификатор сессии
     * @param player идентификатор игрока или null для ведущего
     * @return неизменяемое представление игры
     */
    private View finish(PlayViewSnapshot snapshot, UUID sessionId, UUID player) {
        return snapshot.toView(repository.dbNow(), player == null ? null : repository.balance(sessionId, player));
    }
}
