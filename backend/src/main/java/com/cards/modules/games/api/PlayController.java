package com.cards.modules.games.api;

import com.cards.modules.games.model.play.*;
import com.cards.modules.games.engine.*;
import com.cards.commons.security.CurrentUserId;
import com.cards.commons.web.GlobalExceptionHandler.ErrorResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Max;
import java.util.List;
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

    public record JeopardySelection(
        @NotNull UUID roundId,
        @NotNull UUID questionId
    ) {}

    public record JeopardyJudgement(
        @NotNull UUID roundId,
        @NotNull Boolean correct,
        UUID respondentId
    ) {}

    public record Next(
        @NotNull UUID roundId
    ) {}

    public record RouletteBetRequest(
        @NotNull UUID roundId,
        @NotNull UUID commandId,
        @NotNull String kind,
        Integer number,
        @Min(1) @Max(1000000) long amount
    ) {}

    public record Choice(
        @NotNull UUID roundId,
        @NotNull @Min(0) Integer option
    ) {}

    public record AnswerChoice(
        @NotNull UUID roundId,
        Integer option,
        List<Integer> options
    ) {
        @jakarta.validation.constraints.AssertTrue
        public boolean isValid() {
            return (options == null && option != null && option >= 0)
                || (option == null && options != null && !options.isEmpty()
                    && options.size() <= 100
                    && options.stream().allMatch(i -> i != null && i >= 0));
        }

        public List<Integer> selected() {
            return options != null ? options : option != null ? List.of(option) : List.of();
        }
    }

    public record Bet(
        @NotNull UUID roundId,
        @NotNull @Min(0) @Max(1) Integer outcome,
        @NotNull @Min(0) Long amount,
        @NotNull @Min(0) Long expectedRevision
    ) {}

    public record AdjustmentRequest(
        @NotNull UUID commandId,
        @NotNull UUID playerId,
        @NotNull Long amount,
        @NotNull String reason
    ) {}

    public record AutoAdvanceRequest(
        @Min(3) @Max(120) Integer seconds,
        @Min(3) @Max(120) Integer delay
    ) {}

    public record AuctionBid(
        @NotNull UUID roundId,
        @NotNull UUID commandId,
        @NotNull @Min(0) Long amount
    ) {}

    @GetMapping("/sessions/{id}/game/auction")
    public ResponseEntity<AuctionState> auctionHost(@PathVariable UUID id) {
        return noStore(play.auctionHost(id, currentUser.getCurrentUserId()));
    }

    @GetMapping("/lobby/{id}/game/auction")
    public ResponseEntity<AuctionState> auctionGuest(
        @PathVariable UUID id,
        @RequestHeader(value = "X-Player-Token", required = false) String token
    ) {
        return noStore(play.auctionGuest(id, token));
    }

    @PostMapping("/lobby/{id}/game/auction/bid")
    public ResponseEntity<AuctionState> auctionBid(
        @PathVariable UUID id,
        @RequestHeader(value = "X-Player-Token", required = false) String token,
        @Valid @RequestBody AuctionBid request
    ) {
        return noStore(
            play.auctionBid(
                id,
                token,
                request.roundId(),
                request.commandId(),
                request.amount()
            )
        );
    }

    @PostMapping("/sessions/{id}/game/auction/close")
    public ResponseEntity<AuctionState> auctionClose(
        @PathVariable UUID id,
        @Valid @RequestBody Next request
    ) {
        return noStore(
            play.auctionClose(id, currentUser.getCurrentUserId(), request.roundId())
        );
    }

    @GetMapping("/sessions/{id}/auto-advance")
    public ResponseEntity<AutoAdvance> autoAdvance(@PathVariable UUID id) {
        return noStore(
            play.autoAdvance(id, currentUser.getCurrentUserId(), null, false)
        );
    }

    @PutMapping("/sessions/{id}/auto-advance")
    public ResponseEntity<AutoAdvance> autoAdvance(
        @PathVariable UUID id,
        @Valid @RequestBody AutoAdvanceRequest request
    ) {
        return noStore(
            play.autoAdvance(
                id,
                currentUser.getCurrentUserId(),
                request.seconds(),
                request.delay(),
                true
            )
        );
    }

    @GetMapping("/sessions/{id}/game/adjustments")
    public ResponseEntity<List<Adjustment>> adjustments(@PathVariable UUID id) {
        return noStore(play.adjustments(id, currentUser.getCurrentUserId()));
    }

    @PostMapping("/sessions/{id}/game/adjustments")
    public ResponseEntity<View> adjust(
        @PathVariable UUID id,
        @Valid @RequestBody AdjustmentRequest request
    ) {
        return noStore(
            play.adjust(
                id,
                currentUser.getCurrentUserId(),
                request.commandId(),
                request.playerId(),
                request.amount(),
                request.reason()
            )
        );
    }

    @PostMapping("/sessions/{id}/game/start")
    public ResponseEntity<View> start(@PathVariable UUID id) {
        return noStore(play.start(id, currentUser.getCurrentUserId()));
    }

    @GetMapping("/sessions/{id}/game")
    public ResponseEntity<View> host(@PathVariable UUID id) {
        return noStore(play.hostView(id, currentUser.getCurrentUserId()));
    }

    @PostMapping("/sessions/{id}/game/next")
    public ResponseEntity<View> next(
        @PathVariable UUID id,
        @Valid @RequestBody Next request
    ) {
        return noStore(
            play.next(id, currentUser.getCurrentUserId(), request.roundId())
        );
    }

    @PostMapping("/sessions/{id}/game/close-round")
    public ResponseEntity<View> closeRound(
        @PathVariable UUID id,
        @Valid @RequestBody Next request
    ) {
        return noStore(
            play.closeRound(id, currentUser.getCurrentUserId(), request.roundId())
        );
    }

    @PostMapping("/sessions/{id}/game/resolve")
    public ResponseEntity<View> resolve(
        @PathVariable UUID id,
        @Valid @RequestBody Choice request
    ) {
        return noStore(
            play.resolve(id, currentUser.getCurrentUserId(), request.roundId(), request.option())
        );
    }

    @PostMapping("/sessions/{id}/game/reveal-preset")
    public ResponseEntity<View> revealPreset(
        @PathVariable UUID id,
        @Valid @RequestBody Next request
    ) {
        return noStore(
            play.revealPresetMarket(id, currentUser.getCurrentUserId(), request.roundId())
        );
    }

    @PostMapping("/sessions/{id}/game/market/video/start")
    public ResponseEntity<View> startMarketVideo(
        @PathVariable UUID id,
        @Valid @RequestBody Next request
    ) {
        return noStore(
            play.startMarketVideo(id, currentUser.getCurrentUserId(), request.roundId())
        );
    }

    @PostMapping("/sessions/{id}/game/market/video/finished")
    public ResponseEntity<View> finishMarketVideo(
        @PathVariable UUID id,
        @Valid @RequestBody Next request
    ) {
        return noStore(
            play.finishMarketVideo(id, currentUser.getCurrentUserId(), request.roundId(), false)
        );
    }

    @PostMapping("/sessions/{id}/game/market/video/skip")
    public ResponseEntity<View> skipMarketVideo(
        @PathVariable UUID id,
        @Valid @RequestBody Next request
    ) {
        return noStore(
            play.finishMarketVideo(id, currentUser.getCurrentUserId(), request.roundId(), true)
        );
    }

    @GetMapping("/sessions/{id}/display/jeopardy")
    public ResponseEntity<JeopardyState> jeopardyDisplay(@PathVariable UUID id) {
        return noStore(
            play.jeopardyDisplay(id, currentUser.getCurrentUserId())
        );
    }

    @GetMapping("/sessions/{id}/game/jeopardy")
    public ResponseEntity<JeopardyState> jeopardyHost(@PathVariable UUID id) {
        return noStore(
            play.jeopardyHost(id, currentUser.getCurrentUserId())
        );
    }

    @GetMapping("/lobby/{id}/game/jeopardy")
    public ResponseEntity<JeopardyState> jeopardyGuest(
        @PathVariable UUID id,
        @RequestHeader(value = "X-Player-Token", required = false) String token
    ) {
        return noStore(play.jeopardyGuest(id, token));
    }

    @PostMapping("/sessions/{id}/game/jeopardy/select")
    public ResponseEntity<View> jeopardySelect(
        @PathVariable UUID id,
        @Valid @RequestBody JeopardySelection request
    ) {
        return noStore(
            play.selectJeopardy(id, currentUser.getCurrentUserId(), request.roundId(), request.questionId())
        );
    }

    @PostMapping("/lobby/{id}/game/jeopardy/select")
    public ResponseEntity<View> jeopardyPlayerSelect(
        @PathVariable UUID id,
        @RequestHeader(value = "X-Player-Token", required = false) String token,
        @Valid @RequestBody JeopardySelection request
    ) {
        return noStore(
            play.selectJeopardyPlayer(id, token, request.roundId(), request.questionId())
        );
    }

    @PostMapping("/sessions/{id}/game/jeopardy/close-vote")
    public ResponseEntity<View> jeopardyCloseVote(
        @PathVariable UUID id,
        @Valid @RequestBody Next request
    ) {
        return noStore(
            play.closeJeopardyVote(id, currentUser.getCurrentUserId(), request.roundId())
        );
    }

    @PostMapping("/sessions/{id}/game/jeopardy/judge")
    public ResponseEntity<View> jeopardyJudge(
        @PathVariable UUID id,
        @Valid @RequestBody JeopardyJudgement request
    ) {
        return noStore(
            play.judgeJeopardy(
                id,
                currentUser.getCurrentUserId(),
                request.roundId(),
                request.correct(),
                request.respondentId(),
                true
            )
        );
    }

    @PostMapping("/lobby/{id}/game/jeopardy/ready")
    public ResponseEntity<JeopardyBuzzer.Receipt> jeopardyReady(
        @PathVariable UUID id,
        @RequestHeader(value = "X-Player-Token", required = false) String token,
        @Valid @RequestBody Next request
    ) {
        return noStore(
            play.readyJeopardy(id, token, request.roundId())
        );
    }

    @PostMapping("/lobby/{id}/game/jeopardy/answer")
    public ResponseEntity<View> jeopardyAnswer(
        @PathVariable UUID id,
        @RequestHeader(value = "X-Player-Token", required = false) String token,
        @Valid @RequestBody AnswerChoice request
    ) {
        return noStore(
            play.answerJeopardy(id, token, request.roundId(), request.selected())
        );
    }

    @GetMapping("/sessions/{id}/game/case")
    public ResponseEntity<CaseState> caseHost(@PathVariable UUID id) {
        return noStore(play.caseHost(id, currentUser.getCurrentUserId()));
    }

    @GetMapping("/lobby/{id}/game/case")
    public ResponseEntity<CaseState> caseGuest(
        @PathVariable UUID id,
        @RequestHeader(value = "X-Player-Token", required = false) String token
    ) {
        return noStore(play.caseGuest(id, token));
    }

    @PostMapping("/sessions/{id}/game/case/spin")
    public ResponseEntity<CaseState> caseSpin(
        @PathVariable UUID id,
        @Valid @RequestBody Next request
    ) {
        return noStore(
            play.spinCase(id, currentUser.getCurrentUserId(), request.roundId())
        );
    }

    @GetMapping("/sessions/{id}/game/roulette")
    public ResponseEntity<RouletteState> rouletteHost(@PathVariable UUID id) {
        return noStore(play.rouletteHost(id, currentUser.getCurrentUserId()));
    }

    @GetMapping("/lobby/{id}/game/roulette")
    public ResponseEntity<RouletteState> rouletteGuest(
        @PathVariable UUID id,
        @RequestHeader(value = "X-Player-Token", required = false) String token
    ) {
        return noStore(play.rouletteGuest(id, token));
    }

    @PostMapping("/lobby/{id}/game/roulette/bet")
    public ResponseEntity<RouletteState> rouletteBet(
        @PathVariable UUID id,
        @RequestHeader(value = "X-Player-Token", required = false) String token,
        @Valid @RequestBody RouletteBetRequest request
    ) {
        return noStore(
            play.rouletteBet(
                id,
                token,
                request.roundId(),
                request.commandId(),
                request.kind(),
                request.number(),
                request.amount()
            )
        );
    }

    @GetMapping("/lobby/{id}/game")
    public ResponseEntity<View> guest(
        @PathVariable UUID id,
        @RequestHeader(value = "X-Player-Token", required = false) String token
    ) {
        return noStore(play.guestView(id, token));
    }

    @PostMapping("/lobby/{id}/game/answer")
    public ResponseEntity<View> answer(
        @PathVariable UUID id,
        @RequestHeader(value = "X-Player-Token", required = false) String token,
        @Valid @RequestBody AnswerChoice request
    ) {
        return noStore(
            play.answer(id, token, request.roundId(), request.selected())
        );
    }

    @PostMapping("/lobby/{id}/game/bet")
    public ResponseEntity<View> bet(
        @PathVariable UUID id,
        @RequestHeader(value = "X-Player-Token", required = false) String token,
        @Valid @RequestBody Bet request
    ) {
        return noStore(
            play.bet(
                id,
                token,
                request.roundId(),
                request.outcome(),
                request.amount(),
                request.expectedRevision()
            )
        );
    }

    @ExceptionHandler(LobbyException.class)
    public ResponseEntity<ErrorResponse> error(LobbyException e) {
        return ResponseEntity.status(e.status())
            .cacheControl(CacheControl.noStore())
            .body(new ErrorResponse(e.getMessage()));
    }

    private static <T> ResponseEntity<T> noStore(T body) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(body);
    }
}
