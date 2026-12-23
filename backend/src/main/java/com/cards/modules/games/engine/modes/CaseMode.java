package com.cards.modules.games.engine.modes;

import com.cards.modules.games.engine.AvatarRegistry;

import com.cards.modules.games.engine.DynamicBalance;
import com.cards.modules.games.engine.PlayService;
import com.cards.modules.games.model.play.*;
import com.cards.modules.games.persistence.PlayRepository;
import com.cards.modules.games.persistence.PlayRepository.*;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import static com.cards.modules.games.engine.PlayService.conflict;

import com.cards.modules.games.rules.CaseRules;
/**
 * Операции режима «Кейс»: открытие раунда, взвешенное испытание и раскрытие результатов.
 * Класс инкапсулирует бизнес-логику кейса поверх транзакции сессии, которой управляет PlayService.
 * Жизненный цикл раунда: PREPARING (отсчёт, режим AUTO) или AWAIT_RESULT (ожидание ведущего, режим HOST) → RESULT.
 * Каждый активный игрок получает независимый взвешенный результат; запись идемпотентна (ON CONFLICT DO NOTHING).
 */
public final class CaseMode {
    private final PlayService play;
    private final JdbcTemplate db;
    private final PlayRepository repository;
    private static final java.security.SecureRandom CASE_RANDOM = new java.security.SecureRandom();
    private final com.cards.modules.games.persistence.RankingSnapshotRepository rankingSnapshots;
    /**
     * Сохраняет зависимости режима: сервис игры (транзакции и баллы), JDBC-шаблон,
     * репозиторий сессий и репозиторий снимков рейтинга раундов.
     *
     * @param play сервис игры, предоставляющий транзакции и операции с балансом
     * @param db JDBC-шаблон для прямых запросов к таблице кейсов и испытаний
     * @param repository доступ к сессиям и участникам
     * @param rankingSnapshots репозиторий снимков рейтинга для раскрытия результатов
     */
    public CaseMode(PlayService play, JdbcTemplate db, PlayRepository repository, com.cards.modules.games.persistence.RankingSnapshotRepository rankingSnapshots) {
        this.play = play; this.db = db; this.repository = repository; this.rankingSnapshots = rankingSnapshots;
    }

    /**
     * Открывает новый раунд кейса и фиксирует снимок рейтинга на момент открытия.
     * В режиме AUTO раунд переходит в PREPARING с общим шестисекундным отсчётом,
     * в режиме HOST — сразу в AWAIT_RESULT и ждёт вызова {@link #spinCase}.
     *
     * @param session идентификатор игровой сессии
     * @param stage идентификатор этапа-кейса
     * @param sequence порядковый номер раунда внутри этапа
     */
    public void openCase(UUID session, UUID stage, int sequence) {
        String launchMode = db.queryForObject("SELECT launch_mode FROM event_version_case_settings WHERE stage_id=?", String.class, stage);
        Instant now = repository.dbNow();
        Instant opens = now.plusSeconds(6);
        UUID roundId = UUID.randomUUID();
        if ("HOST".equals(launchMode)) {
            db.update("INSERT INTO game_rounds(id,session_id,stage_id,sequence_no,phase,opened_at,deadline) VALUES (?,?,?,?,'AWAIT_RESULT',?,?)", roundId, session, stage, sequence, Timestamp.from(now), Timestamp.from(now));
        } else {
            db.update("INSERT INTO game_rounds(id,session_id,stage_id,sequence_no,phase,opened_at,deadline) VALUES (?,?,?,?,'PREPARING',?,?)", roundId, session, stage, sequence, Timestamp.from(opens), Timestamp.from(opens));
        }
        rankingSnapshots.snapshot(session, roundId);
    }

