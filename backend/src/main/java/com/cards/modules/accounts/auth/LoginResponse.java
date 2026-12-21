package com.cards.modules.accounts.auth;

/**
 * Успешный ответ на запрос входа или обновления токена.
 * Возвращает пару токенов: короткий access-токен для запросов и refresh-токен для обновления.
 *
 * @param accessToken  access-токен для авторизации запросов к API
 * @param tokenType    тип токена в заголовке Authorization (всегда "Bearer")
 * @param refreshToken refresh-токен для получения новой пары токенов
 */
public record LoginResponse(String accessToken, String tokenType, String refreshToken) {}
