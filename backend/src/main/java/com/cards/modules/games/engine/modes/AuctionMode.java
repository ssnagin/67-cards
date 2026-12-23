package com.cards.modules.games.engine.modes;

import io.swagger.v3.oas.annotations.media.Schema;
import com.cards.modules.games.engine.AvatarRegistry;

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

import com.cards.modules.games.rules.AuctionRules;
/**
 * Операции режима «Аукцион»: открытие раунда торгов, приём ставок и закрытие лота.
 * Класс инкапсулирует бизнес-логику аукциона поверх транзакции сессии, которой управляет PlayService;
 * все команды пишутся в таблицы game_rounds, game_auction_rounds и game_auction_bids.
 * Жизненный цикл раунда: PREPARING (отсчёт до открытия) → OPEN (идут торги) → RESULT (лот продан).
 * Режим закрытия задаётся настройкой сцены: TIMED (дедлайн с продлением ставками) или HOST (закрывает ведущий).
 */
public final class AuctionMode {
    private final PlayService play;
    private final JdbcTemplate db;
    private final PlayRepository repository;
    /**
     * Настройки текущего аукциона: шаг повышения, окно продления, режим закрытия и тип шага.
     *
     * @param minimumStep минимальный шаг повышения ставки
     * @param extensionSeconds окно продления дедлайна в секундах
     * @param closeMode режим закрытия: TIMED или HOST
     * @param stepType тип шага: LINEAR или EXPONENTIAL
     */
    public record AuctionConfig(
            @Schema(description = "Минимальный шаг повышения ставки", example = "10") int minimumStep,
            @Schema(description = "Окно продления дедлайна в секундах", example = "15") int extensionSeconds,
            @Schema(description = "Режим закрытия: TIMED или HOST", example = "TIMED") String closeMode,
            @Schema(description = "Тип шага: LINEAR или EXPONENTIAL", example = "LINEAR") String stepType
    ) {}
    /**
     * Сохраняет зависимости режима: сервис игры (для расчёта баланса и списаний),
     * JDBC-шаблон (для прямых запросов к настройкам и раундам) и репозиторий сессий.
     *
     * @param play сервис игры, предоставляющий транзакции и операции с балансом
     * @param db JDBC-шаблон для чтения настроек сцены и записи раундов
     * @param repository репозиторий сессий, игроков и баллов
     */
    public AuctionMode(PlayService play, JdbcTemplate db, PlayRepository repository) {
        this.play = play; this.db = db; this.repository = repository;
    }

    /**
     * Читает настройки аукциона сцены из event_version_auction_settings.
     * Используется при открытии раунда, приёме ставки и закрытии торгов.
     *
     * @param stage идентификатор сцены (стадии) аукциона
     * @return настройки: минимальный шаг, длительность окна продления, режим закрытия и тип шага
     */
    public AuctionConfig auctionConfig(UUID stage) {
        return db.queryForObject("SELECT minimum_step,extension_seconds,close_mode,step_type FROM event_version_auction_settings WHERE stage_id=?",
            (rs, row) -> new AuctionConfig(rs.getInt(1), rs.getInt(2), rs.getString(3), rs.getString(4)), stage);
    }

