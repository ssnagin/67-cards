package com.cards.modules.content.deck;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record GameModeRequest(@NotBlank @Size(max = 200) String title, @NotNull DeckType type) {}
