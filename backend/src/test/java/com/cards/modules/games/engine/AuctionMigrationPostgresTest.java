package com.cards.modules.games.engine;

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

/**
 * Тест baseline-миграции аукциона: значение HIGHEST_BID по умолчанию и отказ устаревшему способу разрешения спора.
 */
class AuctionMigrationPostgresTest {
    private static GenericContainer<?> postgres;
    private static String jdbcUrl;
    private static String password;

    /** Проверяет сценарий: остановка БД. */
    @AfterAll
    static void stopDatabase() {
        if (postgres != null) postgres.stop();
    }

    /** Проверяет сценарий: baseline по умолчанию аукционы в наибольшая ставка и отклоняет legacy ведущий метод. */
    @Test
    void baselineDefaultsAuctionsToHighestBidAndRejectsLegacyHostMethod() {
        jdbcUrl = System.getenv("CARDS_GAME_TEST_JDBC_URL");
        if (jdbcUrl != null) password = System.getenv("CARDS_GAME_TEST_DB_PASSWORD");
        else {
          /** Проверяет сценарий: assume True. */
            assumeTrue(DockerClientFactory.instance().isDockerAvailable(), "Test PostgreSQL is unavailable");
            password = "cards_test";
            postgres = new GenericContainer<>(DockerImageName.parse("postgres:18.6-alpine3.24"))
                .withEnv("POSTGRES_DB", password).withEnv("POSTGRES_USER", password).withEnv("POSTGRES_PASSWORD", password)
                .withExposedPorts(5432);
            postgres.start();
            jdbcUrl = "jdbc:postgresql://%s:%d/%s".formatted(postgres.getHost(), postgres.getMappedPort(5432), password);
        }
        String schema = "auction_baseline_" + UUID.randomUUID().toString().replace("-", "");
        var dataSource = new DriverManagerDataSource(jdbcUrl, "cards_test", password);
        Flyway.configure().dataSource(dataSource).schemas(schema).load().migrate();
        dataSource.setSchema(schema);
        var db = new JdbcTemplate(dataSource);
        long owner = db.queryForObject("""
            /** Проверяет сценарий: users. */
            INSERT INTO users (email, username, password_hash, role, created_at)
          /** Проверяет сценарий: значения. */
            VALUES ('migration@example.com', 'Игрок', 'hash', 'USER', now()) RETURNING id
            """, Long.class);
        UUID event = UUID.randomUUID();
        UUID stage = UUID.randomUUID();
        db.update("INSERT INTO events (id, owner_id, title, revision, updated_at) VALUES (?, ?, 'Аукцион', 1, now())", event, owner);
        db.update("INSERT INTO event_draft_stages (event_id, id, position, type, title) VALUES (?, ?, 0, 'AUCTION', 'Аукцион')", event, stage);
        // The default removed the legacy HOST dispute method from the baseline schema.
        db.update("INSERT INTO event_draft_auction_settings (event_id, stage_id, seconds, minimum_step, extension_seconds, close_mode, step_type, no_bid_action) VALUES (?, ?, 60, 10, 30, 'TIMED', 'LINEAR', 'SKIP')", event, stage);

      /** Проверяет сценарий: проверяет что. */
        assertThat(db.queryForObject("SELECT dispute_method FROM event_draft_auction_settings WHERE event_id=?", String.class, event)).isEqualTo("HIGHEST_BID");
      /** Проверяет сценарий: проверяет что Thrown по. */
        assertThatThrownBy(() -> db.update("UPDATE event_draft_auction_settings SET dispute_method='HOST' WHERE event_id=?", event))
            .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
    }
}
