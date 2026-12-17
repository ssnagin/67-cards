package com.cards.modules.games.model.play;

import java.util.UUID;

public record PlayerScore(UUID id, String name, long balance, long change) {}
