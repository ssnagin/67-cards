package com.cards.modules.accounts.profile;

/**
 * Краткий ответ с данными пользователя.
 *
 * @param id    идентификатор пользователя
 * @param email адрес электронной почты
 * @param role  роль пользователя (имя константы {@code Role})
 */
public record ProfileResponse(Long id, String email, String role) {}
