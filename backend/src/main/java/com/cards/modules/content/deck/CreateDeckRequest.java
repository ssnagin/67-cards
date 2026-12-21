package com.cards.modules.content.deck;

import io.swagger.v3.oas.annotations.media.Schema;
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
@Schema(description = "Запрос на создание колоды. Заголовок обязателен и не может превышать 200 символов; описание — необязательное, до 2000 символов. Если type не передан (null), колода создаётся в обычном режиме (NORMAL); признак публичности принимает значение false по умолчанию.")
public record CreateDeckRequest(
  @Schema(description = "заголовок колоды; обязателен, максимум 200 символов", example = "История России") @NotBlank
  @Size(max = 200)
  String title,

  @Schema(description = "описание колоды; необязательно, максимум 2000 символов", example = "Вопросы по истории России XX века") @Size(max = 2000)
  String description,

  @Schema(description = "признак публичного доступа к колоде", example = "true") boolean isPublic,

  @Schema(description = "игровой режим колоды; может быть null (тогда используется NORMAL)", example = "QUIZ") DeckType type
) {}
