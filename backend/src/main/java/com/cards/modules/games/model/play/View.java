package com.cards.modules.games.model.play;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import com.cards.modules.games.engine.DynamicBalance;

public record View(String status, UUID roundId, String phase, String type, String stageTitle,
                       Object question, List<Option> options, Instant opensAt, Instant deadline, Integer correctOption,
                       Integer chosenOption, long betA, long betB, long betRevisionA, long betRevisionB, Long pool, boolean allowChange,
                       int minBet, int maxBet, List<PlayerScore> scores, Instant serverNow, Long availableBalance, ImageRef image, DynamicBalance.Draw leaderDraw, String answerRule, List<Integer> correctOptions, List<Integer> chosenOptions, MarketStats marketStats, boolean presetOutcomeEnabled, boolean marketVideoAvailable, boolean marketVideoStarted, UUID marketVideoId) {}
