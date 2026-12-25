package com.cards.modules.games.persistence;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.util.UUID;
import org.hibernate.annotations.Immutable;

/**
 * Read-only проекция неизменяемого опубликованного этапа мероприятия из таблицы
 * {@code event_version_stages}. Сущность помечена {@code @Immutable}: опубликованные
 * версии не изменяются, и здесь отображаются только поля, нужные для определения типа
 * этапа (например, выбор сценария игры); полные данные этапа читаются через JdbcTemplate.
 */
@Entity
@Immutable
@Table(name = "event_version_stages")
public class PublishedStage {
    @Id
    private UUID id;

    @Column(name = "type", nullable = false, columnDefinition = "text")
    private String type;

    /** Требуется JPA для конструирования сущности; прикладным кодом не вызывается. */
    protected PublishedStage() {}
}
