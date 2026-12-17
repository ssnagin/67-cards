package com.cards.modules.demo;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/** Durable progress marker for resuming a partially created demo. */
@Entity
@Table(name = "demo_installation")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
class DemoInstallation {
    @Id
    @Column(length = 32)
    private String name;
    @Column(name = "user_id", nullable = false, unique = true)
    private Long owner;
    @Column(name = "deck_id", length = 24)
    private String deckId;
    @Column(name = "event_id", nullable = false, unique = true)
    private UUID eventId;
    @Column(nullable = false)
    private boolean completed;

    DemoInstallation(Long owner, UUID eventId) {
        this.name = "default";
        this.owner = owner;
        this.eventId = eventId;
    }

    void attachDeck(String deckId) { this.deckId = deckId; }
    void complete() { this.completed = true; }
}
