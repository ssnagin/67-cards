package com.cards.modules.content.deck;

import io.swagger.v3.oas.annotations.media.Schema;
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
@Schema(description = "Запрос на смену игрового режима и заголовка колоды. Режим задаётся явно (@NotNull); переключение на NORMAL запрещено на уровне сервиса (IllegalArgumentException). Содержимое карточек при смене режима не перезаписывается и не удаляется.")
public record GameModeRequest(@Schema(description = "новый заголовок колоды; обязателен, максимум 200 символов", example = "История России") @NotBlank @Size(max = 200) String title, @Schema(description = "новый игровой режим; обязателен, NORMAL недопустим", example = "QUIZ") @NotNull DeckType type) {}
