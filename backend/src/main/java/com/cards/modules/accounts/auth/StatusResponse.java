package com.cards.modules.accounts.auth;

import io.swagger.v3.oas.annotations.media.Schema;
/**
 * Обёртка для ответа о результате операции без тела данных.
 * Используется, например, после успешной регистрации ({@code Status.OK}).
 *
 * @param status результат операции: {@code OK} при успехе, {@code ERROR} при ошибке
 */
@Schema(description = "Обёртка для ответа о результате операции без тела данных. Используется, например, после успешной регистрации (Status.OK).")
public record StatusResponse(
        @Schema(description = "результат операции: OK при успехе, ERROR при ошибке", example = "RUNNING") Status status
) {}
