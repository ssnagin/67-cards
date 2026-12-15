package com.cards.modules.content.deck;

import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;

/** A category belongs to a single collection, not an individual game draft. */
@Document(collection = "deck_categories")
public record DeckCategory(@Id String id, @Indexed String deckId, String title, int position) {}
