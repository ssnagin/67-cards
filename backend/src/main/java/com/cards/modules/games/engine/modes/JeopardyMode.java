package com.cards.modules.games.engine.modes;

import com.cards.modules.games.engine.*;
import com.cards.modules.games.model.play.*;
import com.cards.modules.games.persistence.PlayRepository;
import com.cards.modules.games.persistence.PlayRepository.*;
import com.cards.modules.games.persistence.RankingSnapshotRepository;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import static com.cards.modules.games.engine.PlayService.conflict;

/**
 * Команды режима «Своя игра» и подсчёт баллов; транзакция и блокировка комнаты управляются вызывающей стороной.
 * Класс инкапсулирует бизнес-логику режима: выбор вопроса на доске (ведущим или голосованием игроков),
 * приём готовности игроков, судейство ответов и начисление/списание баллов.
 * Жизненный цикл раунда: BOARD (выбор вопроса) → PREPARING (отсчёт) → OPEN/AWAIT_RESULT (ответ) → RESULT.
 * Все записи выполняются под блокировкой сессии; повторные команды идемпотентны (см. методические комментарии).
 */
public final class JeopardyMode {
    private final PlayService play;
    private final JdbcTemplate db;
    private final PlayRepository repository;
    private final RankingSnapshotRepository rankingSnapshots;
    private final PlayViewReader viewReader;
    private final JeopardyViewReader jeopardyViewReader;
    /**
     * Сохраняет зависимости режима: сервис игры (транзакции и баллы), JDBC-шаблон,
     * репозиторий сессий, снапшоты рейтинга, общий читатель вида и читатель снимка «Своей игры».
     *
     * @param play сервис игры, предоставляющий транзакции и операции с балансом
     * @param db JDBC-шаблон для чтения настроек режима и записи раундов
     * @param repository репозиторий сессий, игроков и баллов
     * @param rankingSnapshots репозиторий снимков рейтинга раундов
     * @param viewReader общий читатель игрового вида (снимок состояния)
     * @param jeopardyViewReader читатель снимка состояния «Своей игры» с видимостью вопросов по роли
     */
    public JeopardyMode(PlayService play, JdbcTemplate db, PlayRepository repository, RankingSnapshotRepository rankingSnapshots, PlayViewReader viewReader, JeopardyViewReader jeopardyViewReader) {
        this.play = play; this.db = db; this.repository = repository; this.rankingSnapshots = rankingSnapshots; this.viewReader = viewReader; this.jeopardyViewReader = jeopardyViewReader;
    }

    /**
     * Открывает новый раунд «Своей игры» в фазе BOARD и фиксирует доску вопросов.
     * Вызывается PlayService.openNext под блокировкой сессии; deadline совпадает с opened_at,
     * поскольку в фазе BOARD время ответа ещё не начинается.
     *
     * @param session идентификатор игровой сессии
     * @param stage идентификатор сцены «Своей игры»
     * @param sequence порядковый номер раунда в сессии
     */
    public void openBoard(UUID session, UUID stage, int sequence) {
        Instant now = repository.dbNow();
        db.update("INSERT INTO game_rounds(id,session_id,stage_id,sequence_no,phase,opened_at,deadline) VALUES (?, ?, ?, ?, 'BOARD', ?, ?)", UUID.randomUUID(), session, stage, sequence, Timestamp.from(now), Timestamp.from(now));
    }
    /**
     * Выбирает вопрос для раунда по команде ведущего (режим выбора HOST).
     * Проверяет владение игрой и что текущий раунд совпадает с ожидаемым expected (оптимистическая версия).
     * Требует, чтобы сцена была типа JEOPARDY и режим выбора был HOST; иначе команда отклоняется.
     *
     * @param id идентификатор игровой сессии
     * @param owner идентификатор владельца (ведущего) события
     * @param expected ожидаемый идентификатор текущего раунда
     * @param question идентификатор выбираемого вопроса
     * @return общий игровой вид после выбора вопроса
     * @throws com.cards.modules.games.engine.LobbyException если игра не идёт, раунд изменился или выбор не для ведущего
     */
    public View selectJeopardy(UUID id, long owner, UUID expected, UUID question) {
        Session session = repository.hostLock(id, owner);
        if (!session.status().equals("RUNNING")) throw conflict("Игра не идёт");
        Round round = repository.current(id);
        if (round == null || !round.id().equals(expected) || !repository.stageType(round).equals("JEOPARDY")) throw conflict("Поле изменилось");
        if (!"HOST".equals(repository.selectionMode(round))) throw conflict("Вопрос выбирают игроки");
        return chooseJeopardy(id, round, question, null);
    }


