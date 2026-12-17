package com.cards.modules.games.engine;

import org.springframework.http.HttpStatus;

public final class LobbyException extends RuntimeException {
    private final HttpStatus status;

    public LobbyException(HttpStatus status, String message) {
        super(message);
        this.status = status;
    }

    public HttpStatus status() {
        return status;
    }
}