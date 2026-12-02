package com.cards.modules.content.card;

import org.springframework.data.annotation.Id;
import org.springframework.data.annotation.TypeAlias;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;

import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Document(collection = "cards")
@TypeAlias("com.cards.content.card.Card")
@Getter
@Setter
@NoArgsConstructor
public class Card {
    @Id
    private String id;

    // Индекс нужен для выборки и удаления карточек по колоде.
    @Indexed
    private String deckId;          // ← decks.id из Mongo
    private CardSide front;
    private CardSide back;
    private java.util.List<String> quizOptions;
    private Integer correctOption;
    // Старые карточки могут не иметь позиции до первого сохранения порядка.
    private Integer position;
    // Отсутствующая глубина старых карточек соответствует корневому уровню (0).
    @Min(0)
    @Max(64)
    private Integer depth;
}
