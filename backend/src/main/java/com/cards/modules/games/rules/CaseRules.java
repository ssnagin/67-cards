package com.cards.modules.games.rules;

import java.math.BigInteger;
import java.util.List;

/** Pure arithmetic of the case stage; dice rolls and persistence belong to PlayService. */
public final class CaseRules {
    private CaseRules() {}

    /** Maps a random number in [0, totalWeight) to the sector index using cumulative weights. */
    public static int pick(long draw, List<Integer> weights) {
        if (draw < 0) throw new IllegalArgumentException("Отрицательный бросок");
        long total = 0;
        for (Integer weight : weights) {
            if (weight == null || weight < 0) throw new IllegalArgumentException("Некорректный вес сектора");
            total = Math.addExact(total, weight);
        }
        if (total <= 0 || draw >= total) throw new IllegalArgumentException("Бросок вне диапазона весов");
        for (int index = 0; index < weights.size(); index++) {
            draw -= weights.get(index);
            if (draw < 0) return index;
        }
        throw new IllegalStateException("Не удалось выбрать сектор");
    }

    /** A uniformly chosen percent in [minPercent, maxPercent] from a roll in [0, maxPercent - minPercent]. */
    public static int percent(int minPercent, int maxPercent, int roll) {
        if (minPercent < -100 || maxPercent > 1000 || minPercent > maxPercent) throw new IllegalArgumentException("Некорректный диапазон процентов");
        long span = (long) maxPercent - minPercent + 1;
        if (roll < 0 || roll >= span) throw new IllegalArgumentException("Бросок вне диапазона процентов");
        return minPercent + roll;
    }

    /** Truncates toward zero, the same way Java integer division does for positive divisors. */
    public static long percentDelta(long balance, int percent) {
        return BigInteger.valueOf(balance).multiply(BigInteger.valueOf(percent)).divide(BigInteger.valueOf(100)).longValueExact();
    }
}
