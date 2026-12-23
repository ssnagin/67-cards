package com.cards.modules.content.deck;

import io.swagger.v3.oas.annotations.media.Schema;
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
@Schema(description = "Колода карточек: контейнер контента, принадлежащий пользователю, с названием, режимом игры и признаком публичности.")
@Document(collection = "decks")
@TypeAlias("com.cards.content.deck.Deck")
@Getter
@Setter
@NoArgsConstructor
public class Deck {
    @Id
    @Schema(description = "Идентификатор колоды (Mongo ObjectId)", example = "665f1a2b3c4d5e6f7a8b9c0d")
    private String id;              // Mongo ObjectId как строка
    @Indexed
    @Schema(description = "Идентификатор владельца колоды (users.id)", example = "42")
    private Long ownerId;           // ← users.id из Postgres
    /** Название колоды. */
    @Schema(description = "Название колоды", example = "История России")
    private String title;
    /** Игровой режим колоды; по умолчанию {@link DeckType#NORMAL}. */
    @Schema(description = "Игровой режим колоды", example = "NORMAL")
    private DeckType type = DeckType.NORMAL;

    /**
     * Возвращает тип колоды; для легаси-документов без поля {@code type} подставляется {@link DeckType#NORMAL}.
     *
     * @return тип колоды, никогда не {@code null}
     */
    public DeckType getType() { return type == null ? DeckType.NORMAL : type; }
    /** Описание колоды; может отсутствовать. */
    @Schema(description = "Описание колоды", example = "Вопросы по истории России XX века")
    private String description;
    /** Признак публичности: видна ли колода другим пользователям. */
    @Schema(description = "Признак публичности: видна ли колода другим пользователям", example = "false")
    private boolean isPublic;
    /** Момент создания колоды. */
    @Schema(description = "Момент создания колоды (UTC)", example = "2026-12-21T12:00:00Z")
    private Instant createdAt;
    /** Момент последнего изменения колоды. */
    @Schema(description = "Момент последнего изменения колоды (UTC)", example = "2026-12-21T12:00:00Z")
    private Instant updatedAt;
    // Category order is updated as one MongoDB document; absent on legacy decks.
    @Schema(description = "Порядок категорий колоды «Своя игра»; отсутствует у старых колод")
    private java.util.List<String> categoryOrder;

    /**
     * Jackson по умолчанию назвал бы свойство "public"; контракт API использует "isPublic".
     * Lombok не генерирует дубль, потому что геттер уже объявлен.
     *
     * @return признак публичности колоды
     */
    @JsonProperty("isPublic")
    @Schema(description = "Признак публичности: видна ли колода другим пользователям", example = "false")
    public boolean isPublic() {
        return isPublic;
    }
}
