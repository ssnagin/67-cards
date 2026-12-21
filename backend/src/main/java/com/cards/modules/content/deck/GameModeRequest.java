package com.cards.modules.content.deck;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * Запрос на смену игрового режима и заголовка колоды. Режим задаётся явно
 * ({@code @NotNull}); переключение на {@link DeckType#NORMAL} запрещено на уровне
 * сервиса ({@code IllegalArgumentException}). Содержимое карточек при смене режима
 * не перезаписывается и не удаляется.
 *
 * @param title новый заголовок колоды; обязателен, максимум 200 символов
 * @param type  новый игровой режим; обязателен, {@link DeckType#NORMAL} недопустим
 */
public record GameModeRequest(@NotBlank @Size(max = 200) String title, @NotNull DeckType type) {}