    /**
     * Проводит расчёт раунда: каждый активный игрок получает независимый взвешенный сектор,
     * затем положительный результат пропускается через модификаторы ранга (DynamicBalance).
     * Запись результатов идемпотентна: ON CONFLICT DO NOTHING + RETURNING гарантирует,
     * что баллы начисляются только игрокам с новой записью, повторный расчёт безопасен.
     * Переводит фазу раунда в RESULT.
     *
     * @param session идентификатор игровой сессии
     * @param round раунд кейса в фазе расчёта
     */
    public void settleCase(UUID session, Round round) {
        record Sector(UUID id, String title, int weight, String kind, Long amount, Integer minPercent, Integer maxPercent) {}
        var sectors = db.query("SELECT id,title,weight,kind,amount,min_percent,max_percent FROM event_version_case_sectors WHERE stage_id=? ORDER BY position",
            (rs, row) -> new Sector(rs.getObject(1, UUID.class), rs.getString(2), rs.getInt(3), rs.getString(4), rs.getObject(5, Long.class), rs.getObject(6, Integer.class), rs.getObject(7, Integer.class)), round.stageId());
        long total = sectors.stream().mapToLong(Sector::weight).sum();
        if (sectors.isEmpty() || total <= 0) throw new IllegalStateException("Invalid case sector weights");
        var weights = sectors.stream().map(Sector::weight).toList();
        var dynamic = new DynamicBalance(db);
        record Roll(UUID player, UUID sector, Integer percent, long base) {}
        var rolls = new java.util.ArrayList<Roll>();
        var amounts = new java.util.LinkedHashMap<UUID, Long>();
        java.util.Map<UUID, Long> balances = null;
        for (UUID player : repository.activePlayerIds(session)) {
            Sector sector = sectors.get(CaseRules.pick(CASE_RANDOM.nextLong(total), weights));
            Integer percent = null;
            long base;
            if ("PERCENT".equals(sector.kind())) {
                percent = CaseRules.percent(sector.minPercent(), sector.maxPercent(), CASE_RANDOM.nextInt(sector.maxPercent() - sector.minPercent() + 1));
                if (balances == null) balances = repository.activeBalances(session);
                base = CaseRules.percentDelta(balances.getOrDefault(player, 0L), percent);
            } else {
                base = sector.amount();
            }
            rolls.add(new Roll(player, sector.id(), percent, base));
            amounts.put(player, base);
        }
        // Each player has a separate balance; rank modifiers are immutable for this round.
        var rewards = dynamic.rewards(session, round.id(), amounts);
        var insertedPlayers = new java.util.HashSet<UUID>();
        for (int start = 0; start < rolls.size(); start += 500) {
            int end = Math.min(start + 500, rolls.size());
            var values = String.join(",", java.util.Collections.nCopies(end - start, "(?,?,?,?,?,?)"));
            var params = new java.util.ArrayList<Object>();
            for (int i = start; i < end; i++) {
                var roll = rolls.get(i);
                params.add(round.id()); params.add(roll.player()); params.add(roll.sector());
                params.add(roll.percent()); params.add(roll.base()); params.add(rewards.get(roll.player()));
            }
            // RETURNING identifies only new results; conflicts must never create credits.
            insertedPlayers.addAll(db.query("INSERT INTO game_case_results(round_id,player_id,sector_id,percent,base_amount,amount) VALUES "
                + values + " ON CONFLICT DO NOTHING RETURNING player_id", (rs, row) -> rs.getObject(1, UUID.class), params.toArray()));
        }
        var insertedScores = new java.util.LinkedHashMap<UUID, Long>();
        for (var roll : rolls) {
            if (insertedPlayers.contains(roll.player())) insertedScores.put(roll.player(), rewards.get(roll.player()));
        }
        repository.caseScores(session, round.id(), insertedScores);
        dynamic.draw(session, round.id());
        db.update("UPDATE game_rounds SET phase='RESULT', result_at=clock_timestamp() WHERE id=?", round.id());
    }

    /**
     * Состояние кейса для ведущего: проверяет владение сессией, при необходимости
     * доворешивает отложенный расчёт и возвращает полное состояние раунда.
     *
     * @param id идентификатор сессии
     * @param owner идентификатор ведущего
     * @return состояние кейса со списком секторов и результатов всех игроков
     */
    public CaseState caseHost(UUID id, long owner) {
        Session session = repository.hostSession(id, owner);
        if (session.status().equals("RUNNING") && repository.needsSettlement(id)) play.settleLocked(id);
        return play.inRead(() -> caseState(id, null));
    }

    /**
     * Состояние кейса для гостя: проверяет токен игрока и возвращает только его результат.
     * При отложенном расчёте выполняет его под блокировкой сессии.
     *
     * @param id идентификатор сессии
     * @param token токен участника
     * @return состояние кейса с личным результатом игрока
     * @throws IllegalStateException если сессия не запущена или токен не найден
     */
    public CaseState caseGuest(UUID id, String token) {
        Session session = repository.session(id, false);
        if (!session.status().equals("RUNNING")) throw conflict("Игра не идёт");
        UUID player = repository.player(id, token);
        if (repository.needsSettlement(id)) play.settleLocked(id);
        return play.inRead(() -> caseState(id, player));
    }

