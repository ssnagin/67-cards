package com.cards.modules.content.card;

import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.validation.constraints.Pattern;
import org.springframework.data.annotation.Id;
import org.springframework.data.annotation.Transient;
import org.springframework.data.annotation.TypeAlias;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;

import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.util.List;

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
    private List<String> quizOptions;
    private Integer correctOption;

    // Null means the legacy single-correct-option representation.
    private List<Integer> correctOptions;
    @Pattern(regexp = "ANY|ALL")
    private String answerRule;
    private String categoryId;
    @Min(1) @Max(1000000) private Integer points;
    @Transient
    @JsonIgnore
    private boolean categoryIdPresent;
    public void setCategoryId(String categoryId) { this.categoryId = categoryId; this.categoryIdPresent = true; }

    @Pattern(regexp = "[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}")
    private String imageId;
    @org.springframework.data.annotation.Transient
    @com.fasterxml.jackson.annotation.JsonIgnore
    private boolean imageIdPresent;

    public void setImageId(String imageId) {
        this.imageId = imageId;
        this.imageIdPresent = true;
    }
    // Старые карточки могут не иметь позиции до первого сохранения порядка.
    private Integer position;
    // Отсутствующая глубина старых карточек соответствует корневому уровню (0).
    @Min(0)
    @Max(64)
    private Integer depth;
}
