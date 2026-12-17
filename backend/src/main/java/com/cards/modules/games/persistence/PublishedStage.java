package com.cards.modules.games.persistence;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.util.UUID;
import org.hibernate.annotations.Immutable;

/** Read-only projection of an immutable published stage. */
@Entity
@Immutable
@Table(name = "event_version_stages")
public class PublishedStage {
    @Id
    private UUID id;

    @Column(name = "type", nullable = false, columnDefinition = "text")
    private String type;

    protected PublishedStage() {}
}