    /**
     * Открывает новый раунд аукциона для лота и создаёт связку раунд–лот в game_auction_rounds.
     * Вызывается PlayService.openNext под блокировкой сессии; фаза раунда — PREPARING,
     * открытие наступает через 6 секунд, чтобы клиенты успели получить состояние.
     * В режиме TIMED выставляется дедлайн равный длительности сцены от момента открытия.
     *
     * @param session идентификатор игровой сессии
     * @param stage идентификатор сцены аукциона
     * @param sequence порядковый номер раунда в сессии
     * @param lot идентификатор лота из event_version_auction_lots
     */
    public void openAuction(UUID session, UUID stage, int sequence, UUID lot) {
        Instant opens = repository.dbNow().plusSeconds(6);
        int seconds = db.queryForObject("SELECT seconds FROM event_version_stages WHERE id=?", Integer.class, stage);
        AuctionConfig config = auctionConfig(stage);
        Timestamp deadline = "TIMED".equals(config.closeMode()) ? Timestamp.from(opens.plusSeconds(seconds)) : null;
        UUID round = UUID.randomUUID();
        db.update("INSERT INTO game_rounds(id,session_id,stage_id,sequence_no,phase,opened_at,deadline) VALUES (?,?,?,?,'PREPARING',?,?)", round, session, stage, sequence, Timestamp.from(opens), deadline);
        db.update("INSERT INTO game_auction_rounds(round_id,stage_id,lot_id) VALUES (?,?,?)", round, stage, lot);
    }

    /**
     * Возвращает состояние аукциона для ведущего. Проверяет владение игрой без блокировки,
     * при необходимости довершает просроченный раунд и читает снимок в изолированной транзакции.
     * Ведущему не передаётся список ставок наблюдателя (viewer == null).
     *
     * @param session идентификатор игровой сессии
     * @param owner идентификатор владельца (ведущего) события
     * @return состояние экрана аукциона для ведущего
     */
    public AuctionState auctionHost(UUID session, long owner) {
        Session opened = repository.hostSession(session, owner);
        if (opened.status().equals("RUNNING") && repository.needsSettlement(session)) play.settleLocked(session);
        return play.inRead(() -> auctionState(session, null));
    }

    /**
     * Возвращает состояние аукциона для игрока-гостя. Требует статус RUNNING сессии,
     * определяет игрока по токену и при необходимости довершает просроченный раунд.
     * В снимок включаются данные наблюдателя: его ставка и баланс.
     *
     * @param session идентификатор игровой сессии
     * @param token токен подключения игрока
     * @return состояние экрана аукциона для игрока
     * @throws com.cards.modules.games.engine.LobbyException если игра не идёт или токен недействителен
     */
    public AuctionState auctionGuest(UUID session, String token) {
        Session opened = repository.session(session, false);
        if (!opened.status().equals("RUNNING")) throw conflict("Игра не идёт");
        UUID playerId = repository.player(session, token);
        if (repository.needsSettlement(session)) play.settleLocked(session);
        return play.inRead(() -> auctionState(session, playerId));
    }

    /**
     * Принимает ставку игрока в текущем раунде аукциона. Команда идемпотентна по commandId:
     * первичный ключ записи ставки равен commandId, поэтому повтор той же команды с теми же
     * параметрами возвращает текущее состояние, а повтор с другими параметрами отклоняется.
     * Проверяются: активный OPEN-раунд того же id, режим TIMED по дедлайну, минимальная ставка
     * и достаточность баланса. При ставке внутри окна продления дедлайн сдвигается вперёд.
     *
     * @param session идентификатор игровой сессии
     * @param token токен подключения игрока
     * @param roundId ожидаемый идентификатор текущего раунда (оптимистическая версия)
     * @param commandId идентификатор команды клиента, служащий ключом идемпотентности ставки
     * @param amount сумма ставки в баллах
     * @return состояние аукциона после приёма ставки
     * @throws com.cards.modules.games.engine.LobbyException если раунд закрыт, ставка некорректна или commandId занят
     */
    public AuctionState auctionBid(UUID session, String token, UUID roundId, UUID commandId, long amount) {
        repository.lockRunning(session);
        UUID playerId = repository.player(session, token);
        var existing = db.query("SELECT r.session_id,b.round_id,b.player_id,b.amount FROM game_auction_bids b JOIN game_rounds r ON r.id=b.round_id WHERE b.id=?", (rs, row) -> new Object[]{rs.getObject(1,UUID.class),rs.getObject(2,UUID.class),rs.getObject(3,UUID.class),rs.getLong(4)}, commandId).stream().findFirst();
        if (existing.isPresent()) {
            var old = existing.get();
            if (!old[0].equals(session) || !old[1].equals(roundId) || !old[2].equals(playerId) || !old[3].equals(amount)) throw conflict("Идентификатор ставки уже использован");
            return auctionState(session, playerId);
        }
        play.settleDue(session);
        Round round = repository.current(session);
        if (round == null || !round.id().equals(roundId) || !repository.stageType(round).equals("AUCTION") || !round.phase().equals("OPEN")) throw conflict("Торги закрыты");
        AuctionConfig config = auctionConfig(round.stageId());
        Instant now = repository.dbNow();
        if ("TIMED".equals(config.closeMode()) && (round.deadline() == null || !now.isBefore(round.deadline()))) throw conflict("Торги закрыты");
        AuctionState state = auctionState(session, playerId);
        if (amount < state.minimumBid()) throw conflict("Ставка ниже минимальной следующей ставки");
        if (amount > state.balance()) throw conflict("Недостаточно баллов для ставки");
        db.update("INSERT INTO game_auction_bids(id,round_id,player_id,amount) VALUES (?,?,?,?)", commandId, roundId, playerId, amount);
        Instant extended = AuctionRules.extendedDeadline(now, round.deadline(), config.extensionSeconds(), config.closeMode());
        if (extended != null && !extended.equals(round.deadline())) db.update("UPDATE game_rounds SET deadline=? WHERE id=?", Timestamp.from(extended), roundId);
        return auctionState(session, playerId);
    }

