package com.cards.modules.games.model.play;

import java.util.List;
import java.util.UUID;

public record BoardCategory(UUID id, String title, List<BoardQuestion> questions) {}
