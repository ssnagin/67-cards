package com.cards.modules.games.api;

import com.cards.modules.games.model.LobbyModels;

import com.cards.modules.games.engine.*;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.enums.ParameterIn;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.UUID;
import java.util.List;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import com.cards.commons.security.CurrentUserId;
import com.cards.commons.web.GlobalExceptionHandler.ErrorResponse;
import lombok.RequiredArgsConstructor;

/**
 * REST-контроллер лобби и игровых сессий ({@link LobbyService}) для эндпоинтов
 * /api: открытие лобби событием, получение и закрытие сессий хоста, вход гостя
 * и авторизованного игрока по идентификатору и секрету запроса входа, выход из
 * лобби. Ответы отдаются без кэширования (no-store); частота попыток входа
 * ограничивается {@link LobbyJoinLimiter}.
 */
@RestController
@RequestMapping("/api")
@Tag(name = "Лобби и сессии", description = "Открытие, управление и посещение игровых лобби и сессий")
@RequiredArgsConstructor
public class LobbyController {
    private final LobbyService lobbies;
    private final LobbyJoinLimiter joinLimiter;
    private final CurrentUserId currentUser;

    /**
     * Открывает игровое лобби для события от имени текущего хоста. При наличии
     * активного лобби требует подтверждения замены (replaceExisting).
     *
     * @param eventId идентификатор события
     * @param replaceExisting заменять ли активное лобби
     * @return данные хоста сессии
     */
    @PostMapping("/events/{eventId}/sessions")
    @Operation(summary = "Открытие лобби события", description = "Создаёт игровое лобби для события и возвращает данные хоста сессии. Вызывается хостом при запуске игры. При наличии активного лобби требуется флаг replaceExisting для его замены. Требует JWT токен авторизации и прав владельца события.")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Лобби успешно открыто"),
        @ApiResponse(responseCode = "400", description = "Некорректные данные запроса"),
        @ApiResponse(responseCode = "401", description = "Пользователь не авторизован"),
        @ApiResponse(responseCode = "403", description = "Доступ запрещен"),
        @ApiResponse(responseCode = "404", description = "Событие не найдено"),
        @ApiResponse(responseCode = "409", description = "Активное лобби уже существует")
    })
    @SecurityRequirement(name = "bearerAuth")
    public ResponseEntity<LobbyModels.HostSession> open(
        @Parameter(description = "Идентификатор события", example = "550e8400-e29b-41d4-a716-446655440000") @PathVariable UUID eventId,
        @Parameter(description = "Заменять ли активное лобби", example = "false") @RequestParam(defaultValue = "false") boolean replaceExisting) {
        return noStore(lobbies.open(eventId, currentUser.getCurrentUserId(), replaceExisting));
    }

    /**
     * Возвращает данные игровой сессии для хоста сессии.
     *
     * @param id идентификатор игровой сессии
     * @return данные хоста сессии
     */
    @GetMapping("/sessions/{id}")
    @Operation(summary = "Получение сессии хоста", description = "Возвращает данные игровой сессии для хоста сессии. Вызывается клиентом хоста при открытии и мониторинге лобби. Требует JWT токен авторизации и прав владельца сессии.")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Сессия успешно получена"),
        @ApiResponse(responseCode = "401", description = "Пользователь не авторизован"),
        @ApiResponse(responseCode = "404", description = "Сессия не найдена")
    })
    @SecurityRequirement(name = "bearerAuth")
    public ResponseEntity<LobbyModels.HostSession> host(@Parameter(description = "Идентификатор игровой сессии", example = "550e8400-e29b-41d4-a716-446655440000") @PathVariable UUID id) {
        return noStore(lobbies.host(id, currentUser.getCurrentUserId()));
    }

    /**
     * Возвращает список активных сессий текущего хоста: запущенные игры и лобби,
     * срок действия которых ещё не истёк.
     *
     * @return список активных сессий
     */
    @GetMapping("/sessions/active")
    @Operation(summary = "Список активных сессий", description = "Возвращает список активных сессий текущего хоста: запущенные игры и лобби, срок действия которых ещё не истёк. Вызывается клиентом хоста для отображения списка активных игр. Требует JWT токен авторизации.")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Список активных сессий успешно получен"),
        @ApiResponse(responseCode = "401", description = "Пользователь не авторизован")
    })
    @SecurityRequirement(name = "bearerAuth")
    public ResponseEntity<List<LobbyModels.ActiveSession>> active() {
        return noStore(lobbies.active(currentUser.getCurrentUserId()));
    }

    /**
     * Закрывает игровую сессию и возвращает её обновлённое состояние.
     *
     * @param id идентификатор игровой сессии
     * @return данные хоста закрытой сессии
     */
    @PostMapping("/sessions/{id}/close")
    @Operation(summary = "Закрытие игровой сессии", description = "Закрывает игровую сессию и возвращает её обновлённое состояние. Вызывается хостом при завершении игры. Требует JWT токен авторизации и прав владельца сессии.")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Сессия успешно закрыта"),
        @ApiResponse(responseCode = "401", description = "Пользователь не авторизован"),
        @ApiResponse(responseCode = "404", description = "Сессия не найдена")
    })
    @SecurityRequirement(name = "bearerAuth")
    public ResponseEntity<LobbyModels.HostSession> close(@Parameter(description = "Идентификатор игровой сессии", example = "550e8400-e29b-41d4-a716-446655440000") @PathVariable UUID id) {
        return noStore(lobbies.close(id, currentUser.getCurrentUserId()));
    }

    /**
     * Исключает игрока из игровой сессии по его идентификатору.
     *
     * @param id идентификатор игровой сессии
     * @param playerId идентификатор исключаемого игрока
     * @return обновлённые данные хоста сессии
     */
    @PostMapping("/sessions/{id}/players/{playerId}/kick")
    @Operation(summary = "Исключение игрока из сессии", description = "Исключает игрока из игровой сессии по его идентификатору. Вызывается хостом при удалении игрока из лобби или игры. Требует JWT токен авторизации и прав владельца сессии.")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Игрок успешно исключен"),
        @ApiResponse(responseCode = "401", description = "Пользователь не авторизован"),
        @ApiResponse(responseCode = "403", description = "Доступ запрещен"),
        @ApiResponse(responseCode = "404", description = "Сессия или игрок не найдены")
    })
    @SecurityRequirement(name = "bearerAuth")
    public ResponseEntity<LobbyModels.HostSession> kick(
        @Parameter(description = "Идентификатор игровой сессии", example = "550e8400-e29b-41d4-a716-446655440000") @PathVariable UUID id,
        @Parameter(description = "Идентификатор игрока", example = "550e8400-e29b-41d4-a716-446655440000") @PathVariable UUID playerId) {
        return noStore(lobbies.kick(id, playerId, currentUser.getCurrentUserId()));
    }

    /**
     * Позволяет гостю присоединиться к игровой лобби по идентификатору и секрету
     * запроса на вход; частота попыток ограничивается по IP-адресу.
     *
     * @param request запрос входа гостя (код комнаты, имя, опционально приглашение и аватар)
     * @param requestId идентификатор запроса входа
     * @param secret секрет запроса входа
     * @param servletRequest servlet-запрос для определения IP-адреса клиента
     * @return результат входа с токеном игрока
     */
    @PostMapping("/lobby/join")
    @Operation(summary = "Вход в лобби по приглашению", description = "Позволяет гостю присоединиться к игровой лобби по идентификатору и секрету запроса на вход. Вызывается клиентом госта при входе в игру. Эндпоинт публичный, частота попыток ограничивается. Возвращает результат входа с токеном игрока.")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Вход выполнен, возвращен результат с токеном игрока"),
        @ApiResponse(responseCode = "400", description = "Некорректные данные запроса"),
        @ApiResponse(responseCode = "404", description = "Лобби не найдено"),
        @ApiResponse(responseCode = "409", description = "Конфликт входа или игрок уже в лобби"),
        @ApiResponse(responseCode = "410", description = "Лобби закрыто или истекло"),
        @ApiResponse(responseCode = "429", description = "Превышен лимит попыток входа")
    })
    @io.swagger.v3.oas.annotations.parameters.RequestBody(description = "Запрос входа гостя: код комнаты, имя игрока, опционально приглашение и аватар", required = true)
    public ResponseEntity<LobbyModels.JoinResult> join(@Valid @RequestBody LobbyModels.JoinRequest request,
        @Parameter(description = "Идентификатор запроса входа (UUID)", example = "550e8400-e29b-41d4-a716-446655440000") @RequestHeader("X-Join-Request-Id") UUID requestId,
        @Parameter(description = "Секрет запроса входа (Base64URL, 32 байта)", example = "c2VjcmV0LWV4YW1wbGUtMzItYnl0ZXMtbG9uZy0xMjM0") @RequestHeader("X-Join-Request-Secret") String secret,
        HttpServletRequest servletRequest) {
        // The socket peer is used unless the server has already applied a trusted proxy configuration.
        joinLimiter.check(servletRequest.getRemoteAddr());
        return noStore(lobbies.join(request, requestId, secret));
    }

    /**
     * Позволяет авторизованному игроку присоединиться к игровой сессии по
     * идентификатору и секрету запроса на вход; частота попыток ограничивается
     * по IP-адресу.
     *
     * @param request запрос входа авторизованного игрока (код комнаты, опционально приглашение и аватар)
     * @param requestId идентификатор запроса входа
     * @param secret секрет запроса входа
     * @param servletRequest servlet-запрос для определения IP-адреса клиента
     * @return результат входа с токеном игрока
     */
    @PostMapping("/sessions/join")
    @Operation(summary = "Вход в сессию по аккаунту", description = "Позволяет авторизованному игроку присоединиться к игровой сессии по идентификатору и секрету запроса на вход. Вызывается клиентом авторизованного игрока при входе в игру. Частота попыток ограничивается. Требует JWT токен авторизации.")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Вход выполнен, возвращен результат с токеном игрока"),
        @ApiResponse(responseCode = "400", description = "Некорректные данные запроса"),
        @ApiResponse(responseCode = "401", description = "Пользователь не авторизован"),
        @ApiResponse(responseCode = "404", description = "Сессия не найдена"),
        @ApiResponse(responseCode = "409", description = "Конфликт входа или игрок уже в сессии"),
        @ApiResponse(responseCode = "410", description = "Сессия закрыта или истекла"),
        @ApiResponse(responseCode = "429", description = "Превышен лимит попыток входа")
    })
    @SecurityRequirement(name = "bearerAuth")
    @io.swagger.v3.oas.annotations.parameters.RequestBody(description = "Запрос входа авторизованного игрока: код комнаты, опционально приглашение и аватар", required = true)
    public ResponseEntity<LobbyModels.JoinResult> joinAccount(@Valid @RequestBody LobbyModels.AccountJoinRequest request,
        @Parameter(description = "Идентификатор запроса входа (UUID)", example = "550e8400-e29b-41d4-a716-446655440000") @RequestHeader("X-Join-Request-Id") UUID requestId,
        @Parameter(description = "Секрет запроса входа (Base64URL, 32 байта)", example = "c2VjcmV0LWV4YW1wbGUtMzItYnl0ZXMtbG9uZy0xMjM0") @RequestHeader("X-Join-Request-Secret") String secret, HttpServletRequest servletRequest) {
        joinLimiter.check(servletRequest.getRemoteAddr());
        return noStore(lobbies.joinAccount(request, requestId, secret, currentUser.getCurrentUserId()));
    }

    /**
     * Возвращает состояние лобби для госта: список игроков и статус сессии.
     *
     * @param id идентификатор лобби
     * @param token токен игрока из заголовка X-Player-Token
     * @return состояние лобби гостя
     */
    @GetMapping("/lobby/{id}")
    @Operation(summary = "Получение состояния лобби гостем", description = "Возвращает состояние лобби для госта по идентификатору лобби и токену игрока. Вызывается клиентом госта при входе и нахождении в лобби. Эндпоинт публичный, доступ подтверждается токеном игрока. Возвращает статус: ожидание, игра, исключен или истекло.")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Состояние лобби успешно получено"),
        @ApiResponse(responseCode = "401", description = "Недействительный токен игрока"),
        @ApiResponse(responseCode = "404", description = "Лобби не найдено"),
        @ApiResponse(responseCode = "410", description = "Лобби закрыто или истекло")
    })
    public ResponseEntity<LobbyModels.GuestSession> guest(
        @Parameter(description = "Идентификатор лобби", example = "550e8400-e29b-41d4-a716-446655440000") @PathVariable UUID id,
        @Parameter(description = "Токен игрока", example = "player-token-example", in = ParameterIn.HEADER) @RequestHeader(value = "X-Player-Token", required = false) String token) {
        return noStore(lobbies.guest(id, token));
    }

    /**
     * Позволяет гостю выйти из игровой лобби.
     *
     * @param id идентификатор лобби
     * @param token токен игрока из заголовка X-Player-Token
     * @return ответ 204 без тела
     */
    @PostMapping("/lobby/{id}/leave")
    @Operation(summary = "Выход игрока из лобби", description = "Позволяет гостю выйти из игровой лобби по идентификатору лобби и токену игрока. Вызывается клиентом госта при покидании лобби. Эндпоинт публичный, доступ подтверждается токеном игрока. Возвращает статус NO CONTENT при успехе.")
    @ApiResponses({
        @ApiResponse(responseCode = "204", description = "Игрок успешно вышел из лобби"),
        @ApiResponse(responseCode = "401", description = "Недействительный токен игрока или игрок не в лобби")
    })
    public ResponseEntity<Void> leave(
        @Parameter(description = "Идентификатор лобби", example = "550e8400-e29b-41d4-a716-446655440000") @PathVariable UUID id,
        @Parameter(description = "Токен игрока", example = "player-token-example", in = ParameterIn.HEADER) @RequestHeader(value = "X-Player-Token", required = false) String token) {
        lobbies.leave(id, token);
        return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
    }

    /**
     * Преобразует исключение лобби в ответ с соответствующим HTTP-статусом;
     * при превышении лимита попыток входа добавляет заголовок Retry-After: 60.
     *
     * @param failure исключение лобби
     * @return ответ с сообщением об ошибке
     */
    @ExceptionHandler(LobbyException.class)
    public ResponseEntity<ErrorResponse> handleLobbyError(LobbyException failure) {
        var response = ResponseEntity.status(failure.status()).cacheControl(CacheControl.noStore());
        if (failure.status() == HttpStatus.TOO_MANY_REQUESTS) response.header(HttpHeaders.RETRY_AFTER, "60");
        return response.body(new ErrorResponse(failure.getMessage()));
    }

    /**
     * Оборачивает тело ответа в 200 OK с заголовком Cache-Control: no-store,
     * чтобы ответы лобби не кэшировались.
     *
     * @param body тело ответа
     * @return ответ без кэширования
     * @param <T> тип результата операции
     */
    private static <T> ResponseEntity<T> noStore(T body) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(body);
    }
}
