package com.cards.modules.games;

import com.cards.modules.content.access.AccessService;
import com.cards.modules.content.card.Card;
import com.cards.modules.content.card.CardService;
import com.cards.modules.content.card.CardSide;
import com.cards.modules.content.card.ContentBlock;
import com.cards.modules.content.deck.Deck;
import com.cards.modules.content.deck.DeckType;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.support.JdbcTransactionManager;
import org.springframework.transaction.annotation.AnnotationTransactionAttributeSource;
import org.springframework.transaction.interceptor.TransactionInterceptor;
import org.testcontainers.DockerClientFactory;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.utility.DockerImageName;
import tools.jackson.databind.json.JsonMapper;

import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.junit.jupiter.api.Assumptions.assumeTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class LobbyPostgresTest {
    private static final String TEST_USER = "cards_test";
    private static final SecureRandom RANDOM = new SecureRandom();
    private static String jdbcUrl;
    private static String password;
    private static GenericContainer<?> postgres;

    private String schema;
    private JdbcTemplate db;
    private GameService games;
    private LobbyService lobbies;
    private long owner;
    private long other;

    @BeforeAll
    static void startDatabase() {
        jdbcUrl = System.getenv("CARDS_GAME_TEST_JDBC_URL");
        if (jdbcUrl != null) {
            password = System.getenv("CARDS_GAME_TEST_DB_PASSWORD");
            return;
        }
        assumeTrue(DockerClientFactory.instance().isDockerAvailable(), "Test PostgreSQL is unavailable");
        password = TEST_USER;
        postgres = new GenericContainer<>(DockerImageName.parse("postgres:18.6-alpine3.24"))
            .withEnv("POSTGRES_DB", TEST_USER)
            .withEnv("POSTGRES_USER", TEST_USER)
            .withEnv("POSTGRES_PASSWORD", password)
            .withExposedPorts(5432);
        postgres.start();
        jdbcUrl = "jdbc:postgresql://%s:%d/%s".formatted(postgres.getHost(), postgres.getMappedPort(5432), TEST_USER);
    }

    @AfterAll
    static void stopDatabase() {
        if (postgres != null) postgres.stop();
    }

    @BeforeEach
    void setUp() {
        schema = "lobby_test_" + UUID.randomUUID().toString().replace("-", "");
        var dataSource = new DriverManagerDataSource(jdbcUrl, TEST_USER, password);
        Flyway.configure().dataSource(dataSource).schemas(schema).load().migrate();
        dataSource.setSchema(schema);
        db = new JdbcTemplate(dataSource);
        owner = insertUser("host@example.com");
        other = insertUser("other@example.com");

        var access = mock(AccessService.class);
        var cards = mock(CardService.class);
        var deck = new Deck();
        deck.setTitle("Солнечная система");
        deck.setType(DeckType.QUIZ);
        when(access.getDeckForRead("astronomy", owner)).thenReturn(deck);
        when(cards.list("astronomy", owner)).thenReturn(List.of(question()));

        var transaction = new TransactionInterceptor();
        transaction.setTransactionManager(new JdbcTransactionManager(dataSource));
        transaction.setTransactionAttributeSource(new AnnotationTransactionAttributeSource());
        games = transactional(new GameService(db, cards, access, new JsonMapper()), GameService.class, transaction);
        lobbies = transactional(new LobbyService(db, new SecretKeySpec(randomBytes(), "HmacSHA256"), games),
            LobbyService.class, transaction);
    }

    @AfterEach
    void dropSchema() {
        if (db != null) db.execute("DROP SCHEMA " + schema + " CASCADE");
    }

    @Test
    void opensOnlyPublishedEventsAndReusesTheCurrentVersionsRoom() {
        UUID eventId = saveDraft();
        UUID version = games.publish(eventId, owner, 1).publishedVersionId();

        var room = lobbies.open(eventId, owner);
        assertThat(room.code()).matches("[0-9]{6}");
        assertThat(room.inviteId()).isNotNull();
        assertThat(room.status()).isEqualTo(LobbyModels.Status.LOBBY);
        assertThat(room.players()).isEmpty();
        assertThat(lobbies.open(eventId, owner)).isEqualTo(room);
        assertThat(lobbies.host(room.id(), owner)).isEqualTo(room);
        assertThat(db.queryForObject("SELECT event_version_id FROM game_sessions WHERE id=?", UUID.class, room.id()))
            .isNotEqualTo(version);

        assertThatExceptionOfType(LobbyException.class).isThrownBy(() -> lobbies.open(eventId, other))
            .satisfies(error -> assertThat(error.status()).isEqualTo(HttpStatus.NOT_FOUND));
        assertThatExceptionOfType(LobbyException.class).isThrownBy(() -> lobbies.host(room.id(), other))
            .satisfies(error -> assertThat(error.status()).isEqualTo(HttpStatus.NOT_FOUND));
    }

    @Test
    void replaysTheSameJoinAndScopesTheTokenToOneRoom() throws Exception {
        var room = openPublishedRoom();
        UUID requestId = UUID.randomUUID();
        String secret = joinSecret();
        var request = new LobbyModels.JoinRequest(room.code(), "  Анна  ", null);
        var accepted = lobbies.join(request, requestId, secret);
        assertThat(lobbies.join(request, requestId, secret)).isEqualTo(accepted);
        assertThat(accepted.session().players()).containsExactly(new LobbyModels.Player(accepted.playerId(), "Анна"));
        assertThat(lobbies.guest(room.id(), accepted.token())).isEqualTo(accepted.session());
        assertThat(db.queryForObject("SELECT token_hash FROM session_players WHERE id=?", byte[].class, accepted.playerId()))
            .isEqualTo(MessageDigest.getInstance("SHA-256").digest(accepted.token().getBytes(StandardCharsets.UTF_8)));

        assertThatExceptionOfType(LobbyException.class).isThrownBy(() -> lobbies.join(request, requestId, joinSecret()))
            .satisfies(error -> assertThat(error.status()).isEqualTo(HttpStatus.CONFLICT));
        assertThatExceptionOfType(LobbyException.class).isThrownBy(() -> lobbies.guest(room.id(), secret))
            .satisfies(error -> assertThat(error.status()).isEqualTo(HttpStatus.UNAUTHORIZED));
        lobbies.close(room.id(), owner);
        var another = openPublishedRoom();
        assertThatExceptionOfType(LobbyException.class).isThrownBy(() -> lobbies.guest(another.id(), accepted.token()))
            .satisfies(error -> assertThat(error.status()).isEqualTo(HttpStatus.UNAUTHORIZED));
    }

    @Test
    void rejectsAnInvitationFromAnotherRoom() {
        var room = openPublishedRoom();
        lobbies.close(room.id(), owner);
        var another = openPublishedRoom();
        var mismatched = new LobbyModels.JoinRequest(another.code(), "Игрок", room.inviteId().toString());
        assertThatExceptionOfType(LobbyException.class).isThrownBy(() -> lobbies.join(mismatched, UUID.randomUUID(), joinSecret()))
            .satisfies(error -> assertThat(error.status()).isEqualTo(HttpStatus.NOT_FOUND));
        assertThat(lobbies.host(another.id(), owner).players()).isEmpty();
        var valid = new LobbyModels.JoinRequest(another.code(), "Игрок", another.inviteId().toString());
        assertThat(lobbies.join(valid, UUID.randomUUID(), joinSecret()).session().id()).isEqualTo(another.id());
    }

    @Test
    void closesRoomAndAllowsAnotherEvent() {
        var room = openPublishedRoom();
        var player = lobbies.join(new LobbyModels.JoinRequest(room.code(), "Игрок", null), UUID.randomUUID(), joinSecret());
        UUID another = saveDraft();
        games.publish(another, owner, 1);
        assertThatExceptionOfType(LobbyException.class).isThrownBy(() -> lobbies.open(another, owner))
            .satisfies(error -> assertThat(error.status()).isEqualTo(HttpStatus.CONFLICT));
        assertThat(lobbies.active(owner)).hasSize(1);
        assertThatExceptionOfType(LobbyException.class).isThrownBy(() -> lobbies.close(room.id(), other))
            .satisfies(error -> assertThat(error.status()).isEqualTo(HttpStatus.NOT_FOUND));
        assertThat(lobbies.close(room.id(), owner).status()).isEqualTo(LobbyModels.Status.CLOSED);
        assertThat(lobbies.close(room.id(), owner).status()).isEqualTo(LobbyModels.Status.CLOSED);
        assertThat(lobbies.guest(room.id(), player.token()).status()).isEqualTo(LobbyModels.Status.CLOSED);
        assertThat(lobbies.guest(room.id(), player.token()).players()).isEmpty();
        assertThatExceptionOfType(LobbyException.class).isThrownBy(() -> lobbies.join(new LobbyModels.JoinRequest(room.code(), "Игрок", null), UUID.randomUUID(), joinSecret()))
            .satisfies(error -> assertThat(error.status()).isEqualTo(HttpStatus.NOT_FOUND));
        assertThat(lobbies.active(owner)).isEmpty();
        assertThat(lobbies.open(another, owner).status()).isEqualTo(LobbyModels.Status.LOBBY);
    }

    @Test
    void concurrentOpensForDifferentEventsCreateOnlyOneRoom() throws Exception {
        UUID first = saveDraft();
        UUID second = saveDraft();
        games.publish(first, owner, 1);
        games.publish(second, owner, 1);
        var gate = new CyclicBarrier(2);
        try (var executor = Executors.newFixedThreadPool(2)) {
            var left = executor.submit(() -> tryOpenTogether(gate, first));
            var right = executor.submit(() -> tryOpenTogether(gate, second));
            assertThat(List.of(left.get(15, TimeUnit.SECONDS), right.get(15, TimeUnit.SECONDS)))
                .containsExactlyInAnyOrder(HttpStatus.OK, HttpStatus.CONFLICT);
        }
        assertThat(lobbies.active(owner)).hasSize(1);
    }

    private HttpStatus tryOpenTogether(CyclicBarrier gate, UUID event) throws Exception {
        gate.await(10, TimeUnit.SECONDS);
        try { lobbies.open(event, owner); return HttpStatus.OK; }
        catch (LobbyException failure) { return failure.status(); }
    }

    @Test
    void hostCanRemovePlayerWithoutReplayingJoinOrLosingSeat() {
        var room = openPublishedRoom();
        var request = new LobbyModels.JoinRequest(room.code(), "Игрок", null);
        var id = UUID.randomUUID();
        var secret = joinSecret();
        var player = lobbies.join(request, id, secret);
        var second = lobbies.join(request, UUID.randomUUID(), joinSecret());
        assertThatExceptionOfType(LobbyException.class).isThrownBy(() -> lobbies.kick(room.id(), player.playerId(), other))
            .satisfies(failure -> assertThat(failure.status()).isEqualTo(HttpStatus.NOT_FOUND));
        assertThat(lobbies.kick(room.id(), player.playerId(), owner).players()).hasSize(1);
        assertThat(lobbies.kick(room.id(), player.playerId(), owner).players()).hasSize(1);
        assertThat(lobbies.guest(room.id(), player.token()).status()).isEqualTo(LobbyModels.Status.KICKED);
        assertThatExceptionOfType(LobbyException.class).isThrownBy(() -> lobbies.join(request, id, secret))
            .satisfies(failure -> assertThat(failure.status()).isEqualTo(HttpStatus.GONE));
        var replacement = lobbies.join(request, UUID.randomUUID(), joinSecret());
        assertThat(replacement.session().players()).extracting(LobbyModels.Player::id)
            .containsExactly(replacement.playerId(), second.playerId());
    }

    @Test
    void openingASecondRoomCreatesNewSnapshotEvenWithoutEditingTheDraft() {
        UUID eventId = saveDraft();
        var first = lobbies.open(eventId, owner);
        UUID firstVersion = db.queryForObject("SELECT event_version_id FROM game_sessions WHERE id=?", UUID.class, first.id());
        lobbies.close(first.id(), owner);
        var second = lobbies.open(eventId, owner);
        UUID secondVersion = db.queryForObject("SELECT event_version_id FROM game_sessions WHERE id=?", UUID.class, second.id());
        assertThat(secondVersion).isNotEqualTo(firstVersion);
        assertThat(db.queryForObject("SELECT count(*) FROM event_versions WHERE event_id=?", Integer.class, eventId)).isEqualTo(2);
    }

    @Test
    void acceptsOnlyOneOfTwoRequestsForTheThirtiethSeat() throws Exception {
        var room = openPublishedRoom();
        var request = new LobbyModels.JoinRequest(room.code(), "Игрок", null);
        UUID firstId = UUID.randomUUID();
        String firstSecret = joinSecret();
        var first = lobbies.join(request, firstId, firstSecret);
        for (int seat = 2; seat <= 29; seat++) {
            lobbies.join(request, UUID.randomUUID(), joinSecret());
        }

        var gate = new CyclicBarrier(2);
        try (var executor = Executors.newFixedThreadPool(2)) {
            var left = executor.submit(() -> tryJoinTogether(gate, request));
            var right = executor.submit(() -> tryJoinTogether(gate, request));
            assertThat(List.of(left.get(15, TimeUnit.SECONDS), right.get(15, TimeUnit.SECONDS)))
                .containsExactlyInAnyOrder(HttpStatus.OK, HttpStatus.CONFLICT);
        }
        var players = lobbies.host(room.id(), owner).players();
        assertThat(players).hasSize(30).extracting(LobbyModels.Player::id).doesNotHaveDuplicates();
        assertThat(lobbies.join(request, firstId, firstSecret).playerId()).isEqualTo(first.playerId());
    }

    private HttpStatus tryJoinTogether(CyclicBarrier gate, LobbyModels.JoinRequest request) throws Exception {
        gate.await(10, TimeUnit.SECONDS);
        try {
            lobbies.join(request, UUID.randomUUID(), joinSecret());
            return HttpStatus.OK;
        } catch (LobbyException failure) {
            return failure.status();
        }
    }

    private LobbyModels.HostSession openPublishedRoom() {
        UUID eventId = saveDraft();
        games.publish(eventId, owner, 1);
        return lobbies.open(eventId, owner);
    }

    private UUID saveDraft() {
        UUID id = UUID.randomUUID();
        var stage = new GameModels.Stage(UUID.randomUUID(), "QUIZ", "Астрономия", "astronomy");
        games.save(id, owner, new GameModels.SaveRequest("Наука", 0L, List.of(stage)));
        return id;
    }

    private long insertUser(String email) {
        return db.queryForObject("""
            INSERT INTO users (email, username, password_hash, role, created_at)
            VALUES (?, 'Игрок', 'hash', 'USER', now()) RETURNING id
            """, Long.class, email);
    }

    private static Card question() {
        var block = new ContentBlock();
        block.setType("text");
        block.setContent("Какую планету называют красной?");
        var front = new CardSide();
        front.setBlocks(List.of(block));
        var card = new Card();
        card.setFront(front);
        card.setQuizOptions(List.of("Венера", "Марс"));
        card.setCorrectOption(1);
        return card;
    }

    private static byte[] randomBytes() {
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        return bytes;
    }

    private static String joinSecret() {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(randomBytes());
    }

    private static <T> T transactional(T service, Class<T> type, TransactionInterceptor transaction) {
        var proxy = new ProxyFactory(service);
        proxy.addAdvice(transaction);
        return type.cast(proxy.getProxy());
    }
}
