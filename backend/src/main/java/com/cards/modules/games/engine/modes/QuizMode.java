package com.cards.modules.games.engine.modes;

import com.cards.modules.games.engine.DynamicBalance;
import com.cards.modules.games.engine.PlayService;
import com.cards.modules.games.engine.PlayViewReader;
import com.cards.modules.games.model.play.*;
import com.cards.modules.games.persistence.PlayRepository;
import com.cards.modules.games.persistence.PlayRepository.*;
import com.cards.modules.games.rules.EconomyRules;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import static com.cards.modules.games.engine.PlayService.conflict;

/**
 * Операции режима «Викторина»: приём ответов игроков и расчёт раунда
 * в транзакции сессии под блокировкой, которой управляет вызывающая сторона.
 * Жизненный цикл раунда: OPEN (приём ответов до дедлайна) → RESULT.
 * Ответы идемпотентны: повторный ответ с тем же набором вариантов — no-op,
 * с другим набором отклоняется; все команды проверяют ожидаемый roundId.
 */
public final class QuizMode {
    private final PlayService play;
    private final JdbcTemplate db;
    private final PlayRepository repository;
    private final PlayViewReader viewReader;
    /**
     * Сохраняет зависимости режима: сервис игры, JDBC-шаблон, репозиторий сессий
     * и читатель представлений для формирования View игрока.
     *
     * @param play сервис игры (транзакции, отложенный расчёт, баллы)
     * @param db JDBC-шаблон для прямых запросов к ответам и настройкам викторины
     * @param repository доступ к сессиям, раундам и участникам
     * @param viewReader читатель представлений сессии
     */
    public QuizMode(PlayService play, JdbcTemplate db, PlayRepository repository, PlayViewReader viewReader) {
        this.play = play; this.db = db; this.repository = repository; this.viewReader = viewReader;
    }

    /**
     * Упрощённая версия ответа с одним вариантом: делегирует перегруженному методу
     * со списком вариантов ответа.
     *
     * @param id идентификатор сессии
     * @param token токен игрока
     * @param expected roundId раунда, который игрок ожидал увидеть
     * @param option позиция единственного выбранного варианта
     * @return представление сессии игрока после приёма ответа
     */
    public View answer(UUID id, String token, UUID expected, int option) { return answer(id, token, expected, List.of(option)); }

    /**
     * Принимает ответ игрока на текущий вопрос викторины. Проверяет ожидаемый roundId
     * и фазу OPEN до дедлайна. Идемпотентен: если ответ уже принят, повтор с тем же
     * набором вариантов возвращает представление без изменений, с другим — ошибка.
     * Корректность вычисляется сервером по правилу ответа (ANY/ALL) и сохраняется в БД.
     *
     * @param id идентификатор сессии
     * @param token токен игрока
     * @param expected roundId раунда, который игрок ожидал увидеть
     * @param options список выбранных позиций вариантов ответа
     * @return представление сессии игрока после приёма ответа
     * @throws IllegalStateException если вопрос завершён, время истекло или ответ уже принят иначе
     */
    public View answer(UUID id, String token, UUID expected, List<Integer> options) {
        repository.lockRunning(id);
        UUID player = repository.player(id, token);
        play.settleDue(id);
        Round round = repository.current(id);
        if (round == null || !round.id().equals(expected) || round.questionId() == null || !repository.stageType(round).equals("QUIZ")) throw conflict("Этот вопрос уже завершён");
        List<Integer> selected = normalizeSelection(options);
        var previous = db.query("SELECT coalesce(option_positions, ARRAY[option_position]) FROM game_quiz_answers WHERE round_id=? AND player_id=?", (rs, row) -> java.util.Arrays.asList((Integer[])rs.getArray(1).getArray()), round.id(), player).stream().findFirst().orElse(null);
        if (previous != null) { if (!previous.equals(selected)) throw conflict("Ответ уже принят"); return viewReader.view(id, player); }
        Instant now = repository.dbNow();
        if (!round.phase().equals("OPEN") || !now.isBefore(round.deadline())) throw conflict("Время ответа истекло");
        boolean correct = checkSelection(round.questionId(), selected);
        db.update("INSERT INTO game_quiz_answers(round_id,player_id,option_position,received_at,option_positions,correct) VALUES (?,?,?,?,?,?)", round.id(), player, selected.getFirst(), Timestamp.from(now), selected.toArray(Integer[]::new), correct);
        play.settleDue(id);
        return viewReader.view(id, player);
    }

