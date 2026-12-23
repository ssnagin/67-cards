package com.cards.modules.accounts.auth;

/** Presented refresh token is unknown, expired, revoked or reused.
 * Все случаи намеренно неразличимы: клиент получает одинаковый ответ,
 * что не позволяет атакующему определять состояние чужих токенов.
 * Преобразуется в 401 на уровне обработки исключений.
 */
public class InvalidRefreshTokenException extends RuntimeException {
    /**
     * Создаёт исключение с сообщением о том, что сессия истекла
     * и требуется повторный вход.
     */
    public InvalidRefreshTokenException() {
        super("Сессия истекла. Войдите снова.");
    }
}
