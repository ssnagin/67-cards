package com.cards.modules.accounts.profile;

import io.swagger.v3.oas.annotations.media.Schema;
/**
 * Краткий ответ с данными пользователя.
 *
 * @param id    идентификатор пользователя
 * @param email адрес электронной почты
 * @param role  роль пользователя (имя константы {@code Role})
 */
@Schema(description = "Краткий ответ с данными пользователя.")
public record ProfileResponse(@Schema(description = "идентификатор пользователя", example = "550e8400-e29b-41d4-a716-446655440000") Long id, @Schema(description = "адрес электронной почты", example = "maria@example.com") String email, @Schema(description = "роль пользователя (имя константы Role)", example = "USER") String role) {}
