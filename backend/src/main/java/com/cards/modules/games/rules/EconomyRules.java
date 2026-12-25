package com.cards.modules.games.rules;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Чистая серверная арифметика начислений: результат ответа викторины и выплаты рынка прогнозов.
 * Сохранение результатов и идемпотентность команд остаются за игровым движком; методы
 * детерминированы, суммы считаются в целых единицах баланса, а переполнение long приводит
 * к явной ошибке, а не к тихому переполнению.
 */
public final class EconomyRules {
    /** Закрытый конструктор служебного класса экономических правил. */
    private EconomyRules() {}

    /**
     * Начисление за ответ викторины. Инварианты: за неправильный ответ начисляется штраф
     * -wrongPenalty; за правильный — базовые очки points плюс бонус за скорость, пропорциональный
     * остатку времени: points + bonus × (durationMillis - elapsedMillis) / durationMillis
     * с целочисленным делением и усечением. Все параметры должны быть неотрицательными,
     * длительность — строго положительной, а время ответа — строго внутри длительности.
     *
     * @param correct был ли ответ правильным
     * @param points базовые очки за правильный ответ
     * @param bonus максимальный бонус за скорость ответа
     * @param wrongPenalty штраф за неправильный ответ
     * @param elapsedMillis время, затраченное на ответ, в миллисекундах
     * @param durationMillis полная длительность вопроса в миллисекундах
     * @return изменение баланса за ответ
     * @throws IllegalArgumentException если параметры ответа некорректны
     */
    public static long quiz(boolean correct, int points, int bonus, int wrongPenalty, long elapsedMillis, long durationMillis) {

        if (points < 0 || bonus < 0 || wrongPenalty < 0 || durationMillis <= 0 || elapsedMillis < 0 || elapsedMillis >= durationMillis) {
            throw new IllegalArgumentException("Некорректные параметры ответа");
        }

        if (!correct) return -wrongPenalty;
        return points + Math.multiplyExact((long) bonus, durationMillis - elapsedMillis) / durationMillis;
    }

    /**
     * Ставка игрока на рынок прогнозов: одна ставка на один из двух исходов.
     * Служит входными данными для расчёта выплат в методе {@link #market}.
     *
     * @param playerId идентификатор сделавшего ставку игрока
     * @param outcome исход, на который сделана ставка: 0 (A) или 1 (B)
     * @param amount сумма ставки, строго положительная
     */
    public record Bet(UUID playerId, int outcome, long amount) {}

    /**
     * Расчёт изменений баланса всех игроков по итогам рынка прогнозов. Возвращает дельты балансов,
     * включая списание ставок: проигравшие теряют ставки, победители делят общий банк
     * пропорционально своим ставкам. Формула выплаты: pot × bet / winningTotal с усечением;
     * остаток банка раздаётся по одному пункту игрокам с наибольшим остатком от деления,
     * при равенстве остатков порядок определяется UUID. Если победителей нет, применяется
     * политика noWinners (RETURN возвращает ставки, иначе NONE/REWARD/PENALTY); если ставок
     * не было — политика noBets (NONE/REWARD/PENALTY).
     *
     * @param players список идентификаторов всех игроков раунда, без повторов
     * @param bets список ставок; не более одной ставки на пару «игрок + исход»
     * @param winningOutcome победивший исход: 0 (A) или 1 (B)
     * @param noWinners политика при отсутствии победителей: RETURN, NONE, REWARD или PENALTY
     * @param noWinnersAmount сумма для политик REWARD/PENALTY при отсутствии победителей
     * @param noBets политика при полном отсутствии ставок: NONE, REWARD или PENALTY
     * @param noBetsAmount сумма для политик REWARD/PENALTY при отсутствии ставок
     * @return отображение «игрок → изменение баланса», включая списанные ставки
     * @throws IllegalArgumentException если параметры расчёта или ставка некорректны
     */
    public static Map<UUID, Long> market(List<UUID> players, List<Bet> bets, int winningOutcome,
                                         String noWinners, long noWinnersAmount, String noBets, long noBetsAmount) {

        if (winningOutcome < 0 || winningOutcome > 1 || noWinnersAmount < 0 || noBetsAmount < 0 || players.stream().distinct().count() != players.size()) {
            throw new IllegalArgumentException("Некорректные параметры расчёта");
        }

        var changes = new LinkedHashMap<UUID, Long>();
        players.forEach(id -> changes.put(id, 0L));

        var seen = new java.util.HashSet<String>();
        long pot = 0;
        long winningTotal = 0;

        for (Bet bet : bets) {
            if (!changes.containsKey(bet.playerId()) || !seen.add(bet.playerId() + ":" + bet.outcome()) || bet.amount() <= 0 || bet.outcome() < 0 || bet.outcome() > 1) throw new IllegalArgumentException("Некорректная ставка");
            pot = Math.addExact(pot, bet.amount());
            changes.put(bet.playerId(), Math.subtractExact(changes.get(bet.playerId()), bet.amount()));
            if (bet.outcome() == winningOutcome) winningTotal = Math.addExact(winningTotal, bet.amount());
        }

        if (bets.isEmpty()) { applyPolicy(changes, noBets, noBetsAmount); return Map.copyOf(changes); }

        if (winningTotal == 0) {
            if ("RETURN".equals(noWinners)) changes.replaceAll((id, delta) -> 0L);
            else applyPolicy(changes, noWinners, noWinnersAmount);
            return Map.copyOf(changes);
        }

        /**
         * Промежуточная доля победителя при распределении банка: целая выплата и остаток
         * от деления, по которому выстраивается очередь на раздачу остатка банка.
         *
         * @param player идентификатор игрока-победителя
         * @param payout целая часть выплаты из банка
         * @param remainder остаток от деления для ранжирования при раздаче остатка
         */
        record Share(UUID player, long payout, long remainder) {}
        List<Share> shares = new ArrayList<>();
        long paid = 0;
        for (Bet bet : bets) {
            if (bet.outcome() != winningOutcome) continue;
            long product = Math.multiplyExact(pot, bet.amount());
            long payout = product / winningTotal;
            shares.add(new Share(bet.playerId(), payout, product % winningTotal));
            paid = Math.addExact(paid, payout);
        }
        shares.sort(java.util.Comparator.comparingLong(Share::remainder).reversed().thenComparing(Share::player));
        long extra = pot - paid;
        for (int i = 0; i < shares.size(); i++) {
            Share share = shares.get(i);
            changes.put(share.player(), Math.addExact(changes.get(share.player()), share.payout() + (i < extra ? 1 : 0)));
        }
        return Map.copyOf(changes);
    }

    /**
     * Применяет политику расчёта к дельтам всех игроков: NONE ничего не меняет, REWARD
     * начисляет всем игрокам amount, PENALTY списывает у всех amount.
     *
     * @param changes карта «игрок → изменение баланса», изменяемая на месте
     * @param policy политика: NONE, REWARD или PENALTY
     * @param amount сумма политики
     * @throws IllegalArgumentException если политика неизвестна
     */
    private static void applyPolicy(Map<UUID, Long> changes, String policy, long amount) {
        switch (policy) {
            case "NONE" -> { }
            case "REWARD" -> changes.replaceAll((id, delta) -> Math.addExact(delta, amount));
            case "PENALTY" -> changes.replaceAll((id, delta) -> Math.subtractExact(delta, amount));
            default -> throw new IllegalArgumentException("Неизвестное правило расчёта");
        }
    }
}
