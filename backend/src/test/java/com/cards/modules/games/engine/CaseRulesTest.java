package com.cards.modules.games.engine;

import com.cards.modules.games.rules.CaseRules;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

/**
 * Модульные тесты чистой арифметики кейса: взвешенный выбор сектора,
 * диапазон процентов и усечение процентного изменения баланса.
 */
class CaseRulesTest {
    /** Проверяет выбор сектора по накопленным весам и пропуск секторов с нулевым весом. */
    @Test
    void pickUsesCumulativeWeightsAndSkipsZeroWeightSectors() {
        var weights = List.of(0, 3, 0, 2);
        assertThat(CaseRules.pick(0, weights)).isEqualTo(1);
        assertThat(CaseRules.pick(2, weights)).isEqualTo(1);
        assertThat(CaseRules.pick(3, weights)).isEqualTo(3);
        assertThat(CaseRules.pick(4, weights)).isEqualTo(3);
    }

    /** Проверяет отклонение броска вне диапазона, отрицательных и нулевых весов. */
    @Test
    void pickRejectsOutOfRangeDrawsAndEmptyWeights() {
        assertThatIllegalArgumentException().isThrownBy(() -> CaseRules.pick(5, List.of(3, 2)));
        assertThatIllegalArgumentException().isThrownBy(() -> CaseRules.pick(-1, List.of(1)));
        assertThatIllegalArgumentException().isThrownBy(() -> CaseRules.pick(0, List.of(0, 0)));
        assertThatIllegalArgumentException().isThrownBy(() -> CaseRules.pick(0, List.of(1, -1)));
    }

    /** Проверяет включительный диапазон процентов и ошибки при некорректных границах или броске. */
    @Test
    void percentCoversWholeInclusiveRange() {
        assertThat(CaseRules.percent(-20, -5, 0)).isEqualTo(-20);
        assertThat(CaseRules.percent(-20, -5, 15)).isEqualTo(-5);
        assertThat(CaseRules.percent(10, 30, 20)).isEqualTo(30);
        assertThatIllegalArgumentException().isThrownBy(() -> CaseRules.percent(10, 30, 21));
        assertThatIllegalArgumentException().isThrownBy(() -> CaseRules.percent(30, 10, 0));
        assertThatIllegalArgumentException().isThrownBy(() -> CaseRules.percent(-101, 0, 0));
        assertThatIllegalArgumentException().isThrownBy(() -> CaseRules.percent(0, 1001, 0));
    }

    /** Проверяет усечение процента к нулю, отрицательные проценты и отрицательный баланс. */
    @Test
    void percentDeltaTruncatesTowardZeroAndAllowsNegativeBalances() {
        assertThat(CaseRules.percentDelta(1000, 10)).isEqualTo(100);
        assertThat(CaseRules.percentDelta(1050, 10)).isEqualTo(105);
        assertThat(CaseRules.percentDelta(1009, 10)).isEqualTo(100);
        assertThat(CaseRules.percentDelta(1000, -15)).isEqualTo(-150);
        assertThat(CaseRules.percentDelta(-1000, -15)).isEqualTo(150);
        assertThat(CaseRules.percentDelta(0, 50)).isZero();
    }
}
