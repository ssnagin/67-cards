package com.cards.modules.games.model.play;

import java.time.Instant;
import java.util.UUID;

public record AuctionBid(UUID id, UUID playerId, String playerName, long amount, Instant acceptedAt) {}
