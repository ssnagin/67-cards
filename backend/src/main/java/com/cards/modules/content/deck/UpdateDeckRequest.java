package com.cards.modules.content.deck;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * Запрос на обновление полей колоды (заголовок, описание, публичность).
 * Заголовок обязателен и не может превышать 200 символов; описание —
 * необязательное, до 2000 символов. Игровой режим через этот запрос не меняется.
 *
 * @param title       новый заголовок колоды; обязателен, максимум 200 символов
 * @param description новое описание колоды; необязательно, максимум 2000 символов
 * @param isPublic    новый признак публичного доступа к колоде
 */
@Schema(description = "Запрос на обновление полей колоды (заголовок, описание, публичность). Заголовок обязателен и не может превышать 200 символов; описание — необязательное, до 2000 символов. Игровой режим через этот запрос не меняется.")
public record UpdateDeckRequest(
  @Schema(description = "новый заголовок колоды; обязателен, максимум 200 символов", example = "История России") @NotBlank
  @Size(max = 200)
  String title,

  @Schema(description = "новое описание колоды; необязательно, максимум 2000 символов", example = "Вопросы по истории России XX века") @Size(max = 2000)
  String description,

  @Schema(description = "новый признак публичного доступа к колоде", example = "true") boolean isPublic
) {}
