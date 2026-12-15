package com.cards.modules.games;

import com.cards.commons.security.CurrentUserId;
import com.cards.commons.web.GlobalExceptionHandler;
import com.cards.commons.web.NotFoundException;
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
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.support.JdbcTransactionManager;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.AnnotationTransactionAttributeSource;
import org.springframework.transaction.interceptor.TransactionInterceptor;
import org.testcontainers.DockerClientFactory;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.utility.DockerImageName;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.setup.MockMvcBuilders.standaloneSetup;

class GameConstructorPostgresTest {
    private static final JsonMapper JSON = new JsonMapper();
    private static final String TEST_USER = "cards_test";
    private static String jdbcUrl;
    private static String password;
    private static GenericContainer<?> postgres;

    private String schema;
    private JdbcTemplate db;
    private MockMvc mvc;
    private CurrentUserId currentUser;
    private AccessService access;
    private CardService cards;
    private long owner;
    private long other;

    @BeforeAll
    static void startDatabase() {
        jdbcUrl = System.getenv("CARDS_GAME_TEST_JDBC_URL");
        if (jdbcUrl != null) {
            // An independently provisioned test PostgreSQL can replace Testcontainers.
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
        schema = "game_test_" + UUID.randomUUID().toString().replace("-", "");
        var dataSource = new DriverManagerDataSource(jdbcUrl, TEST_USER, password);
        Flyway.configure().dataSource(dataSource).schemas(schema).target("2").load().migrate();
        dataSource.setSchema(schema);
        db = new JdbcTemplate(dataSource);
        owner = insertUser("owner@example.com");
        other = insertUser("other@example.com");
        Flyway.configure().dataSource(dataSource).schemas(schema).load().migrate();

        access = mock(AccessService.class);
        cards = mock(CardService.class);
        currentUser = mock(CurrentUserId.class);
        when(currentUser.getCurrentUserId()).thenReturn(owner);

        var tx = new TransactionInterceptor();
        tx.setTransactionManager(new JdbcTransactionManager(dataSource));
        tx.setTransactionAttributeSource(new AnnotationTransactionAttributeSource());
        var proxy = new ProxyFactory(new GameService(db, cards, access, JSON));
        proxy.addAdvice(tx);
        mvc = standaloneSetup(new GameController((GameService) proxy.getProxy(), currentUser))
            .setControllerAdvice(new GlobalExceptionHandler()).build();
    }

    @AfterEach
    void dropSchema() {
        if (db != null) db.execute("DROP SCHEMA " + schema + " CASCADE");
    }

    @Test
    void preservesOrderAndOwnerScopeAcrossRetryAndUpdate() throws Exception {
        UUID id = UUID.randomUUID();
        var first = stage("История", "history-quiz");
        var second = stage("Космос", null);
        var initial = new GameModels.SaveRequest("Первая игра", 0L, List.of(first, second));

        assertThat(save(id, initial).getResponse().getStatus()).isEqualTo(200);
        assertThat(save(id, initial).getResponse().getStatus()).isEqualTo(200);
        mvc.perform(get("/api/events")).andExpect(status().isOk())
            .andExpect(jsonPath("$.length()").value(1));

        var update = new GameModels.SaveRequest("Финал", 1L, List.of(second, first));
        assertThat(save(id, update).getResponse().getStatus()).isEqualTo(200);
        assertThat(save(id, new GameModels.SaveRequest("Устаревшее название", 1L, List.of())).getResponse().getStatus())
            .isEqualTo(409);
        mvc.perform(get("/api/events/{id}", id)).andExpect(status().isOk())
            .andExpect(jsonPath("$.revision").value(2))
            .andExpect(jsonPath("$.stages[0].id").value(second.id().toString()));

        when(currentUser.getCurrentUserId()).thenReturn(other);
        mvc.perform(get("/api/events/{id}", id)).andExpect(status().isNotFound());
        mvc.perform(post("/api/events/{id}/publish", id).contentType(MediaType.APPLICATION_JSON)
            .content("{\"revision\":2}")).andExpect(status().isNotFound());
        mvc.perform(get("/api/events")).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
    }

    @Test
    void concurrentEditsToOneRevisionAcceptOnlyOne() throws Exception {
        UUID id = UUID.randomUUID();
        save(id, new GameModels.SaveRequest("Исходный заголовок", 0L, List.of()));
        var barrier = new CyclicBarrier(2);

        try (var executor = Executors.newFixedThreadPool(2)) {
            var first = executor.submit(() -> {
                barrier.await(10, TimeUnit.SECONDS);
                return save(id, new GameModels.SaveRequest("Правка автора", 1L, List.of())).getResponse().getStatus();
            });
            var second = executor.submit(() -> {
                barrier.await(10, TimeUnit.SECONDS);
                return save(id, new GameModels.SaveRequest("Правка в другой вкладке", 1L, List.of())).getResponse().getStatus();
            });
            assertThat(List.of(first.get(15, TimeUnit.SECONDS), second.get(15, TimeUnit.SECONDS)))
                .containsExactlyInAnyOrder(200, 409);
        }
    }

    @Test
    void marketAndSettingsPersistAndAreCopiedIntoAnImmutableVersion() throws Exception {
        UUID id = UUID.randomUUID();
        UUID imageId = UUID.randomUUID();
        var market = new GameModels.MarketSettings("Утонет ли Губка Боб?", "Да", "Нет", 60, 10, 500, true, true, "RETURN", 0, "PENALTY", 50, imageId);
        var stage = new GameModels.Stage(UUID.randomUUID(), "MARKET", "Прогноз", null, null, market);
        var request = new GameModels.SaveRequest("Игра", 0L, List.of(stage), 800);
        assertThat(save(id, request).getResponse().getStatus()).isEqualTo(200);
        assertThat(save(id, request).getResponse().getStatus()).isEqualTo(200);
        mvc.perform(get("/api/events/{id}", id)).andExpect(status().isOk())
            .andExpect(jsonPath("$.initialBalance").value(800))
            .andExpect(jsonPath("$.stages[0].market.question").value("Утонет ли Губка Боб?"))
            .andExpect(jsonPath("$.stages[0].market.noBets").value("PENALTY"));
        mvc.perform(post("/api/events/{id}/publish", id).contentType(MediaType.APPLICATION_JSON)
            .content("{\"revision\":1}")).andExpect(status().isOk());
        assertThat(db.queryForObject("SELECT question FROM event_version_market_settings", String.class)).isEqualTo("Утонет ли Губка Боб?");
        assertThat(db.queryForObject("SELECT image_id FROM event_version_market_settings", UUID.class)).isEqualTo(imageId);
        assertThat(db.queryForObject("SELECT initial_balance FROM event_version_game_settings", Integer.class)).isEqualTo(800);
    }

    @Test
    void oldClientDoesNotEraseQuizSettingsOrInitialBalance() throws Exception {
        UUID id = UUID.randomUUID();
        UUID stageId = UUID.randomUUID();
        var stage = new GameModels.Stage(stageId, "QUIZ", "Викторина", "history-quiz",
            new GameModels.QuizSettings(45, 500, 200, 30), null);
        assertThat(save(id, new GameModels.SaveRequest("Игра", 0L, List.of(stage), 800)).getResponse().getStatus()).isEqualTo(200);
        var legacy = new GameModels.Stage(stageId, "QUIZ", "Викторина", "history-quiz");
        assertThat(save(id, new GameModels.SaveRequest("Новое название", 1L, List.of(legacy))).getResponse().getStatus()).isEqualTo(200);
        mvc.perform(get("/api/events/{id}", id)).andExpect(status().isOk())
            .andExpect(jsonPath("$.initialBalance").value(800))
            .andExpect(jsonPath("$.stages[0].quiz.seconds").value(45))
            .andExpect(jsonPath("$.stages[0].quiz.speedBonus").value(200));
    }

    @Test
    void transitionSettingsPersistAndOldClientsDoNotEraseThem() throws Exception {
        UUID id = UUID.randomUUID();
        var transition = new GameModels.TransitionSettings(false, 23);
        var request = new GameModels.SaveRequest("Игра", 0L, List.of(), 0, transition);
        assertThat(save(id, request).getResponse().getStatus()).isEqualTo(200);
        assertThat(save(id, request).getResponse().getStatus()).isEqualTo(200);
        assertThat(save(id, new GameModels.SaveRequest("Название", 1L, List.of())).getResponse().getStatus()).isEqualTo(200);
        mvc.perform(get("/api/events/{id}", id)).andExpect(status().isOk())
            .andExpect(jsonPath("$.transition.enabled").value(false)).andExpect(jsonPath("$.transition.delay").value(23));
    }

    @Test
    void publishesIndependentQuestionAndProtectsTheAnswer() throws Exception {
        var card = quizCard();
        UUID imageId = UUID.randomUUID();
        card.setImageId(imageId.toString());
        card.setDeckId("0123456789abcdef01234567");
        provideCards("astronomy", List.of(card));
        UUID id = UUID.randomUUID();
        var stage = stage("Астрономия", "astronomy");
        save(id, new GameModels.SaveRequest("Наука", 0L, List.of(stage)));

        String version = publishedVersion(id, 1);
        assertThat(publishedVersion(id, 1)).isEqualTo(version);
        assertThat(db.queryForObject("SELECT question::text FROM event_version_questions", String.class))
            .contains("Какую планету называют красной?").doesNotContain("Объяснение про оксид железа");
        assertThat(db.queryForObject("SELECT answer::text FROM event_version_questions", String.class))
            .contains("Объяснение про оксид железа");
        assertThat(db.queryForObject("SELECT image_id FROM event_version_questions", UUID.class)).isEqualTo(imageId);
        assertThat(db.queryForObject("SELECT source_deck_id FROM event_version_questions", String.class)).isEqualTo(card.getDeckId());
        assertThat(db.queryForList("SELECT text FROM event_version_options ORDER BY position", String.class))
            .containsExactly("Венера", "Марс");
        assertThat(db.queryForObject("SELECT text FROM event_version_options WHERE correct", String.class)).isEqualTo("Марс");

        card.setQuizOptions(List.of("Венера", "Юпитер"));
        when(cards.list("astronomy", owner)).thenReturn(List.of());
        save(id, new GameModels.SaveRequest("Новая версия игры", 1L, List.of()));
        mvc.perform(get("/api/events/{id}", id)).andExpect(status().isOk())
            .andExpect(jsonPath("$.publishedVersionId").value(version))
            .andExpect(jsonPath("$.publishedRevision").value(1));
        assertThat(db.queryForObject("SELECT text FROM event_version_options WHERE correct", String.class)).isEqualTo("Марс");
    }

    @Test
    void rollsBackAnInvalidPublicationAndDeletesOnlyTheOwnersData() throws Exception {
        provideCards("valid", List.of(quizCard()));
        when(access.getDeckForRead("missing", owner)).thenThrow(new NotFoundException("Колода не найдена"));
        UUID id = UUID.randomUUID();
        save(id, new GameModels.SaveRequest("Наука", 0L, List.of(stage("Астрономия", "valid"), stage("История", "missing"))));

        mvc.perform(post("/api/events/{id}/publish", id).contentType(MediaType.APPLICATION_JSON)
            .content("{\"revision\":1}")).andExpect(status().isConflict())
            .andExpect(jsonPath("$.message").isString());
        assertThat(db.queryForObject("SELECT count(*) FROM event_versions", Long.class)).isZero();

        save(id, new GameModels.SaveRequest("Наука", 1L, List.of(stage("Астрономия", "valid"))));
        publishedVersion(id, 2);
        when(currentUser.getCurrentUserId()).thenReturn(other);
        var another = UUID.randomUUID();
        save(another, new GameModels.SaveRequest("Чужая игра", 0L, List.of()));
        db.update("DELETE FROM users WHERE id=?", owner);
        assertThat(db.queryForObject("SELECT count(*) FROM event_versions", Long.class)).isZero();
        mvc.perform(get("/api/events/{id}", another)).andExpect(status().isOk());
    }

    @Test
    void requiresLegacyQuestionAndAnswerToBeSeparateBeforePublication() throws Exception {
        var card = quizCard();
        card.setFront(textSide("Столица?→Москва"));
        provideCards("geography", List.of(card));
        UUID id = UUID.randomUUID();
        save(id, new GameModels.SaveRequest("География", 0L, List.of(stage("Города", "geography"))));
        mvc.perform(post("/api/events/{id}/publish", id).contentType(MediaType.APPLICATION_JSON)
            .content("{\"revision\":1}")).andExpect(status().isConflict());
        assertThat(db.queryForObject("SELECT count(*) FROM event_version_questions", Long.class)).isZero();

        card.setFront(textSide("Как читать запись А→Б?"));
        card.setBack(textSide("Стрелка задаёт направление"));
        publishedVersion(id, 1);
        assertThat(db.queryForObject("SELECT question::text FROM event_version_questions", String.class))
            .contains("А→Б").doesNotContain("Стрелка задаёт направление");
    }

    private MvcResult save(UUID id, GameModels.SaveRequest body) throws Exception {
        return mvc.perform(put("/api/events/{id}", id).contentType(MediaType.APPLICATION_JSON)
            .content(JSON.writeValueAsString(body))).andReturn();
    }

    private String publishedVersion(UUID id, int revision) throws Exception {
        var response = mvc.perform(post("/api/events/{id}/publish", id).contentType(MediaType.APPLICATION_JSON)
            .content(JSON.writeValueAsString(new GameModels.PublishRequest(revision))))
            .andExpect(status().isOk()).andReturn().getResponse();
        return JSON.readTree(response.getContentAsString()).path("publishedVersionId").asString();
    }

    private long insertUser(String email) {
        return db.queryForObject("""
            INSERT INTO users (email, username, password_hash, role, created_at)
            VALUES (?, 'Игрок', 'hash', 'USER', now()) RETURNING id
            """, Long.class, email);
    }

    private void provideCards(String deckId, List<Card> contents) {
        var deck = new Deck();
        deck.setTitle("Солнечная система");
        deck.setType(DeckType.QUIZ);
        when(access.getDeckForRead(deckId, owner)).thenReturn(deck);
        when(cards.list(deckId, owner)).thenReturn(contents);
    }

    private GameModels.Stage stage(String title, String deckId) {
        return new GameModels.Stage(UUID.randomUUID(), "QUIZ", title, deckId);
    }

    private Card quizCard() {
        var card = new Card();
        var block = new ContentBlock();
        block.setType("richText");
        block.setData(Map.of("doc", Map.of("type", "doc", "content", List.of(
            paragraph("Какую планету называют красной?"), Map.of("type", "horizontalRule"),
            paragraph("Объяснение про оксид железа")))));
        var front = new CardSide();
        front.setBlocks(List.of(block));
        card.setFront(front);
        card.setQuizOptions(List.of("Венера", "", "Марс"));
        card.setCorrectOption(2);
        return card;
    }

    private Map<String, Object> paragraph(String text) {
        return Map.of("type", "paragraph", "content", List.of(Map.of("type", "text", "text", text)));
    }

    private CardSide textSide(String text) {
        var block = new ContentBlock();
        block.setType("text");
        block.setContent(text);
        var side = new CardSide();
        side.setBlocks(List.of(block));
        return side;
    }
}
