package com.cards.modules.games.engine;

import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

@Component
public class LobbyJoinLimiter {
    private static final long WINDOW_NANOS = Duration.ofMinutes(1).toNanos();
    private static final int CLIENT_LIMIT = 60;
    private static final int TOTAL_LIMIT = 1200;

    private final Map<String, Integer> requestsByClient = new HashMap<>();
    private long windowStarted = System.nanoTime();
    private int totalRequests;

    public synchronized void check(String clientAddress) {
        long now = System.nanoTime();
        if (now - windowStarted >= WINDOW_NANOS) {
            windowStarted = now;
            totalRequests = 0;
            requestsByClient.clear();
        }

        int requests = requestsByClient.getOrDefault(clientAddress, 0);
        if (requests >= CLIENT_LIMIT || totalRequests >= TOTAL_LIMIT) {
            throw new LobbyException(HttpStatus.TOO_MANY_REQUESTS, "Слишком много попыток входа. Повторите через минуту");
        }
        requestsByClient.put(clientAddress, requests + 1);
        totalRequests++;
    }
}
