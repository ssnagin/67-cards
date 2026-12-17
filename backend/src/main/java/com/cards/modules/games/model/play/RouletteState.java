package com.cards.modules.games.model.play;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record RouletteState(UUID roundId, String phase, Integer result, long minBet, long maxBet, Long availableBalance, Long change, List<RouletteBet> bets, Instant deadline, Instant serverNow) {}
