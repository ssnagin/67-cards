package com.cards.modules.content.deck;

import java.time.Instant;

import org.springframework.data.annotation.Id;
import org.springframework.data.annotation.TypeAlias;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;

import com.fasterxml.jackson.annotation.JsonProperty;

import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * Колода — контейнер карточек, принадлежащих одному пользователю.
 * Хранится в MongoDB (коллекция {@code decks}); карточки ссылаются на неё через поле {@code deckId}.
 */
@Document(collection = "decks")
@TypeAlias("com.cards.content.deck.Deck")
@Getter
@Setter
@NoArgsConstructor
public class Deck {
    @Id
    private String id;              // Mongo ObjectId как строка
    @Indexed
    private Long ownerId;           // ← users.id из Postgres
    /** Название колоды. */
    private String title;
    /** Игровой режим колоды; по умолчанию {@link DeckType#NORMAL}. */
    private DeckType type = DeckType.NORMAL;

    /**
     * Возвращает тип колоды; для легаси-документов без поля {@code type} подставляется {@link DeckType#NORMAL}.
     *
     * @return тип колоды, никогда не {@code null}
     */
    public DeckType getType() { return type == null ? DeckType.NORMAL : type; }
    /** Описание колоды; может отсутствовать. */
    private String description;
    /** Признак публичности: видна ли колода другим пользователям. */
    private boolean isPublic;
    /** Момент создания колоды. */
    private Instant createdAt;
    /** Момент последнего изменения колоды. */
    private Instant updatedAt;
    // Category order is updated as one MongoDB document; absent on legacy decks.
    private java.util.List<String> categoryOrder;

    /**
     * Jackson по умолчанию назвал бы свойство "public"; контракт API использует "isPublic".
     * Lombok не генерирует дубль, потому что геттер уже объявлен.
     *
     * @return признак публичности колоды
     */
    @JsonProperty("isPublic")
    public boolean isPublic() {
        return isPublic;
    }
}
