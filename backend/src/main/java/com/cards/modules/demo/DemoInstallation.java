package com.cards.modules.demo;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * Долговременный маркер прогресса установки демо-контента: хранит идентификатор
 * аккаунта-владельца, созданную колоду, сессию демонстрационной игры и признак
 * завершённости установки. Позволяет продолжить прерванный процесс при повторных
 * запусках приложения без дублирования контента.
 *
 * <p>Durable progress marker for resuming a partially created demo.
 */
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

    /**
     * Создаёт запись установки с фиксированным именем {@code "default"}
     * (в системе поддерживается единственная установка демо-контента).
     *
     * @param owner   идентификатор аккаунта-владельца демо-контента
     * @param eventId идентификатор сессии демонстрационной игры
     */
    DemoInstallation(Long owner, UUID eventId) {
        this.name = "default";
        this.owner = owner;
        this.eventId = eventId;
    }

    /**
     * Привязывает созданную колоду к записи установки, чтобы прерванный процесс
     * не создал её повторно.
     *
     * @param deckId идентификатор созданной колоды
     */
    void attachDeck(String deckId) { this.deckId = deckId; }
    /** Отмечает установку демо-контента полностью завершённой. */
    void complete() { this.completed = true; }
}
