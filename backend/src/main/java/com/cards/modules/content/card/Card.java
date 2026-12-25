package com.cards.modules.content.card;

import com.fasterxml.jackson.annotation.JsonIgnore;
import io.swagger.v3.oas.annotations.media.Schema;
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

/**
 * Карточка колоды — элемент контента с лицевой ({@code front}) и обратной ({@code back}) сторонами.
 * Хранится в MongoDB (коллекция {@code cards}) и принадлежит колоде через {@code deckId};
 * поддерживает викторину (варианты ответа), «свою игру» (категория, стоимость) и иерархию (позиция, глубина).
 */
@Schema(description = "Карточка колоды: лицевая и обратная стороны, варианты ответа викторины, категория и стоимость вопроса «Своей игры».")
@Document(collection = "cards")
@TypeAlias("com.cards.content.card.Card")
@Getter
@Setter
@NoArgsConstructor
public class Card {
    /** Идентификатор документа (Mongo ObjectId как строка). */
    @Id
    @Schema(description = "Идентификатор карточки (Mongo ObjectId)", example = "665f1a2b3c4d5e6f7a8b9c0d")
    private String id;

    // Индекс нужен для выборки и удаления карточек по колоде.
    @Indexed
    @Schema(description = "Идентификатор колоды, которой принадлежит карточка", example = "665f1a2b3c4d5e6f7a8b9c0d")
    private String deckId;          // ← decks.id из Mongo
    /** Лицевая сторона карточки (например, вопрос). */
    @Schema(description = "Лицевая сторона карточки (вопрос)")
    private CardSide front;
    /** Обратная сторона карточки (например, ответ). */
    @Schema(description = "Обратная сторона карточки (ответ)")
    private CardSide back;
    /** Варианты ответа викторины; их индексы используются в {@code correctOption}/{@code correctOptions}. */
    @Schema(description = "Варианты ответа викторины в порядке отображения")
    private List<String> quizOptions;
    /** Устаревший индекс единственного правильного варианта в {@code quizOptions}. */
    @Schema(description = "Устаревший индекс единственного правильного варианта (0-based)", example = "1")
    private Integer correctOption;

    // Null means the legacy single-correct-option representation.
    @Schema(description = "Индексы всех правильных вариантов (0-based); null у старых карточек с одним ответом")
    private List<Integer> correctOptions;
    /**
     * Правило ответа на вопрос с несколькими правильными вариантами: {@code ANY} — достаточно любого,
     * {@code ALL} — нужны все; {@code null} трактуется как {@code ANY}.
     */
    @Pattern(regexp = "ANY|ALL")
    @Schema(description = "Правило ответа для нескольких правильных вариантов", example = "ANY", allowableValues = {"ANY", "ALL"})
    private String answerRule;
    /** Идентификатор категории колоды ({@code deck_categories.id}); {@code null} — карточка без категории. */
    @Schema(description = "Идентификатор категории колоды или null", example = "665f1a2b3c4d5e6f7a8b9c0e")
    private String categoryId;
    /** Стоимость карточки на поле «Своей игры» (1..1000000); при отсутствии считается равной 100. */
    @Min(1) @Max(1000000) @Schema(description = "Стоимость вопроса «Своей игры» в очках", example = "100")
    private Integer points;
    /**
     * Технический признак того, что {@code categoryId} задан явно (нужен для частичных обновлений).
     * В MongoDB не сохраняется и в JSON не попадает.
     */
    @Transient
    @JsonIgnore
    private boolean categoryIdPresent;
    /**
     * Задаёт категорию карточки и помечает поле как явно переданное.
     *
     * @param categoryId идентификатор категории или {@code null}
     */
    public void setCategoryId(String categoryId) { this.categoryId = categoryId; this.categoryIdPresent = true; }

    /** Идентификатор изображения карточки (UUID); проверяется регулярным выражением. */
    @Pattern(regexp = "[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}")
    @Schema(description = "Идентификатор изображения карточки (UUID)", example = "550e8400-e29b-41d4-a716-446655440000")
    private String imageId;
    /** Технический признак того, что {@code imageId} задан явно; в MongoDB не сохраняется и в JSON не попадает. */
    @org.springframework.data.annotation.Transient
    @com.fasterxml.jackson.annotation.JsonIgnore
    private boolean imageIdPresent;

    /**
     * Задаёт изображение карточки и помечает поле как явно переданное.
     *
     * @param imageId идентификатор изображения (UUID)
     */
    public void setImageId(String imageId) {
        this.imageId = imageId;
        this.imageIdPresent = true;
    }
    // Старые карточки могут не иметь позиции до первого сохранения порядка.
    @Schema(description = "Позиция карточки в списке колоды", example = "0")
    private Integer position;
    // Отсутствующая глубина старых карточек соответствует корневому уровню (0).
    @Min(0)
    @Max(64)
    @Schema(description = "Глубина вложенности карточки (0 — корневой уровень)", example = "0")
    private Integer depth;
}
