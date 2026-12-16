package com.cards.modules.games;

import java.util.UUID;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.DockerClientFactory;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.utility.DockerImageName;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

class AuctionMigrationPostgresTest {
    private static GenericContainer<?> postgres;
    private static String jdbcUrl;
    private static String password;

    @AfterAll
    static void stopDatabase() {
        if (postgres != null) postgres.stop();
    }

    @Test
    void v28UpdatesExistingAuctionDraftsBeforeEnforcingHighestBid() {
        jdbcUrl = System.getenv("CARDS_GAME_TEST_JDBC_URL");
        if (jdbcUrl != null) password = System.getenv("CARDS_GAME_TEST_DB_PASSWORD");
        else {
            assumeTrue(DockerClientFactory.instance().isDockerAvailable(), "Test PostgreSQL is unavailable");
            password = "cards_test";
            postgres = new GenericContainer<>(DockerImageName.parse("postgres:18.6-alpine3.24"))
                .withEnv("POSTGRES_DB", password).withEnv("POSTGRES_USER", password).withEnv("POSTGRES_PASSWORD", password)
                .withExposedPorts(5432);
            postgres.start();
            jdbcUrl = "jdbc:postgresql://%s:%d/%s".formatted(postgres.getHost(), postgres.getMappedPort(5432), password);
        }
        String schema = "auction_migration_" + UUID.randomUUID().toString().replace("-", "");
        var dataSource = new DriverManagerDataSource(jdbcUrl, "cards_test", password);
        Flyway.configure().dataSource(dataSource).schemas(schema).target("27").load().migrate();
        dataSource.setSchema(schema);
        var db = new JdbcTemplate(dataSource);
        long owner = db.queryForObject("""
            INSERT INTO users (email, username, password_hash, role, created_at)
            VALUES ('migration@example.com', 'Игрок', 'hash', 'USER', now()) RETURNING id
            """, Long.class);
        UUID event = UUID.randomUUID();
        UUID stage = UUID.randomUUID();
        db.update("INSERT INTO events (id, owner_id, title, revision, updated_at) VALUES (?, ?, 'Аукцион', 1, now())", event, owner);
        db.update("INSERT INTO event_draft_stages (event_id, id, position, type, title) VALUES (?, ?, 0, 'AUCTION', 'Аукцион')", event, stage);
        db.update("INSERT INTO event_draft_auction_settings (event_id, stage_id, seconds, minimum_step, extension_seconds, close_mode, step_type, dispute_method, no_bid_action) VALUES (?, ?, 60, 10, 30, 'TIMED', 'LINEAR', 'HOST', 'SKIP')", event, stage);

        Flyway.configure().dataSource(dataSource).schemas(schema).load().migrate();

        assertThat(db.queryForObject("SELECT dispute_method FROM event_draft_auction_settings WHERE event_id=?", String.class, event)).isEqualTo("HIGHEST_BID");
        assertThatThrownBy(() -> db.update("UPDATE event_draft_auction_settings SET dispute_method='HOST' WHERE event_id=?", event))
            .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
    }
}
