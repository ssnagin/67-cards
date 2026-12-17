package com.cards.modules.games.engine.modes;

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
/** AuctionMode operations run inside the session transaction managed by PlayService. */
public final class AuctionMode {
    private final PlayService play;
    private final JdbcTemplate db;
    private final PlayRepository repository;
    public record AuctionConfig(int minimumStep, int extensionSeconds, String closeMode, String stepType) {}
    public AuctionMode(PlayService play, JdbcTemplate db, PlayRepository repository) {
        this.play = play; this.db = db; this.repository = repository;
    }

    public AuctionConfig auctionConfig(UUID stage) {
        return db.queryForObject("SELECT minimum_step,extension_seconds,close_mode,step_type FROM event_version_auction_settings WHERE stage_id=?",
            (rs, row) -> new AuctionConfig(rs.getInt(1), rs.getInt(2), rs.getString(3), rs.getString(4)), stage);
    }

    public void openAuction(UUID session, UUID stage, int sequence, UUID lot) {
        Instant opens = repository.dbNow().plusSeconds(6);
        int seconds = db.queryForObject("SELECT seconds FROM event_version_stages WHERE id=?", Integer.class, stage);
        AuctionConfig config = auctionConfig(stage);
        Timestamp deadline = "TIMED".equals(config.closeMode()) ? Timestamp.from(opens.plusSeconds(seconds)) : null;
        UUID round = UUID.randomUUID();
        db.update("INSERT INTO game_rounds(id,session_id,stage_id,sequence_no,phase,opened_at,deadline) VALUES (?,?,?,?,'PREPARING',?,?)", round, session, stage, sequence, Timestamp.from(opens), deadline);
        db.update("INSERT INTO game_auction_rounds(round_id,stage_id,lot_id) VALUES (?,?,?)", round, stage, lot);
    }

    public AuctionState auctionHost(UUID session, long owner) {
        Session opened = repository.hostSession(session, owner);
        if (opened.status().equals("RUNNING") && repository.needsSettlement(session)) play.settleLocked(session);
        return play.inRead(() -> auctionState(session, null));
    }

    public AuctionState auctionGuest(UUID session, String token) {
        Session opened = repository.session(session, false);
        if (!opened.status().equals("RUNNING")) throw conflict("Игра не идёт");
        UUID playerId = repository.player(session, token);
        if (repository.needsSettlement(session)) play.settleLocked(session);
        return play.inRead(() -> auctionState(session, playerId));
    }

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

    public AuctionBid topActiveBid(UUID roundId) {
        return activeBids(roundId).stream().findFirst().orElse(null);
    }

    private List<AuctionBid> activeBids(UUID roundId) {
        return db.query("""
            SELECT b.id,b.player_id,p.name,b.amount,b.accepted_at FROM game_auction_bids b
            JOIN session_players p ON p.id=b.player_id
            WHERE b.round_id=? AND p.left_at IS NULL AND p.kicked_at IS NULL
            ORDER BY b.amount DESC,b.accepted_at,b.id
            """, (rs, row) -> { UUID playerId = rs.getObject(2, UUID.class); return new AuctionBid(rs.getObject(1, UUID.class), playerId, rs.getString(3), AvatarRegistry.get(playerId), rs.getLong(4), rs.getTimestamp(5).toInstant()); }, roundId);
    }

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
