package com.cards.modules.games.engine;

import com.cards.modules.games.rules.EconomyRules;

import org.junit.jupiter.api.Test;
import java.util.List;
import java.util.UUID;
import static org.assertj.core.api.Assertions.*;

/**
 * Тесты формул EconomyRules: начисление за ответ викторины и распределение
 * банка рынка прогнозов с граничными политиками.
 */
class EconomyRulesTest {
    /** Проверяет бонус за скорость, штраф за ошибку и отказ при ответе ровно в дедлайн. */
    @Test void quizRewardsFastCorrectAnswersAndRejectsLateOnes() {
        assertThat(EconomyRules.quiz(true, 500, 200, 30, 0, 1000)).isEqualTo(700);
        assertThat(EconomyRules.quiz(true, 500, 200, 30, 500, 1000)).isEqualTo(600);
        assertThat(EconomyRules.quiz(false, 500, 200, 30, 500, 1000)).isEqualTo(-30);
        assertThatIllegalArgumentException().isThrownBy(() -> EconomyRules.quiz(true, 500, 200, 0, 1000, 1000));
    }

    /** Проверяет сохранение суммы банка, дробление остатка и политики без победителей/без ставок. */
    @Test void distributesTheWholePotAndHandlesNoWinnerAndNoBets() {
        UUID a = new UUID(0, 1), b = new UUID(0, 2), c = new UUID(0, 3);
        var players = List.of(a, b, c);
        var bets = List.of(new EconomyRules.Bet(a, 0, 1), new EconomyRules.Bet(b, 0, 1), new EconomyRules.Bet(c, 1, 1));
        var changes = EconomyRules.market(players, bets, 0, "NONE", 0, "NONE", 0);
        assertThat(changes).containsEntry(a, 1L).containsEntry(b, 0L).containsEntry(c, -1L);
        assertThat(changes.values().stream().mapToLong(Long::longValue).sum()).isZero();
        var both = EconomyRules.market(players, List.of(new EconomyRules.Bet(a, 0, 10), new EconomyRules.Bet(a, 1, 5), new EconomyRules.Bet(b, 1, 5)), 0, "NONE", 0, "NONE", 0);
        assertThat(both).containsEntry(a, 5L).containsEntry(b, -5L);
        assertThat(EconomyRules.market(players, List.of(new EconomyRules.Bet(a, 0, 10)), 1, "RETURN", 0, "NONE", 0).values()).containsOnly(0L);
        assertThat(EconomyRules.market(players, List.of(), 0, "NONE", 0, "PENALTY", 25).values()).containsOnly(-25L);
    }
}
