package com.cards.modules.games.model.play;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record AuctionState(UUID roundId, String phase, AuctionLot lot, Long currentBid, UUID leaderId,
                               String leaderName, String leaderAvatar, long minimumBid, Instant opensAt, Instant deadline, String closeMode,
                               UUID winnerId, String winnerName, String winnerAvatar, Long winningBid, UUID viewerId, Long myBid,
                               Long balance, List<AuctionBid> bids, Instant serverNow) {}
