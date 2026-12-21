package com.cards.modules.content.deck;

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
public record DeckCategory(@Id String id, @Indexed String deckId, String title, int position) {}
