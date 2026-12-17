package com.cards.modules.accounts.auth;

/** Presented refresh token is unknown, expired, revoked or reused. */
public class InvalidRefreshTokenException extends RuntimeException {
    public InvalidRefreshTokenException() {
        super("Сессия истекла. Войдите снова.");
    }
}
