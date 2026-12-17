package com.cards.modules.games.rules;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Pure server-side arithmetic; persistence and command idempotency belong to the game engine. */
public final class EconomyRules {
    private EconomyRules() {}

    public static long quiz(boolean correct, int points, int bonus, int wrongPenalty, long elapsedMillis, long durationMillis) {

        if (points < 0 || bonus < 0 || wrongPenalty < 0 || durationMillis <= 0 || elapsedMillis < 0 || elapsedMillis >= durationMillis) {
            throw new IllegalArgumentException("Некорректные параметры ответа");
        }

        if (!correct) return -wrongPenalty;
        return points + Math.multiplyExact((long) bonus, durationMillis - elapsedMillis) / durationMillis;
    }

    public record Bet(UUID playerId, int outcome, long amount) {}

    /** Returns balance changes, including stakes. Equal fractional remainders are ordered by UUID. */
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

    private static void applyPolicy(Map<UUID, Long> changes, String policy, long amount) {
        switch (policy) {
            case "NONE" -> { }
            case "REWARD" -> changes.replaceAll((id, delta) -> Math.addExact(delta, amount));
            case "PENALTY" -> changes.replaceAll((id, delta) -> Math.subtractExact(delta, amount));
            default -> throw new IllegalArgumentException("Неизвестное правило расчёта");
        }
    }
}
