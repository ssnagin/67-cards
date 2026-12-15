package com.cards.modules.content.deck;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/** Serializes edits and snapshots of a deck across backend instances. */
@Component
public class DeckContentLock {
    private final JdbcTemplate db;

    public DeckContentLock(JdbcTemplate db) {
        this.db = db;
    }

    public void lock(String deckId) {
        if (!TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new IllegalStateException("Deck lock requires a transaction");
        }
        db.query("SELECT pg_advisory_xact_lock(hashtextextended(?, 674321))", rs -> {}, deckId);
    }
}
