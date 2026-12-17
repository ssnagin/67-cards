package com.cards.modules.games.api;

import com.cards.modules.games.model.LobbyModels;

import com.cards.modules.games.engine.*;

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
@RequiredArgsConstructor
public class LobbyController {
    private final LobbyService lobbies;
    private final LobbyJoinLimiter joinLimiter;
    private final CurrentUserId currentUser;

    @PostMapping("/events/{eventId}/sessions")
    public ResponseEntity<LobbyModels.HostSession> open(@PathVariable UUID eventId, @RequestParam(defaultValue = "false") boolean replaceExisting) {
        return noStore(lobbies.open(eventId, currentUser.getCurrentUserId(), replaceExisting));
    }

    @GetMapping("/sessions/{id}")
    public ResponseEntity<LobbyModels.HostSession> host(@PathVariable UUID id) {
        return noStore(lobbies.host(id, currentUser.getCurrentUserId()));
    }

    @GetMapping("/sessions/active")
    public ResponseEntity<List<LobbyModels.ActiveSession>> active() {
        return noStore(lobbies.active(currentUser.getCurrentUserId()));
    }

    @PostMapping("/sessions/{id}/close")
    public ResponseEntity<LobbyModels.HostSession> close(@PathVariable UUID id) {
        return noStore(lobbies.close(id, currentUser.getCurrentUserId()));
    }

    @PostMapping("/sessions/{id}/players/{playerId}/kick")
    public ResponseEntity<LobbyModels.HostSession> kick(@PathVariable UUID id, @PathVariable UUID playerId) {
        return noStore(lobbies.kick(id, playerId, currentUser.getCurrentUserId()));
    }

    @PostMapping("/lobby/join")
    public ResponseEntity<LobbyModels.JoinResult> join(@Valid @RequestBody LobbyModels.JoinRequest request,
        @RequestHeader("X-Join-Request-Id") UUID requestId,
        @RequestHeader("X-Join-Request-Secret") String secret,
        HttpServletRequest servletRequest) {
        // The socket peer is used unless the server has already applied a trusted proxy configuration.
        joinLimiter.check(servletRequest.getRemoteAddr());
        return noStore(lobbies.join(request, requestId, secret));
    }

    @PostMapping("/sessions/join")
    public ResponseEntity<LobbyModels.JoinResult> joinAccount(@Valid @RequestBody LobbyModels.AccountJoinRequest request,
        @RequestHeader("X-Join-Request-Id") UUID requestId,
        @RequestHeader("X-Join-Request-Secret") String secret, HttpServletRequest servletRequest) {
        joinLimiter.check(servletRequest.getRemoteAddr());
        return noStore(lobbies.joinAccount(request, requestId, secret, currentUser.getCurrentUserId()));
    }

    @GetMapping("/lobby/{id}")
    public ResponseEntity<LobbyModels.GuestSession> guest(@PathVariable UUID id,
        @RequestHeader(value = "X-Player-Token", required = false) String token) {
        return noStore(lobbies.guest(id, token));
    }

    @PostMapping("/lobby/{id}/leave")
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
