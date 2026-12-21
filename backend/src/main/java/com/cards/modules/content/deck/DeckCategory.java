package com.cards.modules.content.deck;

import io.swagger.v3.oas.annotations.media.Schema;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;

/**
 * A category belongs to a single collection, not an individual game draft.
 *
 * @param id       идентификатор документа (Mongo ObjectId как строка)
 * @param deckId   идентификатор родительской колоды ({@code decks.id}); проиндексирован для выборки категорий колоды
 * @param title    название категории
 * @param position порядковый номер категории внутри колоды (сортировка по возрастанию)
 */
@Document(collection = "deck_categories")
@Schema(description = "A category belongs to a single collection, not an individual game draft.")
public record DeckCategory(@Schema(description = "идентификатор документа (Mongo ObjectId как строка)", example = "550e8400-e29b-41d4-a716-446655440000") @Id String id, @Schema(description = "идентификатор родительской колоды (decks.id); проиндексирован для выборки категорий колоды", example = "665f1a2b3c4d5e6f7a8b9c0d") @Indexed String deckId, @Schema(description = "название категории", example = "История России") String title, @Schema(description = "порядковый номер категории внутри колоды (сортировка по возрастанию)", example = "0") int position) {}
