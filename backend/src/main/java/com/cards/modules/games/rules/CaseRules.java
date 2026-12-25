package com.cards.modules.games.rules;

import java.math.BigInteger;
import java.util.List;

/**
 * Чистая арифметика стадии «Кейс»: выбор сектора по весам, вычисление процента из броска
 * и пересчёт процента в изменение баланса игрока. Броски случайных чисел и сохранение
 * результатов остаются в PlayService; методы класса детерминированы и не обращаются к БД.
 */
public final class CaseRules {
    /** Закрытый конструктор служебного класса арифметики кейса. */
    private CaseRules() {}

    /**
     * Отображает случайное число из диапазона [0, totalWeight) в индекс сектора по накопленным
     * весам: секторы выбираются пропорционально своим весам. Инварианты: бросок неотрицателен
     * и меньше суммы весов, все веса неотрицательны, а их сумма положительна.
     *
     * @param draw случайное число из диапазона [0, totalWeight)
     * @param weights веса секторов в порядке их индексации
     * @return индекс выбранного сектора
     * @throws IllegalArgumentException если бросок отрицательный, вес некорректен или бросок вне диапазона
     * @throws IllegalStateException если выбрать сектор не удалось (недостижимо при корректных входных данных)
     */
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

    /**
     * Возвращает равномерно выбранный процент из диапазона [minPercent, maxPercent].
     * Формула: minPercent + roll, где roll — бросок из [0, maxPercent - minPercent].
     * Инварианты валидации: minPercent не ниже -100, maxPercent не выше 1000,
     * minPercent не больше maxPercent.
     *
     * @param minPercent нижняя граница процента (от -100)
     * @param maxPercent верхняя граница процента (до 1000)
     * @param roll бросок из диапазона [0, maxPercent - minPercent]
     * @return выбранный процент
     * @throws IllegalArgumentException если диапазон некорректен или бросок вне диапазона
     */
    public static int percent(int minPercent, int maxPercent, int roll) {
        if (minPercent < -100 || maxPercent > 1000 || minPercent > maxPercent) throw new IllegalArgumentException("Некорректный диапазон процентов");
        long span = (long) maxPercent - minPercent + 1;
        if (roll < 0 || roll >= span) throw new IllegalArgumentException("Бросок вне диапазона процентов");
        return minPercent + roll;
    }

    /**
     * Вычисляет изменение баланса на указанный процент от исходного баланса.
     * Результат усекается к нулю (как целочисленное деление Java при положительном делителе);
     * переполнение long исключено благодаря вычислениям в BigInteger.
     *
     * @param balance исходный баланс игрока
     * @param percent знаковый процент изменения баланса
     * @return изменение баланса с учётом знака процента
     */
    public static long percentDelta(long balance, int percent) {
        return BigInteger.valueOf(balance).multiply(BigInteger.valueOf(percent)).divide(BigInteger.valueOf(100)).longValueExact();
    }
}
