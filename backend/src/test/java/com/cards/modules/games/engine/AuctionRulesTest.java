package com.cards.modules.games.engine;

import com.cards.modules.games.rules.AuctionRules;

import java.time.Instant;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * Модульные тесты арифметики аукциона: минимальная ставка, линейный и
 * экспоненциальный шаг, насыщение при переполнении и продление дедлайна.
 */
class AuctionRulesTest {
    /** Проверяет, что первая ставка может равняться стартовой цене в обоих режимах шага. */
    @Test
    void firstBidMayEqualStartPrice() {
        assertThat(AuctionRules.minimumBid(100, null, 0, 10, "LINEAR")).isEqualTo(100);
        assertThat(AuctionRules.minimumBid(0, null, 0, 10, "EXPONENTIAL")).isZero();
    }

    /** Проверяет постоянный шаг в линейном режиме. */
    @Test
    void linearStepStaysConstant() {
        assertThat(AuctionRules.minimumBid(100, 100L, 1, 10, "LINEAR")).isEqualTo(110);
        assertThat(AuctionRules.minimumBid(100, 110L, 2, 10, "LINEAR")).isEqualTo(120);
        assertThat(AuctionRules.minimumBid(100, 120L, 3, 10, "LINEAR")).isEqualTo(130);
    }

    /** Проверяет удвоение шага после каждого принятого повышения в экспоненциальном режиме. */
    @Test
    void exponentialStepDoublesAfterEachAcceptedRaise() {
        assertThat(AuctionRules.minimumBid(100, 100L, 1, 10, "EXPONENTIAL")).isEqualTo(110);
        assertThat(AuctionRules.minimumBid(100, 110L, 2, 10, "EXPONENTIAL")).isEqualTo(130);
        assertThat(AuctionRules.minimumBid(100, 130L, 3, 10, "EXPONENTIAL")).isEqualTo(170);
        assertThat(AuctionRules.minimumBid(100, 170L, 4, 10, "EXPONENTIAL")).isEqualTo(250);
    }

    /** Проверяет насыщение long до Long.MAX_VALUE вместо переполнения. */
    @Test
    void stepAndMinimumSaturateInsteadOfOverflowing() {
        assertThat(AuctionRules.step(1000, 1, "EXPONENTIAL")).isEqualTo(Long.MAX_VALUE);
        assertThat(AuctionRules.minimumBid(0, 10L, 64, 10, "EXPONENTIAL")).isEqualTo(Long.MAX_VALUE);
        assertThat(AuctionRules.minimumBid(0, Long.MAX_VALUE, 1, 1, "LINEAR")).isEqualTo(Long.MAX_VALUE);
    }

    /** Проверяет продление дедлайна только для ставок в последнем окне и только в режиме TIMED. */
    @Test
    void deadlineMovesOnlyForBidsInsideTheFinalWindow() {
        Instant now = Instant.parse("2026-12-15T12:00:00Z");
        Instant deadline = now.plusSeconds(60);
        assertThat(AuctionRules.extendedDeadline(now, deadline, 15, "TIMED")).isEqualTo(deadline);
        assertThat(AuctionRules.extendedDeadline(now.plusSeconds(46), deadline, 15, "TIMED")).isEqualTo(now.plusSeconds(61));
        assertThat(AuctionRules.extendedDeadline(now.plusSeconds(46), deadline, 0, "TIMED")).isEqualTo(deadline);
        assertThat(AuctionRules.extendedDeadline(now, null, 15, "HOST")).isNull();
    }
}