    /**
     * Ручной запуск кейса ведущим в режиме HOST. Проверяет оптимистическую версию раунда
     * (ожидаемый roundId против текущего) и идемпотентен: повторный вызов в фазе RESULT
     * просто возвращает состояние. Требует фазу AWAIT_RESULT и режим запуска HOST.
     *
     * @param id идентификатор сессии
     * @param owner идентификатор ведущего
     * @param expected roundId раунда, который ведущий ожидал увидеть
     * @return состояние кейса после расчёта
     * @throws IllegalStateException если раунд изменился, не является кейсом или не в AWAIT_RESULT
     */
    public CaseState spinCase(UUID id, long owner, UUID expected) {
        Session session = repository.hostLock(id, owner);
        if (!session.status().equals("RUNNING")) throw conflict("Игра не идёт");
        Round round = repository.current(id);
        if (round == null || !repository.stageType(round).equals("CASE")) throw conflict("Сейчас не кейс");
        if (!round.id().equals(expected)) throw conflict("Раунд изменился");
        if (round.phase().equals("RESULT")) return caseState(id, null);
        String launchMode = db.queryForObject("SELECT launch_mode FROM event_version_case_settings WHERE stage_id=?", String.class, round.stageId());
        if (!"HOST".equals(launchMode)) throw conflict("Кейс запускается автоматически");
        if (!round.phase().equals("AWAIT_RESULT")) throw conflict("Дождитесь запуска кейса");
        settleCase(id, round);
        return caseState(id, null);
    }

    /**
     * Собирает состояние кейса для отображения. В фазе RESULT при viewer=null
     * возвращает результаты всех игроков (вид ведущего), иначе — только результат зрителя.
     *
     * @param session идентификатор сессии
     * @param viewer идентификатор игрока-зрителя или null для общего вида
     * @return состояние кейса с секторами, результатами и текущим временем
     */
    private CaseState caseState(UUID session, UUID viewer) {
        Round round = repository.current(session);
        if (round == null || !repository.stageType(round).equals("CASE")) throw conflict("Сейчас не кейс");
        String launchMode = db.queryForObject("SELECT launch_mode FROM event_version_case_settings WHERE stage_id=?", String.class, round.stageId());
        String title = db.queryForObject("SELECT title FROM event_version_stages WHERE id=?", String.class, round.stageId());
        var sectors = db.query("SELECT id,title,weight,kind,amount,min_percent,max_percent FROM event_version_case_sectors WHERE stage_id=? ORDER BY position",
            (rs, row) -> new CaseSectorView(rs.getObject(1, UUID.class), rs.getString(2), rs.getInt(3), rs.getString(4), rs.getObject(5, Long.class), rs.getObject(6, Integer.class), rs.getObject(7, Integer.class)), round.stageId());
        List<CaseResult> results = List.of();
        CaseResult myResult = null;
        if (round.phase().equals("RESULT")) {
            String sql = """
                SELECT r.player_id, p.name, r.sector_id, s.title, s.kind, s.amount, s.min_percent, s.max_percent, r.percent, r.base_amount, r.amount, balance.total
                FROM game_case_results r
                JOIN session_players p ON p.id=r.player_id
                JOIN event_version_case_sectors s ON s.id=r.sector_id
                LEFT JOIN LATERAL (
                    SELECT coalesce(sum(e.amount),0) AS total
                    FROM game_score_entries e WHERE e.session_id=? AND e.player_id=p.id
                ) balance ON true
                WHERE r.round_id=?
                """ + (viewer == null ? "" : " AND r.player_id=?") + " ORDER BY p.seat";
            Object[] args = viewer == null ? new Object[]{session, round.id()} : new Object[]{session, round.id(), viewer};
            var rows = db.query(sql, (rs, row) -> {
                UUID playerId = rs.getObject(1, UUID.class);
                return new CaseResult(playerId, rs.getString(2), AvatarRegistry.get(playerId), rs.getObject(3, UUID.class), rs.getString(4), rs.getString(5), rs.getObject(6, Long.class), rs.getObject(7, Integer.class), rs.getObject(8, Integer.class), rs.getObject(9, Integer.class), rs.getLong(10), rs.getLong(11), rs.getLong(12));
            }, args);
            if (viewer == null) results = rows;
            else myResult = rows.stream().findFirst().orElse(null);
        }
        return new CaseState(round.id(), round.phase(), launchMode, title, sectors, results, myResult, round.opened(), repository.dbNow());
    }

}
