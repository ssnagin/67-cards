package com.cards.modules.games.model.play;

import java.util.UUID;

public record AuctionBid(UUID id, UUID playerId, String playerName, String playerAvatar, long amount, java.time.Instant acceptedAt) {
    public AuctionBid(UUID id, UUID playerId, String playerName, long amount, java.time.Instant acceptedAt) {
        this(id, playerId, playerName, null, amount, acceptedAt);
    }
}
