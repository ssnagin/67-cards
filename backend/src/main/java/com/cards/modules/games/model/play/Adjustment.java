package com.cards.modules.games.model.play;

import java.time.Instant;
import java.util.UUID;

public record Adjustment(UUID id, UUID playerId, String playerName, String playerAvatar, long authorId, long amount, String reason, Instant createdAt) {
    public Adjustment(UUID id, UUID playerId, String playerName, long authorId, long amount, String reason, Instant createdAt) {
        this(id, playerId, playerName, null, authorId, amount, reason, createdAt);
    }
}
