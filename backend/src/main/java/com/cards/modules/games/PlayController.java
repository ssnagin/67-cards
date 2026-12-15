package com.cards.modules.games;

import com.cards.commons.security.CurrentUserId;
import com.cards.commons.web.GlobalExceptionHandler.ErrorResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Max;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api")
@RequiredArgsConstructor
public class PlayController {
    private final PlayService play;
    private final CurrentUserId currentUser;
    public record Next(@NotNull UUID roundId) {}
    public record Choice(@NotNull UUID roundId, @NotNull @Min(0) Integer option) {}
    public record Bet(@NotNull UUID roundId, @NotNull @Min(0) @Max(1) Integer outcome, @NotNull @Min(0) Long amount, @NotNull @Min(0) Long expectedRevision) {}
    public record AutoAdvanceRequest(@Min(3) @Max(120) Integer seconds, @Min(3) @Max(120) Integer delay) {}
    @GetMapping("/sessions/{id}/auto-advance") public ResponseEntity<PlayService.AutoAdvance> autoAdvance(@PathVariable UUID id) { return noStore(play.autoAdvance(id, currentUser.getCurrentUserId(), null, false)); }
    @PutMapping("/sessions/{id}/auto-advance") public ResponseEntity<PlayService.AutoAdvance> autoAdvance(@PathVariable UUID id, @Valid @RequestBody AutoAdvanceRequest request) { return noStore(play.autoAdvance(id, currentUser.getCurrentUserId(), request.seconds(), request.delay(), true)); }
    @PostMapping("/sessions/{id}/game/start") public ResponseEntity<PlayService.View> start(@PathVariable UUID id) { return noStore(play.start(id, currentUser.getCurrentUserId())); }
    @GetMapping("/sessions/{id}/game") public ResponseEntity<PlayService.View> host(@PathVariable UUID id) { return noStore(play.hostView(id, currentUser.getCurrentUserId())); }
    @PostMapping("/sessions/{id}/game/next") public ResponseEntity<PlayService.View> next(@PathVariable UUID id, @Valid @RequestBody Next request) { return noStore(play.next(id, currentUser.getCurrentUserId(), request.roundId())); }
    @PostMapping("/sessions/{id}/game/close-round") public ResponseEntity<PlayService.View> closeRound(@PathVariable UUID id, @Valid @RequestBody Next request) { return noStore(play.closeRound(id, currentUser.getCurrentUserId(), request.roundId())); }
    @PostMapping("/sessions/{id}/game/resolve") public ResponseEntity<PlayService.View> resolve(@PathVariable UUID id, @Valid @RequestBody Choice request) { return noStore(play.resolve(id, currentUser.getCurrentUserId(), request.roundId(), request.option())); }
    @GetMapping("/lobby/{id}/game") public ResponseEntity<PlayService.View> guest(@PathVariable UUID id, @RequestHeader(value="X-Player-Token", required=false) String token) { return noStore(play.guestView(id, token)); }
    @PostMapping("/lobby/{id}/game/answer") public ResponseEntity<PlayService.View> answer(@PathVariable UUID id, @RequestHeader(value="X-Player-Token", required=false) String token, @Valid @RequestBody Choice request) { return noStore(play.answer(id, token, request.roundId(), request.option())); }
    @PostMapping("/lobby/{id}/game/bet") public ResponseEntity<PlayService.View> bet(@PathVariable UUID id, @RequestHeader(value="X-Player-Token", required=false) String token, @Valid @RequestBody Bet request) { return noStore(play.bet(id, token, request.roundId(), request.outcome(), request.amount(), request.expectedRevision())); }
    @ExceptionHandler(LobbyException.class) public ResponseEntity<ErrorResponse> error(LobbyException e) { return ResponseEntity.status(e.status()).cacheControl(CacheControl.noStore()).body(new ErrorResponse(e.getMessage())); }
    private static <T> ResponseEntity<T> noStore(T body) { return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(body); }
}
