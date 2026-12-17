package com.cards.modules.games.model.play;

import java.util.List;
import java.util.UUID;

public record JeopardyState(UUID roundId, String phase, List<BoardCategory> categories, UUID respondentId, String respondentName, Object answer, Boolean correct, Integer correctOption, String answerMode, boolean canAnswer, List<Integer> correctOptions, String selectionMode, String voteCloseMode, UUID selectorId, String selectorName, UUID myVote, int votes, int voters, boolean canSelect) {}
