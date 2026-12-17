package com.cards.modules.games.model.play;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record CaseState(UUID roundId, String phase, String launchMode, String stageTitle, List<CaseSectorView> sectors, List<CaseResult> results, CaseResult myResult, Instant opensAt, Instant serverNow) {}
