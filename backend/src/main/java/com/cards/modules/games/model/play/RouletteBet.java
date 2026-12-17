package com.cards.modules.games.model.play;

import java.util.UUID;

public record RouletteBet(UUID id, String kind, Integer number, long amount) {}