    /**
     * Закрывает торги по команде ведущего. Проверяет владение игрой и что текущий раунд
     * совпадает с ожидаемым expected (оптимистическая версия). Если раунд уже в фазе RESULT,
     * команда идемпотентна и просто возвращает состояние. Иначе раунд должен быть в фазе OPEN.
     *
     * @param session идентификатор игровой сессии
     * @param owner идентификатор владельца (ведущего) события
     * @param expected ожидаемый идентификатор закрываемого раунда
     * @return состояние аукциона после закрытия торгов
     * @throws com.cards.modules.games.engine.LobbyException если игра не идёт или раунд изменился
     */
    public AuctionState auctionClose(UUID session, long owner, UUID expected) {
        Session locked = repository.hostLock(session, owner);
        if (!locked.status().equals("RUNNING")) throw conflict("Игра не идёт");
        Round round = repository.current(session);
        if (round == null || !round.id().equals(expected) || !repository.stageType(round).equals("AUCTION")) throw conflict("Раунд изменился");
        if (round.phase().equals("RESULT")) return auctionState(session, null);
        if (!round.phase().equals("OPEN")) throw conflict("Торги пока не открыты");
        closeAuctionRound(session, round);
        return auctionState(session, null);
    }

    /**
     * Завершает раунд аукциона: выбирает победителя среди активных ставок, списывает выигрышную
     * сумму с его баланса и переводит раунд в фазу RESULT. Победителем становится автор самой
     * высокой принятой ставки среди не покинувших игру игроков; если ставок не было, лот остаётся
     * непроданным. Вызывается при ручном закрытии ведущим и при истечении дедлайна в TIMED-режиме.
     *
     * @param session идентификатор игровой сессии
     * @param round закрываемый раунд аукциона
     * @throws com.cards.modules.games.engine.LobbyException если у победителя недостаточно баллов для оплаты
     */
    public void closeAuctionRound(UUID session, Round round) {
        // The highest accepted bid of an active participant always wins and sets the payment.
        AuctionBid selected = topActiveBid(round.id());
        if (selected != null) {
            if (repository.balance(session, selected.playerId()) < selected.amount()) throw conflict("У победителя недостаточно баллов для оплаты лота");
            repository.score(session, selected.playerId(), round.id(), "AUCTION", -selected.amount());
            db.update("UPDATE game_auction_rounds SET winner_id=?,winning_bid=? WHERE round_id=?", selected.playerId(), selected.amount(), round.id());
        }
        db.update("UPDATE game_rounds SET phase='RESULT',result_at=clock_timestamp() WHERE id=?", round.id());
    }

