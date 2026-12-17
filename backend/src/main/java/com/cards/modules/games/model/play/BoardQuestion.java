package com.cards.modules.games.model.play;

import java.util.UUID;

public record BoardQuestion(UUID id, int points, boolean played) {}
