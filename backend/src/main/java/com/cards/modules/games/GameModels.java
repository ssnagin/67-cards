package com.cards.modules.games;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Max;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public final class GameModels {
    private GameModels() {}

    public record QuizSettings(@Min(1) @Max(3600) int seconds, @Min(0) @Max(1000000) int points,
                               @Min(0) @Max(1000000) int speedBonus, @Min(0) @Max(1000000) int wrongPenalty) {}
    public record MarketSettings(@Size(max = 500) String question, @Size(max = 200) String outcomeA,
                                 @Size(max = 200) String outcomeB, @Min(1) @Max(3600) int seconds,
                                 @Min(0) @Max(1000000) int minBet, @Min(0) @Max(1000000) int maxBet,
                                 boolean allowChange, boolean showPool, String noWinners,
                                 @Min(0) @Max(1000000) int noWinnersAmount, String noBets,
                                 @Min(0) @Max(1000000) int noBetsAmount, UUID imageId) {
        public MarketSettings(String question, String outcomeA, String outcomeB, int seconds, int minBet, int maxBet,
                              boolean allowChange, boolean showPool, String noWinners, int noWinnersAmount, String noBets, int noBetsAmount) {
            this(question, outcomeA, outcomeB, seconds, minBet, maxBet, allowChange, showPool, noWinners, noWinnersAmount, noBets, noBetsAmount, null);
        }
    }
    public record JeopardyPrice(@NotBlank String cardId, @Min(1) @Max(1000000) int points) {}
    public record JeopardyCategory(@NotNull UUID id, @NotBlank @Size(max=200) String title, @NotBlank String deckId, @NotNull List<@NotNull @Valid JeopardyPrice> prices) {}
    public record JeopardySettings(@NotNull List<@NotNull @Valid JeopardyCategory> categories,
                                   @Min(1) @Max(3600) Integer seconds,
                                   @Min(0) @Max(1000000) Integer wrongPenalty,
                                   @jakarta.validation.constraints.Pattern(regexp="MANUAL|CHOICE") String answerMode,
                                   @Min(100) @Max(1000) Integer manualBonusPercent) {
        public JeopardySettings { if (seconds == null) seconds = 30; if (answerMode == null) answerMode = "MANUAL"; if (manualBonusPercent == null) manualBonusPercent = 100; }
        public JeopardySettings(List<JeopardyCategory> categories) { this(categories, 30, null, null, null); }
        public JeopardySettings(List<JeopardyCategory> categories, Integer seconds, Integer wrongPenalty) { this(categories, seconds, wrongPenalty, null, null); }
    }
    public record AuctionLot(@NotNull UUID id, @NotBlank @Size(max=200) String title,
                             @NotNull @Size(max=5000) String description, @NotNull @Size(max=2000) String reward,
                             @Min(0) @Max(1000000000) long startPrice) {}
    public record AuctionSettings(@Min(1) @Max(3600) int seconds, @Min(1) @Max(1000000) int minimumStep,
                                  @Min(0) @Max(3600) int extensionSeconds,
                                  @NotNull @Size(max=100) List<@NotNull @Valid AuctionLot> lots) {}
    public record Stage(@NotNull UUID id, @NotBlank String type, @NotBlank @Size(max = 200) String title, String deckId,
                        @Valid QuizSettings quiz, @Valid MarketSettings market, @Valid JeopardySettings jeopardy,
                        @Valid AuctionSettings auction) {
        public Stage(UUID id, String type, String title, String deckId, QuizSettings quiz, MarketSettings market, JeopardySettings jeopardy) { this(id, type, title, deckId, quiz, market, jeopardy, null); }
        public Stage(UUID id, String type, String title, String deckId, QuizSettings quiz, MarketSettings market) { this(id, type, title, deckId, quiz, market, null); }
        public Stage(UUID id, String type, String title, String deckId) { this(id, type, title, deckId, null, null); }
    }

    /** Percentages are ordered by rank: best first and worst first respectively. */
    public record DynamicBalance(boolean enabled,
                                 @NotNull @Size(min=3,max=3) List<@NotNull @Min(0) @Max(100) Integer> leaderPenalties,
                                 @NotNull @Size(min=3,max=3) List<@NotNull @Min(0) @Max(100) Integer> trailingBonuses,
                                 boolean reductionEnabled, @Min(0) @Max(1000000000) Long leadThresholdPercent,
                                 @Min(1) @Max(6) int reductionFaces) {
        public static DynamicBalance defaults() { return new DynamicBalance(false, List.of(15,10,5), List.of(50,25,15), false, null, 1); }
    }

    public record TransitionSettings(boolean enabled, @Min(3) @Max(120) int delay) {}
    public record SaveRequest(@NotBlank @Size(max = 200) String title, @NotNull @PositiveOrZero Long revision,
                              @NotNull List<@NotNull @Valid Stage> stages, @Min(0) @Max(1000000) Integer initialBalance,
                              @Valid TransitionSettings transition, @Valid DynamicBalance dynamicBalance) {
        public SaveRequest(String title, Long revision, List<Stage> stages) { this(title, revision, stages, null, null, null); }
        public SaveRequest(String title, Long revision, List<Stage> stages, Integer initialBalance) { this(title, revision, stages, initialBalance, null, null); }
        public SaveRequest(String title, Long revision, List<Stage> stages, Integer initialBalance, TransitionSettings transition) { this(title, revision, stages, initialBalance, transition, null); }
    }

    public record PublishRequest(@Positive long revision) {}

    public record Draft(UUID id, String title, Instant updatedAt, long revision, List<Stage> stages,
                        UUID publishedVersionId, Long publishedRevision, int initialBalance, TransitionSettings transition, DynamicBalance dynamicBalance) {}
}