    /**
     * Валидирует и нормализует набор выбранных вариантов: отбрасывает дубликаты,
     * сортирует по позиции и проверяет допустимое количество (не более 100).
     *
     * @param options список выбранных позиций вариантов
     * @return отсортированный список без дубликатов
     * @throws IllegalStateException если список пуст, содержит null, отрицательные или повторяющиеся позиции
     */
    public List<Integer> normalizeSelection(List<Integer> options) {
        if (options == null || options.isEmpty() || options.size() > 100 || options.stream().anyMatch(i -> i == null || i < 0)) throw conflict("Выберите вариант ответа");
        var sorted = options.stream().distinct().sorted().toList();
        if (sorted.size() != options.size()) throw conflict("Варианты ответа повторяются");
        return sorted;
    }

    /**
     * Проверяет выбранные варианты по правилу ответа вопроса: ALL требует точного
     * совпадения со всеми корректными позициями, ANY — совпадения с хотя бы одной
     * (и единственного выбора). Позиции вариантов на клиент не раскрываются.
     *
     * @param question идентификатор вопроса
     * @param selected нормализованный список выбранных позиций
     * @return true, если ответ корректен
     * @throws IllegalStateException если выбрана несуществующая позиция или нарушено правило ANY
     */
    public boolean checkSelection(UUID question, List<Integer> selected) {
        record Choice(int position, boolean correct) {}
        // Load the permitted and correct positions together without revealing them to the client.
        var choices = db.query("SELECT position, correct FROM event_version_options WHERE question_id=? ORDER BY position",
            (rs, row) -> new Choice(rs.getInt(1), rs.getBoolean(2)), question);
        var correct = choices.stream().filter(Choice::correct).map(Choice::position).toList();
        var available = choices.stream().map(Choice::position).toList();
        if (!available.containsAll(selected)) throw conflict("Вариант ответа не найден");
        String rule = db.queryForObject("SELECT answer_rule FROM event_version_questions WHERE id=?", String.class, question);
        if ("ANY".equals(rule) && selected.size() != 1) throw conflict("Выберите один вариант");
        return "ALL".equals(rule) ? selected.equals(correct) : correct.contains(selected.getFirst());
    }

    /**
     * Расчёт раунда викторины: начисляет баллы за скорость и корректность по правилам
     * EconomyRules.quiz, применяет модификаторы ранга и переводит раунд в RESULT.
     * Без флага forced расчёт выполняется только после дедлайна или когда ответили
     * все активные игроки; вытесненные и покинувшие сессию игроки не учитываются.
     *
     * @param session идентификатор сессии
     * @param round раунд викторины
     * @param forced выполнить расчёт принудительно, минуя проверку готовности
     * @param now текущее время сервера
     */
    public void settle(UUID session, Round round, boolean forced, Instant now) {
        int answered = db.queryForObject("SELECT count(*)::integer FROM game_quiz_answers a JOIN session_players p ON p.id=a.player_id WHERE a.round_id=? AND p.kicked_at IS NULL AND p.left_at IS NULL", Integer.class, round.id());
        if (!forced && now.isBefore(round.deadline()) && answered < repository.activePlayerIds(session).size()) return;
        record Answer(UUID player, boolean correct, Instant received) {}
        var answers = db.query("SELECT a.player_id, coalesce(a.correct, o.correct), a.received_at FROM game_quiz_answers a JOIN event_version_options o ON o.question_id=? AND o.position=a.option_position WHERE a.round_id=?",
            (rs, row) -> new Answer(rs.getObject(1, UUID.class), rs.getBoolean(2), rs.getTimestamp(3).toInstant()), round.questionId(), round.id());
        int[] values = db.queryForObject("SELECT s.points, q.speed_bonus, q.wrong_penalty FROM event_version_stages s JOIN event_version_quiz_settings q ON q.stage_id=s.id WHERE s.id=?", (rs, row) -> new int[] {rs.getInt(1), rs.getInt(2), rs.getInt(3)}, round.stageId());
        long duration = java.time.Duration.between(round.opened(), round.deadline()).toMillis();
        var amounts = new java.util.LinkedHashMap<UUID, Long>();
        for (Answer answer : answers) {
            long elapsed = Math.max(0, java.time.Duration.between(round.opened(), answer.received()).toMillis());
            amounts.put(answer.player(), EconomyRules.quiz(answer.correct(), values[0], values[1], values[2], elapsed, duration));
        }
        var rewards = new DynamicBalance(db).rewards(session, round.id(), amounts);
        repository.quizScores(session, round.id(), rewards);
        new DynamicBalance(db).draw(session, round.id());
        db.update("UPDATE game_rounds SET phase='RESULT', result_at=clock_timestamp() WHERE id=?", round.id());
    }
}
