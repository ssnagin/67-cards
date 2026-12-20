package com.cards.modules.games.engine;

import com.cards.modules.games.model.play.*;

import com.cards.modules.games.model.LobbyModels;

import com.cards.modules.games.model.GameModels;

import com.cards.modules.games.api.*;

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
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.orm.jpa.JpaTransactionManager;
import org.springframework.orm.jpa.LocalContainerEntityManagerFactoryBean;
import org.springframework.orm.jpa.vendor.HibernateJpaVendorAdapter;
import org.springframework.transaction.annotation.AnnotationTransactionAttributeSource;
import org.springframework.transaction.interceptor.TransactionInterceptor;
import org.testcontainers.DockerClientFactory;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.utility.DockerImageName;
import tools.jackson.databind.json.JsonMapper;

import javax.crypto.spec.SecretKeySpec;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

abstract class LobbyPostgresFixture {
    private static final String TEST_USER = "cards_test";
    private static final SecureRandom RANDOM = new SecureRandom();
    private static String jdbcUrl;
    private static String password;
    private static GenericContainer<?> postgres;

    private String schema;
    JdbcTemplate db;
    GameService games;
    LobbyService lobbies;
    PlayService play;
    JeopardyBuzzer buzzer;
    LocalContainerEntityManagerFactoryBean entityManagerFactory;
    JpaTransactionManager transactionManager;
    long owner;
    long other;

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
        entityManagerFactory = new LocalContainerEntityManagerFactoryBean();
        entityManagerFactory.setDataSource(dataSource);
        entityManagerFactory.setPackagesToScan("com.cards.modules.games.persistence");
        entityManagerFactory.setJpaVendorAdapter(new HibernateJpaVendorAdapter());
        entityManagerFactory.setJpaPropertyMap(java.util.Map.of("hibernate.hbm2ddl.auto", "validate"));
        entityManagerFactory.afterPropertiesSet();
        transactionManager = new JpaTransactionManager(entityManagerFactory.getObject());
        owner = insertUser("host@example.com", "Ведущий");
        other = insertUser("other@example.com", "Игрок");

        var access = mock(AccessService.class);
        var cards = mock(CardService.class);
        var deck = new Deck();
        deck.setTitle("Солнечная система");
        deck.setType(DeckType.QUIZ);
        when(access.getDeckForRead("astronomy", owner)).thenReturn(deck);
        when(cards.list("astronomy", owner)).thenReturn(List.of(question()));

        var transaction = new TransactionInterceptor();
        transaction.setTransactionManager(transactionManager);
        transaction.setTransactionAttributeSource(new AnnotationTransactionAttributeSource());
        games = transactional(new GameService(db, cards, access, new JsonMapper()), GameService.class, transaction);
        lobbies = transactional(new LobbyService(db, new SecretKeySpec(randomBytes(), "HmacSHA256"), games),
            LobbyService.class, transaction);
        var entityManager = org.springframework.orm.jpa.SharedEntityManagerCreator.createSharedEntityManager(entityManagerFactory.getObject());
        play = transactional(new PlayService(db, new JsonMapper(), transactionManager, entityManager), PlayService.class, transaction);
        buzzer = transactional(new JeopardyBuzzer(db), JeopardyBuzzer.class, transaction);
    }

    @AfterEach
    void dropSchema() {
        if (entityManagerFactory != null) entityManagerFactory.destroy();
        if (db != null) db.execute("DROP SCHEMA " + schema + " CASCADE");
    }

    LobbyModels.HostSession openPublishedRoom() {
        UUID eventId = saveDraft();
        games.publish(eventId, owner, 1);
        return lobbies.open(eventId, owner);
    }

    UUID saveDraft() {
        UUID id = UUID.randomUUID();
        var stage = new GameModels.Stage(UUID.randomUUID(), "QUIZ", "Астрономия", "astronomy");
        games.save(id, owner, new GameModels.SaveRequest("Наука", 0L, List.of(stage)));
        return id;
    }

    private long insertUser(String email, String username) {
        return db.queryForObject("""
            INSERT INTO users (email, username, password_hash, role, created_at)
            VALUES (?, ?, 'hash', 'USER', now()) RETURNING id
            """, Long.class, email, username);
    }

    static Card question() {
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

    static byte[] randomBytes() {
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        return bytes;
    }

    static String joinSecret() {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(randomBytes());
    }

    static <T> T transactional(T service, Class<T> type, TransactionInterceptor transaction) {
        var proxy = new ProxyFactory(service);
        proxy.addAdvice(transaction);
        return type.cast(proxy.getProxy());
    }

    final void makeRoundReady(UUID session, UUID round) {
        db.update("UPDATE game_rounds SET deadline=clock_timestamp()+(deadline-opened_at), opened_at=clock_timestamp()-interval '1 millisecond' WHERE id=?", round);
        assertThat(play.hostView(session, owner).phase()).isEqualTo("OPEN");
    }
}