    /**
     * Внутренний выбор вопроса: переводит раунд из BOARD в PREPARING и открывает его через 6 секунд.
     * Идемпотентен: если вопрос уже выбран в раунде, просто возвращает текущий вид.
     * Проверяет, что раунд в фазе BOARD, вопрос принадлежит сцене и ещё не использован в этой сессии.
     * Фиксирует автора выбора в game_jeopardy_selectors, если вопрос выбирает игрок (selector != null),
     * и сохраняет снапшот рейтинга перед открытием вопроса.
     *
     * @param id идентификатор игровой сессии
     * @param round текущий раунд «Своей игры»
     * @param question идентификатор выбираемого вопроса
     * @param selector идентификатор игрока-выбирающего или null, если выбирает ведущий/голосование
     * @return общий игровой вид после выбора вопроса
     * @throws com.cards.modules.games.engine.LobbyException если вопрос уже выбран, недоступен или раунд не в фазе BOARD
     */
    private View chooseJeopardy(UUID id, Round round, UUID question, UUID selector) {
        if (Objects.equals(round.questionId(), question)) return viewReader.view(id, null);
        if (!round.phase().equals("BOARD")) throw conflict("Вопрос уже выбран");
        int found = db.queryForObject("SELECT count(*)::integer FROM event_version_jeopardy_questions q WHERE q.stage_id=? AND q.question_id=? AND NOT EXISTS (SELECT 1 FROM game_rounds r WHERE r.session_id=? AND r.question_id=q.question_id)", Integer.class, round.stageId(), question, id);
        if (found == 0) throw conflict("Вопрос недоступен");
        int seconds = db.queryForObject("SELECT seconds FROM event_version_stages WHERE id=?", Integer.class, round.stageId());
        Instant opens = repository.dbNow().plusSeconds(6);
        db.update("UPDATE game_rounds SET question_id=?, phase='PREPARING', opened_at=?, deadline=? WHERE id=?", question, Timestamp.from(opens), Timestamp.from(opens.plusSeconds(seconds)), round.id());
        if (selector != null) db.update("INSERT INTO game_jeopardy_selectors(round_id,player_id) VALUES (?,?)", round.id(), selector);
        rankingSnapshots.snapshot(id, round.id());
        return viewReader.view(id, null);
    }
    /**
     * Выбор вопроса игроком в режимах ROUND_ROBIN (выбор по очереди) и VOTE (голосование).
     * Требует статус RUNNING и совпадения раунда с ожидаемым expected (оптимистическая версия).
     * Идемпотентен: если раунд уже вышел из BOARD, но голос/выбор игрока уже принят, возвращает вид
     * без ошибки; иначе отклоняет командой «Поле изменилось».
     * В режиме ROUND_ROBIN выбирает только следующий по очереди игрок; в режиме VOTE записывает голос
     * (ON CONFLICT DO NOTHING) и при close_mode=ALL завершает голосование, когда проголосовали все.
     *
     * @param id идентификатор игровой сессии
     * @param token токен подключения игрока
     * @param expected ожидаемый идентификатор текущего раунда
     * @param question идентификатор выбираемого (голосуемого) вопроса
     * @return игровой вид игрока после выбора/голосования
     * @throws com.cards.modules.games.engine.LobbyException если игра не идёт, не та фаза, не его очередь или голос уже принят
     */
    public View selectJeopardyPlayer(UUID id, String token, UUID expected, UUID question) {
        repository.lockRunning(id);
        UUID voter = repository.player(id, token);
        Round round = repository.current(id);
        if (round == null || !round.id().equals(expected) || !repository.stageType(round).equals("JEOPARDY")) throw conflict("Поле изменилось");
        if (!"BOARD".equals(round.phase())) {
            boolean accepted = Boolean.TRUE.equals(db.queryForObject("SELECT EXISTS (SELECT 1 FROM game_jeopardy_votes WHERE round_id=? AND player_id=? AND question_id=?) OR EXISTS (SELECT 1 FROM game_jeopardy_selectors WHERE round_id=? AND player_id=? AND ?=?)", Boolean.class, round.id(), voter, question, round.id(), voter, question, round.questionId()));
            if (accepted) return viewReader.view(id, voter);
            throw conflict("Поле изменилось");
        }
        String mode = repository.selectionMode(round);
        if ("ROUND_ROBIN".equals(mode)) {
            if (!voter.equals(repository.nextSelector(id, round))) throw conflict("Сейчас выбирает другой игрок");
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
        return viewReader.view(id, voter);
    }
    /**
     * Досрочно завершает голосование по команде ведущего. Требует статус RUNNING и совпадения
     * раунда с ожидаемым expected; раунд должен быть в фазе BOARD в режиме VOTE.
     * Если голосование уже завершено (фаза не BOARD или режим не VOTE), команда отклоняется.
     *
     * @param id идентификатор игровой сессии
     * @param owner идентификатор владельца (ведущего) события
     * @param expected ожидаемый идентификатор текущего раунда
     * @return общий игровой вид после завершения голосования
     * @throws com.cards.modules.games.engine.LobbyException если игра не идёт или голосование уже завершено
     */
    public View closeJeopardyVote(UUID id, long owner, UUID expected) {
        if (!"RUNNING".equals(repository.hostLock(id, owner).status())) throw conflict("Игра не идёт");
        Round round = repository.current(id);
        if (round == null || !round.id().equals(expected) || !"BOARD".equals(round.phase()) || !"VOTE".equals(repository.selectionMode(round))) throw conflict("Голосование уже завершено");
        finishJeopardyVote(id, round);
        return viewReader.view(id, null);
    }
    /**
     * Завершает голосование: выбирает вопрос-победитель по числу голосов среди не покинувших игру
     * игроков и открывает раунд с этим вопросом. При равенстве голосов победитель определяется
     * случайным выбором; выбор фиксируется один раз под блокировкой комнаты.
     * Вызывается из selectJeopardyPlayer (когда проголосовали все), closeJeopardyVote и
     * PlayService.settleDue при истёкшем дедлайне голосования.
     *
     * @param id идентификатор игровой сессии
     * @param round раунд «Своей игры» в фазе BOARD с режимом VOTE
     * @throws com.cards.modules.games.engine.LobbyException если голосов для выбора вопроса нет
     */
    public void finishJeopardyVote(UUID id, Round round) {
        // The random winner is selected once while holding the room lock.
        UUID winner = db.query("SELECT v.question_id FROM game_jeopardy_votes v JOIN session_players p ON p.id=v.player_id WHERE v.round_id=? AND p.left_at IS NULL AND p.kicked_at IS NULL GROUP BY v.question_id ORDER BY count(*) DESC, random() LIMIT 1", (rs, row) -> rs.getObject(1, UUID.class), round.id()).stream().findFirst().orElseThrow(() -> conflict("Нет голосов для выбора вопроса"));
        chooseJeopardy(id, round, winner, null);
    }
    /**
     * Фиксирует нажатие игрока «Готов» для получения права ответа. Делегирует приёмнику
     * JeopardyBuzzer, который сериализует нажатия по комнате и сохраняет durable-регистрацию
     * с позицией в очереди; повторное нажатие в том же раунде идемпотентно.
     *
     * @param id идентификатор игровой сессии
     * @param token токен подключения игрока
     * @param round идентификатор раунда, для которого игрок готов
     * @return квитанция с раундом, игроком, позицией в очереди и временем получения
     * @throws com.cards.modules.games.engine.LobbyException если игрок не подключён к лобби
     */
    public JeopardyBuzzer.Receipt readyJeopardy(UUID id, String token, UUID round) { return new JeopardyBuzzer(db).press(id, token, round); }
    /**
     * Упрощённая оценка ответа ведущим без проверки игрока: делегирует полной версии
     * judgeJeopardy с expectedPlayer=null и checkPlayer=false.
     *
     * @param id идентификатор игровой сессии
     * @param owner идентификатор владельца (ведущего) события
     * @param expected ожидаемый идентификатор текущего раунда
     * @param correct true, если ответ засчитывается верным
     * @return общий игровой вид после оценки
     * @throws com.cards.modules.games.engine.LobbyException см. полную версию judgeJeopardy
     */
    public View judgeJeopardy(UUID id, long owner, UUID expected, boolean correct) { return judgeJeopardy(id, owner, expected, correct, null, false); }

    /**
     * Оценивает ответ ведущего (режим MANUAL) или фиксирует результат по игроку.
     * Требует владения игрой, статус RUNNING и совпадения раунда с expected (оптимистическая версия).
     * Идемпотентен: если раунд уже в фазе RESULT и сохранённая оценка совпадает с переданной,
     * возвращает вид; при несовпадении отклоняет «Оценка уже сохранена».
     * Если checkPlayer=true и вопрос в режиме CHOICE, оценка игроком запрещена (он выбирает сам);
     * при checkPlayer=true проверяется, что ожидаемый игрок совпадает с текущим отвечающим.
     * Сохраняет ответ отвечающего в game_jeopardy_answers и завершает раунд через finishJeopardy.
     *
     * @param id идентификатор игровой сессии
     * @param owner идентификатор владельца (ведущего) события
     * @param expected ожидаемый идентификатор текущего раунда
     * @param correct true, если ответ засчитывается верным
     * @param expectedPlayer ожидаемый идентификатор отвечающего игрока (для проверки очереди)
     * @param checkPlayer проверять ли соответствие отвечающего игрока
     * @return общий игровой вид после оценки
     * @throws com.cards.modules.games.engine.LobbyException если игра не идёт, раунд изменился, оценка недоступна или очередь ответа изменилась
     */
    public View judgeJeopardy(UUID id, long owner, UUID expected, boolean correct, UUID expectedPlayer, boolean checkPlayer) {
        Session session = repository.hostLock(id, owner);
        if (!session.status().equals("RUNNING")) throw conflict("Игра не идёт");
        Round round = repository.current(id);
        if (round == null || !round.id().equals(expected) || !repository.stageType(round).equals("JEOPARDY")) throw conflict("Раунд изменился");
        if (round.phase().equals("RESULT")) { if (!Objects.equals(round.result(), correct ? 1 : 0)) throw conflict("Оценка уже сохранена"); return viewReader.view(id, null); }
        if (!round.phase().equals("OPEN") && !round.phase().equals("AWAIT_RESULT")) throw conflict("Оценка пока недоступна");
        UUID respondent = currentRespondent(round.id());
        if (checkPlayer && respondent != null && repository.questionAnswerMode(round).equals("CHOICE")) throw conflict("Игрок выбирает вариант ответа самостоятельно");
        if (checkPlayer && !Objects.equals(respondent, expectedPlayer)) throw conflict("Очередь ответа изменилась. Обновите оценку");
        if (respondent == null && (correct || !round.phase().equals("AWAIT_RESULT"))) throw conflict("Игроки ещё не нажали «Готов»");
        if (respondent != null) db.update("INSERT INTO game_jeopardy_answers(round_id, player_id, correct) VALUES (?,?,?)", round.id(), respondent, correct);
        return finishJeopardy(id, round, respondent, correct);
    }

    /**
     * Упрощённый выбор одного варианта ответа игроком: делегирует полной версии
     * answerJeopardy со списком из единственного варианта.
     *
     * @param id идентификатор игровой сессии
     * @param token токен подключения игрока
     * @param expected ожидаемый идентификатор текущего раунда
     * @param option позиция выбранного варианта ответа
     * @return игровой вид игрока после ответа
     * @throws com.cards.modules.games.engine.LobbyException см. полную версию answerJeopardy
     */
    public View answerJeopardy(UUID id, String token, UUID expected, int option) { return answerJeopardy(id, token, expected, List.of(option)); }

    /**
     * Приём ответа игрока в режиме CHOICE (варианты выбирает сам игрок).
     * Требует статус RUNNING и совпадения раунда с ожидаемым expected (оптимистическая версия).
     * Идемпотентен по ранее принятому ответу: если игрок уже отвечал тем же набором вариантов,
     * возвращается текущий вид; при другом наборе — «Ответ уже принят».
     * Проверки: режим не MANUAL, фаза OPEN/AWAIT_RESULT, право ответа принадлежит этому игроку
     * (первый нажавший «Готов» без ответа). Ответ проверяется и сохраняется в game_jeopardy_answers,
     * после чего раунд завершается через finishJeopardy.
     *
     * @param id идентификатор игровой сессии
     * @param token токен подключения игрока
     * @param expected ожидаемый идентификатор текущего раунда
     * @param options выбранные позиции вариантов ответа
     * @return игровой вид игрока после ответа
     * @throws com.cards.modules.games.engine.LobbyException если ответ оценивает ведущий, ответ недоступен, не его очередь или ответ уже принят
     */
    public View answerJeopardy(UUID id, String token, UUID expected, List<Integer> options) {
        repository.lockRunning(id);
        UUID player = repository.player(id, token);
        Round round = repository.current(id);
        if (round == null || !round.id().equals(expected) || !repository.stageType(round).equals("JEOPARDY")) throw conflict("Раунд изменился");
        if (repository.questionAnswerMode(round).equals("MANUAL")) throw conflict("Ответ оценивает ведущий");
        List<Integer> selected = play.normalizeSelection(options);
        var prior = db.query("SELECT coalesce(option_positions, ARRAY[option_position]) FROM game_jeopardy_answers WHERE round_id=? AND player_id=? AND option_position IS NOT NULL", (rs, row) -> java.util.Arrays.asList((Integer[])rs.getArray(1).getArray()), round.id(), player).stream().findFirst().orElse(null);
        if (prior != null) { if (!prior.equals(selected)) throw conflict("Ответ уже принят"); return viewReader.view(id, player); }
        if (!"CHOICE".equals(repository.questionAnswerMode(round)) || !(round.phase().equals("OPEN") || round.phase().equals("AWAIT_RESULT"))) throw conflict("Ответ сейчас недоступен");
        if (!player.equals(currentRespondent(round.id()))) throw conflict("Право ответа принадлежит другому игроку");
        boolean correct = play.checkSelection(round.questionId(), selected);
        db.update("INSERT INTO game_jeopardy_answers(round_id,player_id,option_position,option_positions,correct) VALUES (?,?,?,?,?)", round.id(), player, selected.getFirst(), selected.toArray(Integer[]::new), correct);
        finishJeopardy(id, round, player, correct);
        return viewReader.view(id, player);
    }

    /**
     * Завершает раунд «Своей игры»: начисляет или списывает баллы отвечающему и переводит раунд в RESULT.
     * Награда за верный ответ — стоимость вопроса с учётом manual_bonus_percent; штраф за неверный —
     * wrong_penalty (по умолчанию равна стоимости вопроса).
     * Если ответ неверен и в очереди остаётся другой готовый игрок, управление передаётся ему и раунд
     * не закрывается; иначе фиксируется результат раунда и выполняется draw динамического баланса.
     *
     * @param id идентификатор игровой сессии
     * @param round завершаемый раунд «Своей игры»
     * @param respondent идентификатор отвечающего игрока или null (оценка без отвечающего)
     * @param correct true, если ответ верный
     * @return игровой вид (общий или передающийся следующему игроку)
     */
    private View finishJeopardy(UUID id, Round round, UUID respondent, boolean correct) {
        // An unset penalty preserves the historical rule: deduct the question value.
        int[] values = db.queryForObject("SELECT q.points, coalesce(s.wrong_penalty, q.points), coalesce(s.manual_bonus_percent,100) FROM event_version_jeopardy_questions q LEFT JOIN event_version_jeopardy_settings s ON s.stage_id=q.stage_id WHERE q.question_id=?", (rs, row) -> new int[] {rs.getInt(1), rs.getInt(2), rs.getInt(3)}, round.questionId());
        if (respondent != null) repository.score(id, respondent, round.id(), "JEOPARDY", new DynamicBalance(db).reward(id, round.id(), respondent, correct ? (long) values[0] * values[2] / 100 : -values[1]));
        // A wrong answer passes control to the next registered player.
        if (!correct && currentRespondent(round.id()) != null) return viewReader.view(id, null);
        new DynamicBalance(db).draw(id, round.id());
        db.update("UPDATE game_rounds SET phase='RESULT', result=?, result_at=clock_timestamp() WHERE id=?", correct ? 1 : 0, round.id());
        return viewReader.view(id, null);
    }

    /**
     * Возвращает идентификатор текущего отвечающего игрока — первого в очереди нажатий «Готов»,
     * который ещё не дал ответ в этом раунде. Игроки, покинувшие игру или удалённые, исключаются.
     *
     * @param round идентификатор раунда «Своей игры»
     * @return идентификатор отвечающего игрока или null, если очередь пуста или все уже ответили
     */
    private UUID currentRespondent(UUID round) {
        return db.query("SELECT b.player_id FROM game_jeopardy_presses b JOIN session_players p ON p.id=b.player_id WHERE b.round_id=? AND p.left_at IS NULL AND p.kicked_at IS NULL AND NOT EXISTS (SELECT 1 FROM game_jeopardy_answers a WHERE a.round_id=b.round_id AND a.player_id=b.player_id) ORDER BY b.position LIMIT 1", (rs, row) -> rs.getObject(1, UUID.class), round).stream().findFirst().orElse(null);
    }
    /**
     * Возвращает состояние доски «Своей игры» для общего экрана. Требует владения игрой (hostSession),
     * при необходимости довершает просроченный раунд и читает снимок в изолированной транзакции (inRead).
     * Ответы раскрываются не полностью (host=false) и без конкретного игрока (player=null).
     *
     * @param id идентификатор игровой сессии
     * @param owner идентификатор владельца (ведущего) события
     * @return состояние экрана «Своей игры» для общего дисплея
     */
    public JeopardyState jeopardyDisplay(UUID id, long owner) {
        Session session = repository.hostSession(id, owner);
        if (session.status().equals("RUNNING") && repository.needsSettlement(id)) play.settleLocked(id);
        return play.inRead(() -> jeopardyViewReader.read(id, false, null));
    }

    /**
     * Возвращает состояние «Своей игры» для ведущего. Требует владения игрой (hostSession),
     * при необходимости довершает просроченный раунд и читает снимок в изолированной транзакции (inRead).
     * Ведущему передаётся полный снимок с раскрытием вопросов и ответов (host=true, player=null).
     *
     * @param id идентификатор игровой сессии
     * @param owner идентификатор владельца (ведущего) события
     * @return состояние экрана «Своей игры» для ведущего
     */
    public JeopardyState jeopardyHost(UUID id, long owner) {
        Session session = repository.hostSession(id, owner);
        if (session.status().equals("RUNNING") && repository.needsSettlement(id)) play.settleLocked(id);
        return play.inRead(() -> jeopardyViewReader.read(id, true, null));
    }
    /**
     * Возвращает состояние «Своей игры» для игрока-гостя. Определяет игрока по токену,
     * отклоняет закрытые/истёкшие игры, при необходимости довершает просроченный раунд
     * и читает снимок в изолированной транзакции (inRead). Игроку передаётся его персональный
     * снимок с видимостью, соответствующей его роли (host=false, player=игрок).
     *
     * @param id идентификатор игровой сессии
     * @param token токен подключения игрока
     * @return состояние экрана «Своей игры» для игрока
     * @throws com.cards.modules.games.engine.LobbyException если игра закрыта/истекла или токен недействителен
     */
    public JeopardyState jeopardyGuest(UUID id, String token) {
        Session session = repository.session(id, false);
        UUID player = repository.player(id, token);
        if (session.status().equals("CLOSED") || session.status().equals("EXPIRED")) throw conflict("Игра закрыта");
        if (session.status().equals("RUNNING") && repository.needsSettlement(id)) play.settleLocked(id);
        return play.inRead(() -> jeopardyViewReader.read(id, false, player));
    }
}
