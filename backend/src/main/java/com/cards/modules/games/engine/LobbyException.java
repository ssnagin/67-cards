package com.cards.modules.games.engine;

import org.springframework.http.HttpStatus;

/**
 * Исключение бизнес-логики лобби и игровых сессий, несущее HTTP-статус ответа.
 * Используется сервисами лобби и игровым движком для сигнализации о конфликтах,
 * отсутствии ресурсов, истёкших сессиях и превышении лимитов; преобразуется
 * в {@code ErrorResponse} контроллерами.
 */
public final class LobbyException extends RuntimeException {
    private final HttpStatus status;

    /**
     * Создаёт исключение с HTTP-статусом и сообщением для клиента.
     *
     * @param status HTTP-статус, который будет возвращён в ответе API
     * @param message понятное пользователю описание причины ошибки
     */
    public LobbyException(HttpStatus status, String message) {
        super(message);
        this.status = status;
    }

    /**
     * Возвращает HTTP-статус, соответствующий ошибке.
     *
     * @return статус ответа API
     */
    public HttpStatus status() {
        return status;
    }
}
