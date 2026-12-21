package com.cards.modules.games.engine;

import com.cards.modules.games.persistence.PlayRepository;

import com.cards.modules.games.persistence.PlayRepository.Round;
import com.cards.modules.games.model.play.*;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.ObjectMapper;

/**
 * Строит состояние доски «Своей игры» для текущего раунда: категории, вопросы,
 * отвечающего и голосование. Видимость ответов зависит от роли зрителя: игроки
 * видят правильный ответ только в фазе RESULT, ведущий — также в фазах OPEN и
 * AWAIT_RESULT.
 *
 * <p>Инварианты: все данные читаются из одного снимка БД в транзакции вызывающего
 * кода; отвечающий определяется по порядку нажатий готовности — в RESULT это
 * игрок, уже ответивший, иначе первый нажавший из оставшихся в игре; ушедшие
 * и исключённые игроки в выборке не участвуют.
 */
public final class JeopardyViewReader {
    private final JdbcTemplate db;
    private final ObjectMapper json;
    private final PlayRepository repository;

    /**
     * Создаёт читатель состояния «Своей игры».
     *
     * @param db         шаблон JdbcTemplate для выполнения запросов
     * @param json       JSON-маппер для разбора содержимого вопросов и ответов
     * @param repository репозиторий раундов, этапов и режимов ответов/выбора
     */
    JeopardyViewReader(JdbcTemplate db, ObjectMapper json, PlayRepository repository) {
        this.db = db; this.json = json; this.repository = repository;
    }

    /**
     * Готовит исключение с HTTP-статусом 409 (конфликт состояния).
     *
     * @param  message описание конфликта для игрока
     * @return         подготовленное исключение
     */
    private static LobbyException conflict(String message) { return new LobbyException(HttpStatus.CONFLICT, message); }

    /**
     * Читает состояние «Своей игры» для конкретного зрителя: категории с вопросами
     * и флагами сыгранности, отвечающего, доступные ему ответ и варианты, моё
     * голосование и счётчик голосов.
     *
     * @param id     идентификатор игровой сессии
     * @param host   признак ведущего: открывает ответы раньше игроков (OPEN, AWAIT_RESULT)
     * @param player идентификатор игрока-зрителя или null для наблюдателя
     * @return состояние доски «Своей игры»
     * @throws LobbyException            если текущий раунд не является этапом JEOPARDY
     * @throws org.springframework.dao.DataAccessException при ошибке доступа к БД
     */
    public JeopardyState read(UUID id, boolean host, UUID player) {
        Round round = repository.current(id);
        if (round == null || !repository.stageType(round).equals("JEOPARDY")) throw conflict("Сейчас не «Своя игра»");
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
        String mode = repository.questionAnswerMode(round);
        boolean canAnswer = player != null && respondent != null && player.equals(respondent[0]) && "CHOICE".equals(mode) && (round.phase().equals("OPEN") || round.phase().equals("AWAIT_RESULT"));
        String selection = repository.selectionMode(round);
        String voteClose = db.query("SELECT vote_close_mode FROM event_version_jeopardy_settings WHERE stage_id=?", (rs, row) -> rs.getString(1), round.stageId()).stream().findFirst().orElse("ALL");
        UUID selector = "BOARD".equals(round.phase()) && "ROUND_ROBIN".equals(selection) ? repository.nextSelector(id, round) : null;
        String selectorName = selector == null ? null : db.queryForObject("SELECT name FROM session_players WHERE id=?", String.class, selector);
        String selectorAvatar = AvatarRegistry.get(selector);
        UUID myVote = player == null ? null : db.query("SELECT question_id FROM game_jeopardy_votes WHERE round_id=? AND player_id=?", (rs, n) -> rs.getObject(1, UUID.class), round.id(), player).stream().findFirst().orElse(null);
        int votes = db.queryForObject("SELECT count(*)::integer FROM game_jeopardy_votes v JOIN session_players p ON p.id=v.player_id WHERE v.round_id=? AND p.left_at IS NULL AND p.kicked_at IS NULL", Integer.class, round.id());
        int voters = db.queryForObject("SELECT count(*)::integer FROM session_players WHERE session_id=? AND left_at IS NULL AND kicked_at IS NULL", Integer.class, id);
        return new JeopardyState(round.id(), round.phase(), categories, respondent == null ? null : (UUID)respondent[0], respondent == null ? null : (String)respondent[1], respondent == null ? null : AvatarRegistry.get((UUID)respondent[0]), answer, round.result() == null ? null : round.result() == 1, correctOption, mode, canAnswer, round.questionId() != null && (round.phase().equals("RESULT") || host && (round.phase().equals("OPEN") || round.phase().equals("AWAIT_RESULT"))) ? db.query("SELECT position FROM event_version_options WHERE question_id=? AND correct ORDER BY position", (rs, row) -> rs.getInt(1), round.questionId()) : List.of(), selection, voteClose, selector, selectorName, selectorAvatar, myVote, votes, voters, player != null && ("VOTE".equals(selection) && myVote == null || "ROUND_ROBIN".equals(selection) && player.equals(selector)));
    }

}
