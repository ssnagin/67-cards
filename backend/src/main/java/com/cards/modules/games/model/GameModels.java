package com.cards.modules.games.model;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Max;

import java.time.Instant;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

public final class  GameModels {
    private GameModels() {}

    public record QuizSettings(@Min(1) @Max(3600) int seconds, @Min(0) @Max(1000000) int points,
                               @Min(0) @Max(1000000) int speedBonus, @Min(0) @Max(1000000) int wrongPenalty) {}
    public record MarketSettings(@Size(max = 500) String question, @Size(max = 200) String outcomeA,
                                 @Size(max = 200) String outcomeB, @Min(1) @Max(3600) int seconds,
                                 @Min(0) @Max(1000000) int minBet, @Min(0) @Max(1000000) int maxBet,
                                 boolean allowChange, boolean showPool, String noWinners,
                                 @Min(0) @Max(1000000) int noWinnersAmount, String noBets,
                                 @Min(0) @Max(1000000) int noBetsAmount, UUID imageId,
                                 @Min(0) @Max(1) Integer presetOutcome, UUID videoId) {
        public MarketSettings(String question, String outcomeA, String outcomeB, int seconds, int minBet, int maxBet,
                              boolean allowChange, boolean showPool, String noWinners, int noWinnersAmount, String noBets, int noBetsAmount) {
            this(question, outcomeA, outcomeB, seconds, minBet, maxBet, allowChange, showPool, noWinners, noWinnersAmount, noBets, noBetsAmount, null, null, null);
        }
        public MarketSettings(String question, String outcomeA, String outcomeB, int seconds, int minBet, int maxBet,
                              boolean allowChange, boolean showPool, String noWinners, int noWinnersAmount, String noBets, int noBetsAmount, UUID imageId) {
            this(question, outcomeA, outcomeB, seconds, minBet, maxBet, allowChange, showPool, noWinners, noWinnersAmount, noBets, noBetsAmount, imageId, null, null);
        }
        public MarketSettings(String question, String outcomeA, String outcomeB, int seconds, int minBet, int maxBet,
                              boolean allowChange, boolean showPool, String noWinners, int noWinnersAmount, String noBets, int noBetsAmount, UUID imageId, Integer presetOutcome) {
            this(question, outcomeA, outcomeB, seconds, minBet, maxBet, allowChange, showPool, noWinners, noWinnersAmount, noBets, noBetsAmount, imageId, presetOutcome, null);
        }
    }
    public record JeopardyPrice(@NotBlank String cardId, @Min(1) @Max(1000000) int points) {}
    public record JeopardyCategory(@NotNull UUID id, @NotBlank @Size(max=200) String title, @NotBlank String deckId, @NotNull List<@NotNull @Valid JeopardyPrice> prices) {}
    public record JeopardySettings(@NotNull List<@NotNull @Valid JeopardyCategory> categories,
                                   @Min(1) @Max(3600) Integer seconds,
                                   @Min(0) @Max(1000000) Integer wrongPenalty,
                                   @jakarta.validation.constraints.Pattern(regexp="MANUAL|CHOICE") String answerMode,
                                   @Min(100) @Max(1000) Integer manualBonusPercent,
                                   @jakarta.validation.constraints.Pattern(regexp="HOST|VOTE|ROUND_ROBIN") String selectionMode,
                                   @jakarta.validation.constraints.Pattern(regexp="ALL|HOST") String voteCloseMode) {
        public JeopardySettings { if (seconds == null) seconds = 30; if (answerMode == null) answerMode = "MANUAL"; if (manualBonusPercent == null) manualBonusPercent = 100; if (selectionMode == null) selectionMode = "HOST"; if (voteCloseMode == null) voteCloseMode = "ALL"; }
        public JeopardySettings(List<JeopardyCategory> categories) { this(categories, 30, null, null, null, null, null); }
        public JeopardySettings(List<JeopardyCategory> categories, Integer seconds, Integer wrongPenalty) { this(categories, seconds, wrongPenalty, null, null, null, null); }
        public JeopardySettings(List<JeopardyCategory> categories, Integer seconds, Integer wrongPenalty, String answerMode, Integer manualBonusPercent) { this(categories, seconds, wrongPenalty, answerMode, manualBonusPercent, null, null); }
    }
    public record AuctionLot(@NotNull UUID id, @NotNull @Size(max=200) String title,
                             @NotNull @Size(max=5000) String description, @NotNull @Size(max=2000) String reward,
                             @Min(0) @Max(1000000000) long startPrice, UUID imageId) {
        public AuctionLot(UUID id, String title, String description, String reward, long startPrice) {
            this(id, title, description, reward, startPrice, null);
        }
        public AuctionLot {
            if (title == null) title = "";
            if (description == null) description = "";
            if (reward == null) reward = "";
        }
    }
    /** closeMode: TIMED or HOST; stepType: LINEAR or EXPONENTIAL. The highest accepted bid always wins. */
    public record AuctionSettings(@Min(1) @Max(3600) int seconds, @Min(1) @Max(1000000) int minimumStep,
                                  @Min(0) @Max(3600) int extensionSeconds,
                                  @jakarta.validation.constraints.Pattern(regexp="TIMED|HOST") String closeMode,
                                  @jakarta.validation.constraints.Pattern(regexp="LINEAR|EXPONENTIAL") String stepType,
                                  @jakarta.validation.constraints.Pattern(regexp="HIGHEST_BID") String disputeMethod,
                                  @jakarta.validation.constraints.Pattern(regexp="SKIP") String noBidAction,
                                  @NotNull @Size(max=100) List<@NotNull @Valid AuctionLot> lots) {
        public AuctionSettings {
            if (closeMode == null) closeMode = "TIMED";
            if (stepType == null) stepType = "LINEAR";
            if (disputeMethod == null) disputeMethod = "HIGHEST_BID";
            if (noBidAction == null) noBidAction = "SKIP";
        }
        public AuctionSettings(int seconds, int minimumStep, int extensionSeconds, List<AuctionLot> lots) {
            this(seconds, minimumStep, extensionSeconds, "TIMED", "LINEAR", "HIGHEST_BID", "SKIP", lots);
        }
    }
    public record RouletteSettings(@Min(1) @Max(3600) int seconds, @Min(1) @Max(1000000) long minBet,
                                   @Min(1) @Max(1000000) long maxBet,
                                   @NotNull @Size(min=37,max=37) List<@NotNull @Min(0) @Max(1000000) Integer> weights,
                                   @NotNull @Size(min=5,max=5) List<@NotNull @jakarta.validation.constraints.DecimalMin("0") @jakarta.validation.constraints.DecimalMax("1000") @jakarta.validation.constraints.Digits(integer=4,fraction=2) BigDecimal> multipliers) {
        public RouletteSettings { if (multipliers != null) multipliers = multipliers.stream().map(value -> value == null ? null : value.stripTrailingZeros()).toList(); }
    }
    /** POINTS uses a fixed signed amount; PERCENT draws a signed percent from [minPercent, maxPercent] of the player's balance. */
    public record CaseSector(@NotNull UUID id, @NotBlank @Size(max=200) String title,
                             @Min(0) @Max(1000000) int weight,
                             @jakarta.validation.constraints.Pattern(regexp="POINTS|PERCENT") String kind,
                             @Min(-1000000000) @Max(1000000000) Long amount,
                             @Min(-100) @Max(1000) Integer minPercent,
                             @Min(-100) @Max(1000) Integer maxPercent) {}
    /** launchMode AUTO reveals after the shared countdown; HOST waits for the host's spin command. */
    public record CaseSettings(@jakarta.validation.constraints.Pattern(regexp="AUTO|HOST") String launchMode,
                               @NotNull @Size(min=1, max=50) List<@NotNull @Valid CaseSector> sectors) {
        public CaseSettings { if (launchMode == null) launchMode = "AUTO"; }
    }
    public record Stage(@NotNull UUID id, @NotBlank String type, @NotBlank @Size(max = 200) String title, String deckId,
                        @Valid QuizSettings quiz, @Valid MarketSettings market, @Valid JeopardySettings jeopardy,
                        @Valid AuctionSettings auction, @Valid RouletteSettings roulette, @Valid CaseSettings caseSettings) {
        public Stage(UUID id, String type, String title, String deckId, QuizSettings quiz, MarketSettings market, JeopardySettings jeopardy, AuctionSettings auction, RouletteSettings roulette) { this(id, type, title, deckId, quiz, market, jeopardy, auction, roulette, null); }
        public Stage(UUID id, String type, String title, String deckId, QuizSettings quiz, MarketSettings market, JeopardySettings jeopardy, AuctionSettings auction) { this(id, type, title, deckId, quiz, market, jeopardy, auction, null, null); }
        public Stage(UUID id, String type, String title, String deckId, QuizSettings quiz, MarketSettings market, JeopardySettings jeopardy) { this(id, type, title, deckId, quiz, market, jeopardy, null, null, null); }
        public Stage(UUID id, String type, String title, String deckId, QuizSettings quiz, MarketSettings market) { this(id, type, title, deckId, quiz, market, null, null, null, null); }
        public Stage(UUID id, String type, String title, String deckId) { this(id, type, title, deckId, null, null, null, null, null, null); }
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
