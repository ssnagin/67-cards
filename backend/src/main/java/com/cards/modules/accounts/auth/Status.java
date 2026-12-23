package com.cards.modules.accounts.auth;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * Статус результата простой операции аутентификации: OK при успехе и ERROR при ошибке.
 */
@Schema(description = "Статус результата операции: OK или ERROR.")
public enum Status {
    /** Операция выполнена успешно. */
    @Schema(description = "Операция выполнена успешно")
    OK,
    /** Операция завершилась ошибкой. */
    @Schema(description = "Операция завершилась ошибкой")
    ERROR
}
