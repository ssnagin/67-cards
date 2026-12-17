package com.cards.modules.games.model.play;

import java.util.UUID;

public record CaseSectorView(UUID id, String title, int weight, String kind, Long amount, Integer minPercent, Integer maxPercent) {}
