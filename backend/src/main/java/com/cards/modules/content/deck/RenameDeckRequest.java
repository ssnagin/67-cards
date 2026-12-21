package com.cards.modules.content.deck;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * Запрос на переименование колоды. Содержит только новый заголовок: он обязателен
 * и не может превышать 200 символов. Остальные поля колоды этим запросом не изменяются.
 *
 * @param title новый заголовок колоды; обязателен, максимум 200 символов
 */
public record RenameDeckRequest(@NotBlank @Size(max = 200) String title) {}
