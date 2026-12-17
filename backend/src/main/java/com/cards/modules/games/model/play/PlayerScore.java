package com.cards.modules.games.model.play;

import java.util.UUID;

public record PlayerScore(UUID id, String name, String avatar, long balance, long change) {
    public PlayerScore(UUID id, String name, long balance, long change) { this(id, name, null, balance, change); }
}
