package com.cards.modules.games.engine;

import com.cards.modules.games.model.LobbyModels;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** Ensures view readers continue to share the caller's PostgreSQL snapshot. */
class PlayViewTransactionPostgresTest extends LobbyPostgresFixture {
    @Test
    void hostAndPlayerViewsShareRepeatableReadSnapshotAcrossConcurrentCommit() {
        var lobby = openPublishedRoom();
        var guest = lobbies.join(new LobbyModels.JoinRequest(lobby.code(), "Анна", null), UUID.randomUUID(), joinSecret());
        var round = play.start(lobby.id(), owner);
        makeRoundReady(lobby.id(), round.roundId());

        try (var executor = Executors.newSingleThreadExecutor()) {
            play.inRead(() -> {
                assertThat(db.queryForObject("SHOW transaction_isolation", String.class)).isEqualTo("repeatable read");
                assertThat(db.queryForObject("SHOW transaction_read_only", String.class)).isEqualTo("on");
                var before = play.hostView(lobby.id(), owner);
                assertThat(before.stageTitle()).isEqualTo("Астрономия");

                // Commit outside the reader transaction before either view is read again.
                var writer = executor.submit(() -> db.update("""
                    UPDATE event_version_stages SET title='Новое название'
                    WHERE id=(SELECT stage_id FROM game_rounds WHERE id=?)
                    """, round.roundId()));
                try {
                    assertThat(writer.get(10, TimeUnit.SECONDS)).isEqualTo(1);
                } catch (Exception failure) {
                    throw new AssertionError("Concurrent writer did not commit", failure);
                }
                assertThat(play.hostView(lobby.id(), owner).stageTitle()).isEqualTo("Астрономия");
                assertThat(play.guestView(lobby.id(), guest.token()).stageTitle()).isEqualTo("Астрономия");
                return null;
            });
        }
        assertThat(play.hostView(lobby.id(), owner).stageTitle()).isEqualTo("Новое название");
        assertThat(play.guestView(lobby.id(), guest.token()).stageTitle()).isEqualTo("Новое название");
    }
}
