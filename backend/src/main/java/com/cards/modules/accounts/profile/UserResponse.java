package com.cards.modules.accounts.profile;

/**
 * Ответ с данными пользователя для клиента (GET и PATCH /api/users/me).
 *
 * @param id          идентификатор пользователя
 * @param username    никнейм пользователя
 * @param email       адрес электронной почты
 * @param role        роль пользователя (имя константы {@code Role})
 * @param description описание профиля (может отсутствовать)
 */
public record UserResponse(Long id, String username, String email, String role, String description) {}
