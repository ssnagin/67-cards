package com.cards.modules.content.card;

import io.swagger.v3.oas.annotations.media.Schema;
import org.springframework.data.annotation.TypeAlias;

import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * Блок контента — элементарная единица содержимого стороны карточки (текст, изображение, таблица и т.п.).
 * Встраивается в {@link CardSide} и хранится внутри документа карточки.
 */
@Schema(description = "Блок контента стороны карточки: текст, изображение, таблица или иной структурный элемент.")
@Getter
@Setter
@NoArgsConstructor
@TypeAlias("com.cards.content.card.ContentBlock")
public class ContentBlock {
    /** Тип блока: text, image, table и т. п. */
    @Schema(description = "Тип блока контента", example = "text")
    private String type;          // "text", "image", "table", ...
    /** Текстовое содержимое блока (для type=text). */
    @Schema(description = "Текст блока для типа text", example = "Санкт-Петербург был основан в 1703 году.")
    private String content;       // для text
    /** Идентификатор загруженного файла (для type=image/file). */
    @Schema(description = "Идентификатор файла в хранилище для типа image/file", example = "550e8400-e29b-41d4-a716-446655440000")
    private String fileId;        // для image/file (GridFS ObjectId или S3 key)
    /** Альтернативный URL файла блока. */
    @Schema(description = "Альтернативный URL файла блока", example = "/api/decks/665f1a2b3c4d5e6f7a8b9c0d/images/550e8400-e29b-41d4-a716-446655440000")
    private String url;           // альтернатива fileId
    /** Структурированные данные блока (ячейки таблицы и т. п.). */
    @Schema(description = "Структурированные данные блока (например, строки таблицы)")
    private Object data;          // для table и прочих структур
}
