package com.cards.modules.games.model;

import java.util.List;
import java.util.UUID;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public final class LobbyModels {
    private LobbyModels() {}

    public enum Status { LOBBY, EXPIRED, CLOSED, KICKED, RUNNING, FINISHED }

    private static final String AVATAR_PATTERN = "avatar-(0[1-9]|1[0-9]|20)";

    public record Player(UUID id, String name, String avatar) {
        public Player(UUID id, String name) { this(id, name, null); }
    }

    public record HostSession(UUID id, String code, UUID inviteId, List<Player> players, Status status) {}

    public record ActiveSession(UUID id, String title, String code, int playerCount) {}

    public record GuestSession(UUID id, List<Player> players, Status status) {}

    public record JoinRequest(
        @NotBlank @Pattern(regexp = "[0-9]{6}") String code,
        @NotBlank @Size(max = 80) String name,
        @Pattern(regexp = "(?i)[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}") String inviteId,
        @Pattern(regexp = AVATAR_PATTERN) String avatar
    ) {
        public JoinRequest(String code, String name, String inviteId) { this(code, name, inviteId, null); }
    }

    public record AccountJoinRequest(
        @NotBlank @Pattern(regexp = "[0-9]{6}") String code,
        @Pattern(regexp = "(?i)[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}") String inviteId,
        @Pattern(regexp = AVATAR_PATTERN) String avatar
    ) {
        public AccountJoinRequest(String code, String inviteId) { this(code, inviteId, null); }
    }

    public record JoinResult(GuestSession session, UUID playerId, String token) {}
}
