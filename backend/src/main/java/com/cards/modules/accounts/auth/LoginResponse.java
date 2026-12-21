package com.cards.modules.accounts.auth;

import io.swagger.v3.oas.annotations.media.Schema;
/**
 * Успешный ответ на запрос входа или обновления токена.
 * Возвращает пару токенов: короткий access-токен для запросов и refresh-токен для обновления.
 *
 * @param accessToken  access-токен для авторизации запросов к API
 * @param tokenType    тип токена в заголовке Authorization (всегда "Bearer")
 * @param refreshToken refresh-токен для получения новой пары токенов
 */
@Schema(description = "Успешный ответ на запрос входа или обновления токена. Возвращает пару токенов: короткий access-токен для запросов и refresh-токен для обновления.")
public record LoginResponse(@Schema(description = "access-токен для авторизации запросов к API", example = "eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiJtYXJpYUBleGFtcGxlLmNvbSJ9.signature") String accessToken, @Schema(description = "тип токена в заголовке Authorization (всегда \"Bearer\")", example = "Bearer") String tokenType, @Schema(description = "refresh-токен для получения новой пары токенов", example = "refresh-token-example") String refreshToken) {}