    /**
     * Возвращает самую высокую активную ставку раунда или null, если принятых ставок нет.
     * Используется PlayService для резервирования баланса под действующую ставку лидера.
     *
     * @param roundId идентификатор раунда аукциона
     * @return наиболее высокая активная ставка или null
     */
    public AuctionBid topActiveBid(UUID roundId) {
        return activeBids(roundId).stream().findFirst().orElse(null);
    }

    /**
     * Возвращает список активных ставок раунда отсортированный по убыванию суммы,
     * с детерминированным тай-брейком по времени принятия и идентификатору ставки.
     * Ставки игроков, покинувших игру или удалённых, исключаются.
     *
     * @param roundId идентификатор раунда аукциона
     * @return отсортированный список активных ставок
     */
    private List<AuctionBid> activeBids(UUID roundId) {
        return db.query("""
            SELECT b.id,b.player_id,p.name,b.amount,b.accepted_at FROM game_auction_bids b
            JOIN session_players p ON p.id=b.player_id
            WHERE b.round_id=? AND p.left_at IS NULL AND p.kicked_at IS NULL
            ORDER BY b.amount DESC,b.accepted_at,b.id
            """, (rs, row) -> { UUID playerId = rs.getObject(2, UUID.class); return new AuctionBid(rs.getObject(1, UUID.class), playerId, rs.getString(3), AvatarRegistry.get(playerId), rs.getLong(4), rs.getTimestamp(5).toInstant()); }, roundId);
    }

    /**
     * Собирает снимок состояния аукциона для текущего раунда сцены. Требует, чтобы текущий
     * раунд был типа AUCTION. Формирует лот, лидера, минимальную следующую ставку, победителя
     * (если раунд закрыт) и, для игрока-наблюдателя, его ставку и баланс. Ведущему (viewer == null)
     * список ставок не передаётся.
     *
     * @param session идентификатор игровой сессии
     * @param viewer идентификатор игрока-наблюдателя или null для ведущего
     * @return состояние экрана аукциона
     * @throws com.cards.modules.games.engine.LobbyException если сейчас не аукцион
     */
    private AuctionState auctionState(UUID session, UUID viewer) {
        Round round = repository.current(session);
        if (round == null || !repository.stageType(round).equals("AUCTION")) throw conflict("Сейчас не аукцион");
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
        record Winner(UUID id, String name, String avatar, Long bid) {}
        var winner = db.query("SELECT ar.winner_id,w.name,ar.winning_bid FROM game_auction_rounds ar LEFT JOIN session_players w ON w.id=ar.winner_id WHERE ar.round_id=?",
            (rs, row) -> { UUID winnerId = rs.getObject(1, UUID.class); return new Winner(winnerId, rs.getString(2), AvatarRegistry.get(winnerId), rs.getObject(3, Long.class)); }, round.id()).stream().findFirst().orElse(new Winner(null, null, null, null));
        Long myBid = null;
        Long viewerBalance = null;
        if (viewer != null) {
            viewerBalance = repository.balance(session, viewer);
            myBid = db.query("SELECT amount FROM game_auction_bids WHERE round_id=? AND player_id=? ORDER BY amount DESC LIMIT 1", (rs, row) -> rs.getLong(1), round.id(), viewer).stream().findFirst().orElse(null);
        }
        return new AuctionState(round.id(), round.phase(), lot, top == null ? null : top.amount(),
            top == null ? null : top.playerId(), top == null ? null : top.playerName(), top == null ? null : top.playerAvatar(), minimum,
            round.opened(), round.deadline(), config.closeMode(), winner.id(), winner.name(), winner.avatar(), winner.bid(),
            viewer, myBid, viewerBalance, viewer == null ? bids : List.of(), repository.dbNow());
    }

}
