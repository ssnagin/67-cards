package com.cards.modules.accounts.auth;

import java.time.Duration;
import java.util.UUID;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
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
 * Интеграционные тесты RefreshTokenService на PostgreSQL: ротация в семействе,
 * отзыв всей семьи при повторе старого токена, истечение и logout текущей цепочки.
 */
class RefreshTokenPostgresTest {
    private static final String USER = "cards_test";
    private static GenericContainer<?> postgres;
    private static String jdbcUrl;
    private static String password;
    private String schema;
    private JdbcTemplate db;
    private RefreshTokenService tokens;
    private long userId;

    /** Запускает тестовый контейнер PostgreSQL или использует внешний сервер из окружения. */
    @BeforeAll
    static void startDatabase() {
        jdbcUrl = System.getenv("CARDS_GAME_TEST_JDBC_URL");
        if (jdbcUrl != null) {
            password = System.getenv("CARDS_GAME_TEST_DB_PASSWORD");
            return;
        }
        assumeTrue(DockerClientFactory.instance().isDockerAvailable(), "Test PostgreSQL is unavailable");
        password = USER;
        postgres = new GenericContainer<>(DockerImageName.parse("postgres:18.6-alpine3.24"))
            .withEnv("POSTGRES_DB", USER).withEnv("POSTGRES_USER", USER).withEnv("POSTGRES_PASSWORD", password)
            .withExposedPorts(5432);
        postgres.start();
        jdbcUrl = "jdbc:postgresql://%s:%d/%s".formatted(postgres.getHost(), postgres.getMappedPort(5432), USER);
    }

    /** Останавливает контейнер PostgreSQL, если он запускался тестом. */
    @AfterAll
    static void stopDatabase() {
        if (postgres != null) postgres.stop();
    }

    /** Создаёт отдельную схему, применяет миграции Flyway и создаёт тестового пользователя. */
    @BeforeEach
    void setUp() {
        schema = "refresh_test_" + UUID.randomUUID().toString().replace("-", "");
        var dataSource = new DriverManagerDataSource(jdbcUrl, USER, password);
        Flyway.configure().dataSource(dataSource).schemas(schema).load().migrate();
        dataSource.setSchema(schema);
        db = new JdbcTemplate(dataSource);
        tokens = new RefreshTokenService(db, Duration.ofDays(30));
        userId = db.queryForObject("INSERT INTO users(email, username, password_hash, role, created_at) VALUES (?, 'Игрок', 'hash', 'USER', now()) RETURNING id", Long.class, "refresh@example.com");
    }

    /** Удаляет созданную тестом схему. */
    @AfterEach
    void dropSchema() {
        if (db != null) db.execute("DROP SCHEMA " + schema + " CASCADE");
    }

    /** Проверяет хеширование токенов, ротацию, сохранение family_id и отзыв семьи при повторе старого токена. */
    @Test
    void rotatesTokensAndReuseRevokesTheWholeFamily() {
        String first = tokens.issue(userId);
        assertThat(db.queryForObject("SELECT count(*) FROM refresh_tokens WHERE token_hash = convert_to(?, 'UTF8')", Integer.class, first)).isZero();

        var second = tokens.rotate(first);
        assertThat(second.userId()).isEqualTo(userId);
        assertThat(second.refreshToken()).isNotEqualTo(first);
        assertThat(db.queryForObject("SELECT count(*) FROM refresh_tokens WHERE revoked_at IS NOT NULL AND replaced_by IS NOT NULL", Integer.class)).isEqualTo(1);

        var third = tokens.rotate(second.refreshToken());
        assertThat(third.familyId()).isEqualTo(second.familyId());

        // Presenting an already rotated token is treated as theft and revokes the active descendant too.
        assertThatThrownBy(() -> tokens.rotate(first)).isInstanceOf(InvalidRefreshTokenException.class);
        assertThat(db.queryForObject("SELECT count(*) FROM refresh_tokens WHERE revoked_at IS NULL", Integer.class)).isZero();
        assertThatThrownBy(() -> tokens.rotate(third.refreshToken())).isInstanceOf(InvalidRefreshTokenException.class);
    }

    /** Проверяет отказ для истёкшего, неизвестного и пустого refresh-токена. */
    @Test
    void rejectsExpiredAndUnknownTokens() {
        String issued = tokens.issue(userId);
        db.update("UPDATE refresh_tokens SET expires_at = clock_timestamp() - interval '1 second'");
        assertThatThrownBy(() -> tokens.rotate(issued)).isInstanceOf(InvalidRefreshTokenException.class);
        assertThatThrownBy(() -> tokens.rotate("unknown-token")).isInstanceOf(InvalidRefreshTokenException.class);
        assertThatThrownBy(() -> tokens.rotate(" ")).isInstanceOf(InvalidRefreshTokenException.class);
    }

    /** Проверяет, что отзыв семьи одного устройства не затрагивает другое устройство. */
    @Test
    void logoutRevokesOnlyTheCurrentLoginChain() {
        String firstDevice = tokens.issue(userId);
        String secondDevice = tokens.issue(userId);
        tokens.revokeFamily(firstDevice);
        assertThatThrownBy(() -> tokens.rotate(firstDevice)).isInstanceOf(InvalidRefreshTokenException.class);
        assertThat(tokens.rotate(secondDevice).userId()).isEqualTo(userId);
    }

    /** Проверяет отзыв всех активных refresh-токенов пользователя. */
    @Test
    void revokeAllForUserRevokesEveryDevice() {
        String first = tokens.issue(userId);
        String second = tokens.issue(userId);
        var rotated = tokens.rotate(first);
        tokens.revokeAllForUser(userId);
        assertThatThrownBy(() -> tokens.rotate(rotated.refreshToken())).isInstanceOf(InvalidRefreshTokenException.class);
        assertThatThrownBy(() -> tokens.rotate(second)).isInstanceOf(InvalidRefreshTokenException.class);
    }
}
