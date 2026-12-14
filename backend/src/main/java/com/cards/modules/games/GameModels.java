package com.cards.modules.games;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public final class GameModels {
    private GameModels() {}

    public record Stage(@NotNull UUID id, @NotBlank String type, @NotBlank @Size(max = 200) String title, String deckId) {}

    public record SaveRequest(@NotBlank @Size(max = 200) String title, @NotNull @PositiveOrZero Long revision,
                              @NotNull List<@NotNull @Valid Stage> stages) {}

    public record PublishRequest(@Positive long revision) {}

    public record Draft(UUID id, String title, Instant updatedAt, long revision, List<Stage> stages,
                        UUID publishedVersionId, Long publishedRevision) {}
}
