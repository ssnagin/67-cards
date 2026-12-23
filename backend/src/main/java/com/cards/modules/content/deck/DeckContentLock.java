package com.cards.modules.content.deck;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Сериализует изменения и публикацию снимков одной колоды между экземплярами backend
 * через транзакционную advisory-блокировку PostgreSQL. Блокировка действует до конца
 * текущей транзакции; без активной транзакции вызов завершается ошибкой.
 */
@Component
public class DeckContentLock {
    private final JdbcTemplate db;

    /**
     * Создаёт компонент блокировки колоды.
     *
     * @param db шаблон JdbcTemplate для взятия advisory-блокировки
     */
    public DeckContentLock(JdbcTemplate db) {
        this.db = db;
    }

    /**
     * Берёт транзакционную advisory-блокировку для указанной колоды. Должна вызываться
     * внутри активной транзакции, чтобы блокировка автоматически освободилась при коммите
     * или откате.
     *
     * @param deckId идентификатор колоды
     * @throws IllegalStateException если вызов выполнен вне транзакции
     */
    public void lock(String deckId) {
        if (!TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new IllegalStateException("Deck lock requires a transaction");
        }
        db.query("SELECT pg_advisory_xact_lock(hashtextextended(?, 674321))", rs -> {}, deckId);
    }
}
