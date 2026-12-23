package com.cards.modules.games.rules;

import java.time.Instant;

/**
 * Чистая арифметика аукциона: минимальная ставка, величина шага повышения и продление дедлайна.
 * Класс используется и на экране торгов, и на экране результатов, поэтому все методы статические,
 * не имеют состояния и не обращаются к базе данных. Бизнес-правила шагов и продления описаны
 * в Javadoc соответствующих методов.
 */
public final class AuctionRules {
    /** Закрытый конструктор служебного класса арифметики аукциона. */
    private AuctionRules() {}

    /**
     * Вычисляет минимально допустимую следующую ставку. Инвариант: первая ставка может быть равна
     * стартовой цене лота; каждая последующая должна поднять принятую цену как минимум на шаг.
     * Линейный режим (LINEAR) добавляет один и тот же шаг; экспоненциальный (EXPONENTIAL) удваивает
     * шаг после каждого принятого повышения: minimumStep, 2×minimumStep, 4×minimumStep и так далее.
     * При риске переполнения long возвращается Long.MAX_VALUE.
     *
     * @param startPrice стартовая цена лота
     * @param currentBid текущая принятая ставка или null, если ставок ещё не было
     * @param acceptedBids количество уже принятых ставок
     * @param minimumStep базовый минимальный шаг повышения ставки
     * @param stepType режим шага: LINEAR или EXPONENTIAL
     * @return минимально допустимая следующая ставка
     */
    public static long minimumBid(long startPrice, Long currentBid, int acceptedBids, int minimumStep, String stepType) {
        if (currentBid == null) return startPrice;
        long step = step(acceptedBids, minimumStep, stepType);
        return currentBid > Long.MAX_VALUE - step ? Long.MAX_VALUE : currentBid + step;
    }

    /**
     * Возвращает величину шага повышения ставки. При одном принятом шаге повышение ещё равно
     * одному минимуму; каждое следующее повышение в экспоненциальном режиме удваивает шаг.
     * При риске переполнения возвращается Long.MAX_VALUE.
     *
     * @param acceptedBids количество уже принятых ставок
     * @param minimumStep базовый минимальный шаг повышения
     * @param stepType режим шага: LINEAR или EXPONENTIAL
     * @return величина шага повышения ставки
     */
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

    /**
     * Продлевает дедлайн закрытия торгов при ставке в конце таймера. Инвариант: дедлайн сдвигается
     * целиком на extensionSeconds только если ставка поступила внутри последнего окна продления
     * (текущее время с окном ещё не прошло дедлайн). В режиме HOST, при отсутствии дедлайна или
     * при нулевом окне продление не применяется.
     *
     * @param now текущее время
     * @param deadline текущий дедлайн закрытия торгов
     * @param extensionSeconds длительность окна продления в секундах
     * @param closeMode режим закрытия торгов: TIMED или HOST
     * @return новый дедлайн; исходный, если продление не применяется
     */
    public static Instant extendedDeadline(Instant now, Instant deadline, int extensionSeconds, String closeMode) {
        if (!"TIMED".equals(closeMode) || deadline == null || extensionSeconds <= 0) return deadline;
        if (now.plusSeconds(extensionSeconds).isBefore(deadline)) return deadline;
        return now.plusSeconds(extensionSeconds);
    }
}
