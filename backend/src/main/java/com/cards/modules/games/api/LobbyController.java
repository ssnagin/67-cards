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

@RestController
@RequestMapping("/api")
@Tag(name = "Лобби и сессии", description = "Открытие, управление и посещение игровых лобби и сессий")
@RequiredArgsConstructor
public class LobbyController {
    private final LobbyService lobbies;
    private final LobbyJoinLimiter joinLimiter;
    private final CurrentUserId currentUser;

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
    @Parameter(description = "Идентификатор события")
    public ResponseEntity<LobbyModels.HostSession> open(@PathVariable UUID eventId, @RequestParam(defaultValue = "false") boolean replaceExisting) {
        return noStore(lobbies.open(eventId, currentUser.getCurrentUserId(), replaceExisting));
    }

    @GetMapping("/sessions/{id}")
    @Operation(summary = "Получение сессии хоста", description = "Возвращает данные игровой сессии для хоста сессии. Вызывается клиентом хоста при открытии и мониторинге лобби. Требует JWT токен авторизации и прав владельца сессии.")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Сессия успешно получена"),
        @ApiResponse(responseCode = "401", description = "Пользователь не авторизован"),
        @ApiResponse(responseCode = "404", description = "Сессия не найдена")
    })
    @SecurityRequirement(name = "bearerAuth")
    @Parameter(description = "Идентификатор игровой сессии")
    public ResponseEntity<LobbyModels.HostSession> host(@PathVariable UUID id) {
        return noStore(lobbies.host(id, currentUser.getCurrentUserId()));
    }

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

    @PostMapping("/sessions/{id}/close")
    @Operation(summary = "Закрытие игровой сессии", description = "Закрывает игровую сессию и возвращает её обновлённое состояние. Вызывается хостом при завершении игры. Требует JWT токен авторизации и прав владельца сессии.")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Сессия успешно закрыта"),
        @ApiResponse(responseCode = "401", description = "Пользователь не авторизован"),
        @ApiResponse(responseCode = "404", description = "Сессия не найдена")
    })
    @SecurityRequirement(name = "bearerAuth")
    @Parameter(description = "Идентификатор игровой сессии")
    public ResponseEntity<LobbyModels.HostSession> close(@PathVariable UUID id) {
        return noStore(lobbies.close(id, currentUser.getCurrentUserId()));
    }

    @PostMapping("/sessions/{id}/players/{playerId}/kick")
    @Operation(summary = "Исключение игрока из сессии", description = "Исключает игрока из игровой сессии по его идентификатору. Вызывается хостом при удалении игрока из лобби или игры. Требует JWT токен авторизации и прав владельца сессии.")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Игрок успешно исключен"),
        @ApiResponse(responseCode = "401", description = "Пользователь не авторизован"),
        @ApiResponse(responseCode = "403", description = "Доступ запрещен"),
        @ApiResponse(responseCode = "404", description = "Сессия или игрок не найдены")
    })
    @SecurityRequirement(name = "bearerAuth")
    @Parameter(description = "Идентификатор игровой сессии")
    @Parameter(description = "Идентификатор игрока")
    public ResponseEntity<LobbyModels.HostSession> kick(@PathVariable UUID id, @PathVariable UUID playerId) {
        return noStore(lobbies.kick(id, playerId, currentUser.getCurrentUserId()));
    }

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
    public ResponseEntity<LobbyModels.JoinResult> join(@Valid @RequestBody LobbyModels.JoinRequest request,
        @RequestHeader("X-Join-Request-Id") UUID requestId,
        @RequestHeader("X-Join-Request-Secret") String secret,
        HttpServletRequest servletRequest) {
        // The socket peer is used unless the server has already applied a trusted proxy configuration.
        joinLimiter.check(servletRequest.getRemoteAddr());
        return noStore(lobbies.join(request, requestId, secret));
    }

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
    public ResponseEntity<LobbyModels.JoinResult> joinAccount(@Valid @RequestBody LobbyModels.AccountJoinRequest request,
        @RequestHeader("X-Join-Request-Id") UUID requestId,
        @RequestHeader("X-Join-Request-Secret") String secret, HttpServletRequest servletRequest) {
        joinLimiter.check(servletRequest.getRemoteAddr());
        return noStore(lobbies.joinAccount(request, requestId, secret, currentUser.getCurrentUserId()));
    }

    @GetMapping("/lobby/{id}")
    @Operation(summary = "Получение состояния лобби гостем", description = "Возвращает состояние лобби для госта по идентификатору лобби и токену игрока. Вызывается клиентом госта при входе и нахождении в лобби. Эндпоинт публичный, доступ подтверждается токеном игрока. Возвращает статус: ожидание, игра, исключен или истекло.")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Состояние лобби успешно получено"),
        @ApiResponse(responseCode = "401", description = "Недействительный токен игрока"),
        @ApiResponse(responseCode = "404", description = "Лобби не найдено"),
        @ApiResponse(responseCode = "410", description = "Лобби закрыто или истекло")
    })
    @Parameter(description = "Токен игрока", in = ParameterIn.HEADER)
    @Parameter(description = "Идентификатор лобби")
    public ResponseEntity<LobbyModels.GuestSession> guest(@PathVariable UUID id,
        @RequestHeader(value = "X-Player-Token", required = false) String token) {
        return noStore(lobbies.guest(id, token));
    }

    @PostMapping("/lobby/{id}/leave")
    @Operation(summary = "Выход игрока из лобби", description = "Позволяет гостю выйти из игровой лобби по идентификатору лобби и токену игрока. Вызывается клиентом госта при покидании лобби. Эндпоинт публичный, доступ подтверждается токеном игрока. Возвращает статус NO CONTENT при успехе.")
    @ApiResponses({
        @ApiResponse(responseCode = "204", description = "Игрок успешно вышел из лобби"),
        @ApiResponse(responseCode = "401", description = "Недействительный токен игрока или игрок не в лобби")
    })
    @Parameter(description = "Токен игрока", in = ParameterIn.HEADER)
    @Parameter(description = "Идентификатор лобби")
    public ResponseEntity<Void> leave(@PathVariable UUID id, @RequestHeader(value = "X-Player-Token", required = false) String token) {
        lobbies.leave(id, token);
        return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
    }

    @ExceptionHandler(LobbyException.class)
    public ResponseEntity<ErrorResponse> handleLobbyError(LobbyException failure) {
        var response = ResponseEntity.status(failure.status()).cacheControl(CacheControl.noStore());
        if (failure.status() == HttpStatus.TOO_MANY_REQUESTS) response.header(HttpHeaders.RETRY_AFTER, "60");
        return response.body(new ErrorResponse(failure.getMessage()));
    }

    private static <T> ResponseEntity<T> noStore(T body) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(body);
    }
}
