package com.cards.modules.content.deck;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * Запрос на создание колоды. Заголовок обязателен и не может превышать 200 символов;
 * описание — необязательное, до 2000 символов. Если {@code type} не передан
 * ({@code null}), колода создаётся в обычном режиме ({@link DeckType#NORMAL});
 * признак публичности принимает значение {@code false} по умолчанию.
 *
 * @param title       заголовок колоды; обязателен, максимум 200 символов
 * @param description описание колоды; необязательно, максимум 2000 символов
 * @param isPublic    признак публичного доступа к колоде
 * @param type        игровой режим колоды; может быть {@code null} (тогда используется {@link DeckType#NORMAL})
 */
public record CreateDeckRequest(
  @NotBlank
  @Size(max = 200)
  String title,

  @Size(max = 2000)
  String description,

  boolean isPublic,

  DeckType type
) {}
