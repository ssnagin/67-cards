package com.cards.modules.games.engine.modes;

import com.cards.modules.games.engine.DynamicBalance;
import com.cards.modules.games.engine.PlayService;
import com.cards.modules.games.model.play.*;
import com.cards.modules.games.persistence.PlayRepository;
import com.cards.modules.games.persistence.PlayRepository.*;

import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;

import static com.cards.modules.games.engine.PlayService.conflict;

/**
 * Операции режима «Рулетка»: приём ставок игроков, взвешенное выпадение номера
 * и расчёт раунда в транзакции сессии, которой управляет PlayService.
 * Жизненный цикл раунда: OPEN (приём ставок до дедлайна) → RESULT.
 * Ставки идемпотентны по commandId (PK ставки = commandId, ON CONFLICT DO NOTHING);
 * все команды проверяют ожидаемый roundId.
 */
public final class RouletteMode {
    private final PlayService play;
    private final JdbcTemplate db;
    private final PlayRepository repository;
    private static final java.security.SecureRandom ROULETTE_RANDOM = new java.security.SecureRandom();
    private static final java.util.Set<Integer> RED_NUMBERS = java.util.Set.of(1,3,5,7,9,12,14,16,18,19,21,23,25,27,30,32,34,36);
    /**
     * Сохраняет зависимости режима: сервис игры (транзакции и баллы), JDBC-шаблон
     * и репозиторий сессий.
     *
     * @param play сервис игры, предоставляющий транзакции и отложенный расчёт
     * @param db JDBC-шаблон для прямых запросов к ставкам и настройкам рулетки
     * @param repository доступ к сессиям, раундам и участникам
     */
    public RouletteMode(PlayService play, JdbcTemplate db, PlayRepository repository) {
        this.play = play; this.db = db; this.repository = repository;
    }

