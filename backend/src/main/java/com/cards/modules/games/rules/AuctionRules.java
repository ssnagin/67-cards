package com.cards.modules.games.rules;

import java.time.Instant;

/** Pure auction arithmetic shared by bidding and result screens. */
public final class AuctionRules {
    private AuctionRules() {}

    /**
     * First bid may equal the lot's start price. Every later bid must raise the accepted price
     * by the minimum step. Linear mode adds the same step; exponential mode doubles it after
     * each accepted raise: minimumStep, 2×minimumStep, 4×minimumStep and so on.
     */
    public static long minimumBid(long startPrice, Long currentBid, int acceptedBids, int minimumStep, String stepType) {
        if (currentBid == null) return startPrice;
        long step = step(acceptedBids, minimumStep, stepType);
        return currentBid > Long.MAX_VALUE - step ? Long.MAX_VALUE : currentBid + step;
    }

    public static long step(int acceptedBids, int minimumStep, String stepType) {
        long step = minimumStep;
        if (!"EXPONENTIAL".equals(stepType)) return step;
        // With one accepted bid the next raise is still a single step; each further raise doubles it.
        int doublings = Math.max(0, acceptedBids - 1);
        for (int index = 0; index < doublings; index++) {
            if (step > Long.MAX_VALUE / 2) return Long.MAX_VALUE;
            step *= 2;
        }
        return step;
    }

    /** Only a bid inside the final extensionSeconds window moves the deadline by that whole window. */
    public static Instant extendedDeadline(Instant now, Instant deadline, int extensionSeconds, String closeMode) {
        if (!"TIMED".equals(closeMode) || deadline == null || extensionSeconds <= 0) return deadline;
        if (now.plusSeconds(extensionSeconds).isBefore(deadline)) return deadline;
        return now.plusSeconds(extensionSeconds);
    }
}
