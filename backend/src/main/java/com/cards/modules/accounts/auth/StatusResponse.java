package com.cards.modules.accounts.auth;

/**
 * Обёртка для ответа о результате операции без тела данных.
 * Используется, например, после успешной регистрации ({@code Status.OK}).
 *
 * @param status результат операции: {@code OK} при успехе, {@code ERROR} при ошибке
 */
public record StatusResponse(
        Status status
) {}
