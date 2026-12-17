package com.cards.modules.games.model.play;

import java.util.UUID;

/** The base sector effect and the final applied balance change. */
public record CaseResult(UUID playerId, String playerName, String playerAvatar, UUID sectorId, String sectorTitle, String kind, Long amount, Integer minPercent, Integer maxPercent, Integer percent, long baseAmount, long change, long balance) {}
