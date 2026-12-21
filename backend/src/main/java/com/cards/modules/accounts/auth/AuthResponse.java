package com.cards.modules.accounts.auth;

/**
 * Публичные данные аутентифицированного пользователя.
 * Используется как ответ с описанием текущей учётной записи (без чувствительных полей).
 *
 * @param id    идентификатор пользователя
 * @param email email учётной записи
 * @param role  роль пользователя (см. {@code Role}, сериализуется как строка)
 */
public record AuthResponse(Long id, String email, String role){}