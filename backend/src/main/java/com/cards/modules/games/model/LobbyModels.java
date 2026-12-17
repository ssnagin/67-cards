package com.cards.modules.games.model;

import java.util.List;
import java.util.UUID;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public final class LobbyModels {
    private LobbyModels() {}

    public enum Status { LOBBY, EXPIRED, CLOSED, KICKED, RUNNING, FINISHED }

    public record Player(UUID id, String name) {}

    public record HostSession(UUID id, String code, UUID inviteId, List<Player> players, Status status) {}

    public record ActiveSession(UUID id, String title, String code, int playerCount) {}

    public record GuestSession(UUID id, List<Player> players, Status status) {}

    public record JoinRequest(
        @NotBlank @Pattern(regexp = "[0-9]{6}") String code,
        @NotBlank @Size(max = 80) String name,
        @Pattern(regexp = "(?i)[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}") String inviteId
    ) {}

    public record AccountJoinRequest(
        @NotBlank @Pattern(regexp = "[0-9]{6}") String code,
        @Pattern(regexp = "(?i)[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}") String inviteId
    ) {}

    public record JoinResult(GuestSession session, UUID playerId, String token) {}
}
