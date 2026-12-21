package com.cards.modules.accounts.profile;

import io.swagger.v3.oas.annotations.media.Schema;
/**
 * Ответ с данными пользователя для клиента (GET и PATCH /api/users/me).
 *
 * @param id          идентификатор пользователя
 * @param username    никнейм пользователя
 * @param email       адрес электронной почты
 * @param role        роль пользователя (имя константы {@code Role})
 * @param description описание профиля (может отсутствовать)
 */
@Schema(description = "Ответ с данными пользователя для клиента (GET и PATCH /api/users/me).")
public record UserResponse(@Schema(description = "идентификатор пользователя", example = "550e8400-e29b-41d4-a716-446655440000") Long id, @Schema(description = "никнейм пользователя", example = "maria_ivanova") String username, @Schema(description = "адрес электронной почты", example = "maria@example.com") String email, @Schema(description = "роль пользователя (имя константы Role)", example = "USER") String role, @Schema(description = "описание профиля (может отсутствовать)", example = "Вопросы по истории России XX века") String description) {}