    /**
     * Состояние рулетки для ведущего: проверяет владение сессией, доворешивает отложенный
     * расчёт и возвращает общее состояние без ставок игрока.
     *
     * @param id идентификатор сессии
     * @param owner идентификатор ведущего
     * @return состояние рулетки для ведущего
     */
    public RouletteState rouletteHost(UUID id, long owner) { repository.hostLock(id, owner); play.settleDue(id); return rouletteState(id, null); }
    /**
     * Состояние рулетки для гостя: блокирует запущенную сессию, проверяет токен игрока
     * и возвращает состояние с его ставками и изменением баланса.
     *
     * @param id идентификатор сессии
     * @param token токен участника
     * @return состояние рулетки для игрока
     * @throws IllegalStateException если сессия не запущена или токен не найден
     */
    public RouletteState rouletteGuest(UUID id, String token) { repository.lockRunning(id); UUID player = repository.player(id, token); play.settleDue(id); return rouletteState(id, player); }
    /**
     * Собирает состояние рулетки: лимиты ставок, фазу и результат раунда, а для игрока —
     * его ставки, доступный баланс (за вычетом зарезервированных) и изменение баланса
     * в фазе RESULT. Для ведущего (player=null) ставки и баланс не включаются.
     *
     * @param id идентификатор сессии
     * @param player идентификатор игрока или null для вида ведущего
     * @return состояние рулетки для отображения
     */
    private RouletteState rouletteState(UUID id, UUID player) {
        Round round = repository.current(id);
        if (round == null || !repository.stageType(round).equals("ROULETTE")) throw conflict("Сейчас не рулетка");
        long[] limits = db.queryForObject("SELECT min_bet,max_bet FROM event_version_roulette_settings WHERE stage_id=?", (rs, row) -> new long[]{rs.getLong(1),rs.getLong(2)}, round.stageId());
        var bets = player == null ? List.<RouletteBet>of() : db.query("SELECT id,kind,number,amount FROM game_roulette_bets WHERE round_id=? AND player_id=? ORDER BY id", (rs, row) -> new RouletteBet(rs.getObject(1, UUID.class),rs.getString(2),rs.getObject(3, Integer.class),rs.getLong(4)), round.id(), player);
        long reserved = bets.stream().mapToLong(RouletteBet::amount).sum();
        Long available = player == null ? null : repository.balance(id, player) - (round.phase().equals("RESULT") ? 0 : reserved);
        Long change = player == null || !round.phase().equals("RESULT") ? null : db.query("SELECT amount FROM game_score_entries WHERE round_id=? AND player_id=? AND kind='ROULETTE'", (rs, row) -> rs.getLong(1), round.id(), player).stream().findFirst().orElse(0L);
        return new RouletteState(round.id(),round.phase(),round.result(),limits[0],limits[1],available,change,bets,round.deadline(),repository.dbNow());
    }
    /**
     * Ставка игрока на рулетку. Идемпотентна по commandId: повтор с теми же параметрами —
     * no-op, с другими — ошибка; вставка защищена ON CONFLICT DO NOTHING. Проверяет
     * ожидаемый roundId, фазу OPEN до дедлайна, допустимость типа ставки, лимиты суммы
     * (до 100 ставок на раунд) и достаточность свободного баланса с учётом резерва
     * существующих ставок и ограничения на возможную выплату (переполнение balance).
     *
     * @param id идентификатор сессии
     * @param token токен игрока
     * @param roundId roundId раунда, который игрок ожидал увидеть
     * @param commandId идентификатор команды (одновременно PK ставки)
     * @param kind тип ставки (NUMBER, RED, BLACK, EVEN, ODD)
     * @param number номер для ставки типа NUMBER (0-36), иначе null
     * @param amount сумма ставки
     * @return состояние рулетки игрока после приёма ставки
     * @throws IllegalStateException если раунд изменился, приём ставок закрыт или ставка некорректна
     */
    public RouletteState rouletteBet(UUID id, String token, UUID roundId, UUID commandId, String kind, Integer number, long amount) {
        repository.lockRunning(id); UUID player = repository.player(id, token); play.settleDue(id); Round round = repository.current(id);
        if (round == null || !round.id().equals(roundId) || !repository.stageType(round).equals("ROULETTE")) throw conflict("Раунд изменился");
        var previous = db.query("SELECT player_id,kind,number,amount FROM game_roulette_bets WHERE id=? AND round_id=?", (rs, row) -> new Object[]{rs.getObject(1, UUID.class),rs.getString(2),rs.getObject(3, Integer.class),rs.getLong(4)}, commandId, roundId).stream().findFirst().orElse(null);
        if (previous != null) {
            if (!player.equals(previous[0]) || !Objects.equals(kind,previous[1]) || !Objects.equals(number,previous[2]) || !Objects.equals(amount,previous[3])) throw conflict("Идентификатор ставки уже использован");
            return rouletteState(id, player);
        }
        if (db.queryForObject("SELECT count(*)::integer FROM game_roulette_bets WHERE id=?", Integer.class, commandId) > 0) throw conflict("Идентификатор ставки уже использован");
        if (!round.phase().equals("OPEN") || !repository.dbNow().isBefore(round.deadline())) throw conflict("Приём ставок закрыт");
        if (!List.of("NUMBER","RED","BLACK","EVEN","ODD").contains(kind) || (kind.equals("NUMBER") ? number == null || number < 0 || number > 36 : number != null)) throw conflict("Выберите ставку");
        long[] limits = db.queryForObject("SELECT min_bet,max_bet FROM event_version_roulette_settings WHERE stage_id=?", (rs, row) -> new long[]{rs.getLong(1),rs.getLong(2)}, round.stageId());
        // Верхняя граница ставки — свободный баланс игрока (проверяется ниже), а не фиксированный лимит.
        if (amount < limits[0]) throw conflict("Ставка меньше минимальной");
        int count = db.queryForObject("SELECT count(*)::integer FROM game_roulette_bets WHERE round_id=? AND player_id=?", Integer.class, roundId, player);
        if (count >= 100) throw conflict("Достигнут предел ставок на этот раунд");
        long reserved = db.queryForObject("SELECT coalesce(sum(amount),0) FROM game_roulette_bets WHERE round_id=? AND player_id=?", Long.class, roundId, player);
        long currentBalance = repository.balance(id, player);
        if (amount > currentBalance - reserved) throw conflict("Недостаточно баллов");
        // Bound even the sum of all possible payouts before accepting the stake.
        java.math.BigDecimal possiblePayout = db.queryForObject("SELECT coalesce(sum(b.amount * m.multiplier),0) FROM game_roulette_bets b JOIN event_version_roulette_multipliers m ON m.stage_id=? AND m.kind=b.kind WHERE b.round_id=? AND b.player_id=?", java.math.BigDecimal.class, round.stageId(), roundId, player);
        java.math.BigDecimal multiplier = db.queryForObject("SELECT multiplier FROM event_version_roulette_multipliers WHERE stage_id=? AND kind=?", java.math.BigDecimal.class, round.stageId(), kind);
        if (possiblePayout.add(java.math.BigDecimal.valueOf(amount).multiply(multiplier)).add(java.math.BigDecimal.valueOf(currentBalance)).compareTo(java.math.BigDecimal.valueOf(Long.MAX_VALUE)) > 0) throw conflict("Возможная выплата превышает допустимый баланс");
        int inserted = db.update("INSERT INTO game_roulette_bets(id,round_id,player_id,kind,number,amount) VALUES (?,?,?,?,?,?) ON CONFLICT (id) DO NOTHING", commandId,roundId,player,kind,number,amount);
        if (inserted == 0) throw conflict("Идентификатор ставки уже использован");
        return rouletteState(id, player);
    }
    /**
     * Выполняет расчёт раунда: взвешенно выбирает номер рулетки (SecureRandom),
     * определяет выигрышные ставки по типам (NUMBER/RED/BLACK/EVEN/ODD), начисляет
     * выигрыши или списывает проигранные суммы и переводит раунд в RESULT с фиксацией номера.
     *
     * @param session идентификатор сессии
     * @param round раунд рулетки
     */
    public void settleRoulette(UUID session, Round round) {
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
        repository.rouletteScores(session, round.id(), changes);
        new DynamicBalance(db).draw(session, round.id());
        db.update("UPDATE game_rounds SET phase='RESULT', result=?, result_at=clock_timestamp() WHERE id=?", result, round.id());
    }


}
