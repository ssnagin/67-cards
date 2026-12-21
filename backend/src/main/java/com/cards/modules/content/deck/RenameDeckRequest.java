package com.cards.modules.content.deck;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * Запрос на переименование колоды. Содержит только новый заголовок: он обязателен
 * и не может превышать 200 символов. Остальные поля колоды этим запросом не изменяются.
 *
 * @param title новый заголовок колоды; обязателен, максимум 200 символов
 */
@Schema(description = "Запрос на переименование колоды. Содержит только новый заголовок: он обязателен и не может превышать 200 символов. Остальные поля колоды этим запросом не изменяются.")
public record RenameDeckRequest(@Schema(description = "новый заголовок колоды; обязателен, максимум 200 символов", example = "История России") @NotBlank @Size(max = 200) String title) {}
