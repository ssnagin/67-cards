package com.cards.modules.games.engine;

import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

/**
 * Ограничитель частоты попыток входа в лобби по правилу скользящего окна фиксированной длины:
 * не более 60 запросов на IP-адрес клиента и не более 1200 запросов суммарно за одну минуту.
 * По истечении минуты счётчики сбрасываются; при превышении любого лимита бросается
 * {@link LobbyException} с кодом HTTP 429. Методы синхронизированы, состояние общее для
 * всех пользователей процесса, поэтому класс не поддерживает горизонтальное масштабирование
 * без внешнего хранилища счётчиков.
 */
@Component
public class LobbyJoinLimiter {
    private static final long WINDOW_NANOS = Duration.ofMinutes(1).toNanos();
    private static final int CLIENT_LIMIT = 60;
    private static final int TOTAL_LIMIT = 1200;

    private final Map<String, Integer> requestsByClient = new HashMap<>();
    private long windowStarted = System.nanoTime();
    private int totalRequests;

    /**
     * Проверяет лимиты для адреса клиента и регистрирует текущий запрос в текущем окне.
     * При превышении клиентского лимита (60 запросов/минуту) или общего лимита
     * (1200 запросов/минуту) запрос отклоняется.
     *
     * @param clientAddress адрес клиента (IP), по которому считается персональный лимит
     * @throws LobbyException если превышен клиентский или суммарный лимит (HTTP 429)
     */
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
