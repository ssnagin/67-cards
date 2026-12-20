package com.cards.modules.games.engine;

import com.cards.modules.games.model.GameModels;

import com.cards.modules.games.api.*;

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
        Flyway.configure().dataSource(dataSource).schemas(schema).load().migrate();
        dataSource.setSchema(schema);
        db = new JdbcTemplate(dataSource);
        owner = insertUser("owner@example.com", "Автор");
        other = insertUser("other@example.com", "Игрок");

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
    void publishesMoreOptionsThanOnePostgresStatementCanBind() throws Exception {
        var card = quizCard();
        card.setQuizOptions(java.util.stream.IntStream.range(0, 16_384).mapToObj(i -> "Вариант " + i).toList());
        card.setCorrectOption(2);
        provideCards("astronomy", List.of(card));
        UUID event = UUID.randomUUID();
        assertThat(save(event, new GameModels.SaveRequest("Игра", 0L, List.of(stage("Викторина", "astronomy"))))
            .getResponse().getStatus()).isEqualTo(200);
        publishedVersion(event, 1);
        assertThat(db.queryForObject("SELECT count(*) FROM event_version_options", Integer.class)).isEqualTo(16_384);
        assertThat(db.queryForObject("SELECT count(*) FROM event_version_options WHERE position=16383", Integer.class)).isEqualTo(1);
        assertThat(db.queryForObject("SELECT position FROM event_version_options WHERE correct", Integer.class)).isEqualTo(2);
    }

    @Test
    void publishedQuestionsPreserveAnswerRulesAndOrder() throws Exception {
        var first = quizCard();
        var second = quizCard();
        second.setAnswerRule("ALL");
        provideCards("astronomy", List.of(first, second));
        UUID event = UUID.randomUUID();
        assertThat(save(event, new GameModels.SaveRequest("Тест", 0L, List.of(stage("Космос", "astronomy"))))
            .getResponse().getStatus()).isEqualTo(200);
        publishedVersion(event, 1);
        assertThat(db.queryForList("SELECT answer_rule FROM event_version_questions ORDER BY position", String.class))
            .containsExactly("ANY", "ALL");
        assertThat(db.queryForList("""
            SELECT q.position || ':' || o.position || ':' || o.text || ':' || o.correct
            FROM event_version_questions q JOIN event_version_options o ON o.question_id=q.id
            ORDER BY q.position, o.position
            """, String.class)).containsExactly("0:0:Венера:false", "0:1:Марс:true",
                "1:0:Венера:false", "1:1:Марс:true");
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
        var market = new GameModels.MarketSettings("Утонет ли Губка Боб?", "Да", "Нет", 60, 10, 500, true, true, "RETURN", 0, "PENALTY", 50, imageId, 1);
        var stage = new GameModels.Stage(UUID.randomUUID(), "MARKET", "Прогноз", null, null, market);
        var request = new GameModels.SaveRequest("Игра", 0L, List.of(stage), 800);
        assertThat(save(id, request).getResponse().getStatus()).isEqualTo(200);
        assertThat(save(id, request).getResponse().getStatus()).isEqualTo(200);
        mvc.perform(get("/api/events/{id}", id)).andExpect(status().isOk())
            .andExpect(jsonPath("$.initialBalance").value(800))
            .andExpect(jsonPath("$.stages[0].market.question").value("Утонет ли Губка Боб?"))
            .andExpect(jsonPath("$.stages[0].market.noBets").value("PENALTY"))
            .andExpect(jsonPath("$.stages[0].market.presetOutcome").value(1));
        mvc.perform(post("/api/events/{id}/publish", id).contentType(MediaType.APPLICATION_JSON)
            .content("{\"revision\":1}")).andExpect(status().isOk());
        assertThat(db.queryForObject("SELECT question FROM event_version_market_settings", String.class)).isEqualTo("Утонет ли Губка Боб?");
        assertThat(db.queryForObject("SELECT image_id FROM event_version_market_settings", UUID.class)).isEqualTo(imageId);
        assertThat(db.queryForObject("SELECT preset_outcome FROM event_version_market_settings", Integer.class)).isEqualTo(1);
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
    void dynamicBalanceSettingsPersistAndPublishedVersionDoesNotChange() throws Exception {
        provideCards("astronomy", List.of(quizCard()));
        UUID event = UUID.randomUUID();
        var missingThreshold = new GameModels.DynamicBalance(true, List.of(15, 10, 5), List.of(50, 25, 15), true, null, 2);
        assertThat(save(UUID.randomUUID(), new GameModels.SaveRequest("Ошибка", 0L, List.of(), 0, null, missingThreshold)).getResponse().getStatus()).isBetween(400, 499);
        var dynamic = new GameModels.DynamicBalance(true, List.of(15, 10, 5), List.of(50, 25, 15), true, 80L, 2);
        var stages = List.of(stage("Астрономия", "astronomy"));
        assertThat(save(event, new GameModels.SaveRequest("Игра", 0L, stages, 0, null, dynamic)).getResponse().getStatus()).isEqualTo(200);
        mvc.perform(get("/api/events/{id}", event)).andExpect(status().isOk())
            .andExpect(jsonPath("$.dynamicBalance.enabled").value(true)).andExpect(jsonPath("$.dynamicBalance.leadThresholdPercent").value(80))
            .andExpect(jsonPath("$.dynamicBalance.leaderPenalties[0]").value(15));
        publishedVersion(event, 1);
        assertThat(db.queryForObject("SELECT lead_threshold_percent FROM event_version_dynamic_balance", Long.class)).isEqualTo(80);
        assertThat(db.queryForObject("SELECT trailing_bonus FROM event_version_rank_modifiers WHERE position=1", Integer.class)).isEqualTo(50);
        assertThat(db.queryForList("SELECT leader_penalty FROM event_version_rank_modifiers ORDER BY position", Integer.class)).containsExactly(15, 10, 5);
        assertThat(db.queryForList("SELECT trailing_bonus FROM event_version_rank_modifiers ORDER BY position", Integer.class)).containsExactly(50, 25, 15);
        // An older client omitting dynamicBalance must preserve existing settings.
        assertThat(save(event, new GameModels.SaveRequest("Игра", 1L, stages)).getResponse().getStatus()).isEqualTo(200);
        mvc.perform(get("/api/events/{id}", event)).andExpect(jsonPath("$.dynamicBalance.enabled").value(true));
        var changed = new GameModels.DynamicBalance(false, List.of(1,2,3), List.of(4,5,6), false, 1L, 1);
        assertThat(save(event, new GameModels.SaveRequest("Игра", 2L, stages, null, null, changed)).getResponse().getStatus()).isEqualTo(200);
        assertThat(db.queryForObject("SELECT lead_threshold_percent FROM event_version_dynamic_balance", Long.class)).isEqualTo(80);
        assertThat(db.queryForObject("SELECT enabled FROM event_version_dynamic_balance", Boolean.class)).isTrue();
    }

    @Test
    void jeopardyPublishesMixedCardsInOneCategory() throws Exception {
        var oral = quizCard(); oral.setId("oral"); oral.setQuizOptions(null); oral.setCorrectOption(null);
        var choice = quizCard(); choice.setId("choice");
        provideCards("mixed", List.of(oral, choice));
        UUID event = UUID.randomUUID();
        var category = new GameModels.JeopardyCategory(UUID.randomUUID(), "Вопросы", "mixed", List.of(new GameModels.JeopardyPrice("oral", 100), new GameModels.JeopardyPrice("choice", 200)));
        var stage = new GameModels.Stage(UUID.randomUUID(), "JEOPARDY", "Своя игра", null, null, null, new GameModels.JeopardySettings(List.of(category), 30, null, "CHOICE", 100));
        assertThat(save(event, new GameModels.SaveRequest("Игра", 0L, List.of(stage))).getResponse().getStatus()).isEqualTo(200);
        publishedVersion(event, 1);
        assertThat(db.queryForObject("SELECT count(*) FROM event_version_questions", Integer.class)).isEqualTo(2);
        assertThat(db.queryForObject("SELECT count(DISTINCT question_id) FROM event_version_options", Integer.class)).isZero();
    }

    @Test
    void jeopardyStagePublishesCurrentCollectionCategories() throws Exception {
        var first = quizCard(); first.setId("first"); first.setPoints(300);
        var second = quizCard(); second.setId("second"); second.setPoints(500);
        String categoryA = UUID.randomUUID().toString(); String categoryB = UUID.randomUUID().toString();
        first.setCategoryId(categoryA); second.setCategoryId(categoryB);
        provideCards("my-deck", List.of(first, second));
        access.getDeckForRead("my-deck", owner).setType(DeckType.JEOPARDY);
        when(cards.categories("my-deck", owner)).thenReturn(List.of(new com.cards.modules.content.deck.DeckCategory(categoryB, "my-deck", "Вторая", 0), new com.cards.modules.content.deck.DeckCategory(categoryA, "my-deck", "Первая", 1)));
        UUID event = UUID.randomUUID();
        var stage = new GameModels.Stage(UUID.randomUUID(), "JEOPARDY", "Своя игра", "my-deck", null, null, new GameModels.JeopardySettings(List.of()));
        assertThat(save(event, new GameModels.SaveRequest("Игра", 0L, List.of(stage))).getResponse().getStatus()).isEqualTo(200);
        publishedVersion(event, 1);
        assertThat(db.queryForList("SELECT title FROM event_version_jeopardy_categories ORDER BY position", String.class)).containsExactly("Вторая", "Первая");
        assertThat(db.queryForList("SELECT points FROM event_version_jeopardy_questions ORDER BY points", Integer.class)).containsExactly(300, 500);
    }

    @Test
    void rouletteSettingsRoundTripAndRetryWithoutLosingWeights() throws Exception {
        var weights = new java.util.ArrayList<>(java.util.Collections.nCopies(37, 1)); weights.set(0, 0); weights.set(7, 8);
        var settings = new GameModels.RouletteSettings(45, 10, 500, weights, java.util.stream.Stream.of("36", "1.50", "2", "2", "2").map(java.math.BigDecimal::new).toList());
        var stage = new GameModels.Stage(UUID.randomUUID(), "ROULETTE", "Рулетка", null, null, null, null, null, settings);
        UUID event = UUID.randomUUID(); var request = new GameModels.SaveRequest("Игра", 0L, List.of(stage));
        assertThat(save(event, request).getResponse().getStatus()).isEqualTo(200);
        assertThat(save(event, request).getResponse().getStatus()).isEqualTo(200);
        assertThat(db.queryForList("SELECT weight FROM event_draft_roulette_sectors ORDER BY number", Integer.class))
            .containsExactlyElementsOf(weights);
        assertThat(db.queryForList("SELECT kind || ':' || multiplier::text FROM event_draft_roulette_multipliers ORDER BY kind", String.class))
            .containsExactly("BLACK:2.00", "EVEN:2.00", "NUMBER:36.00", "ODD:2.00", "RED:1.50");
        mvc.perform(get("/api/events/{id}", event)).andExpect(status().isOk()).andExpect(jsonPath("$.stages[0].roulette.weights[7]").value(8)).andExpect(jsonPath("$.stages[0].roulette.multipliers[1]").value(1.5));
        publishedVersion(event, 1);
        assertThat(db.queryForObject("SELECT weight FROM event_version_roulette_sectors WHERE number=7", Integer.class)).isEqualTo(8);
        assertThat(db.queryForList("SELECT weight FROM event_version_roulette_sectors ORDER BY number", Integer.class))
            .containsExactlyElementsOf(weights);
        assertThat(db.queryForList("SELECT kind || ':' || multiplier::text FROM event_version_roulette_multipliers ORDER BY kind", String.class))
            .containsExactly("BLACK:2.00", "EVEN:2.00", "NUMBER:36.00", "ODD:2.00", "RED:1.50");
    }

    @Test
    void publishesAllHundredAuctionLotsInOrder() throws Exception {
        var lots = java.util.stream.IntStream.range(0, 100)
            .mapToObj(i -> new GameModels.AuctionLot(UUID.randomUUID(), "Лот " + i, "Описание", "Награда", i))
            .toList();
        var auction = new GameModels.AuctionSettings(30, 1, 0, lots);
        var stage = new GameModels.Stage(UUID.randomUUID(), "AUCTION", "Аукцион", null, null, null, null, auction);
        UUID event = UUID.randomUUID();
        assertThat(save(event, new GameModels.SaveRequest("Игра", 0L, List.of(stage))).getResponse().getStatus()).isEqualTo(200);
        publishedVersion(event, 1);
        var expected = java.util.stream.IntStream.range(0, 100).mapToObj(i -> "Лот " + i).toList();
        assertThat(db.queryForList("SELECT title FROM event_draft_auction_lots ORDER BY position", String.class)).containsExactlyElementsOf(expected);
        assertThat(db.queryForList("SELECT title FROM event_version_auction_lots ORDER BY position", String.class)).containsExactlyElementsOf(expected);
        assertThat(db.queryForList("SELECT id FROM event_draft_auction_lots ORDER BY position", UUID.class))
            .containsExactlyElementsOf(lots.stream().map(GameModels.AuctionLot::id).toList());
        assertThat(db.queryForObject("SELECT count(*) FROM event_version_auction_lots v JOIN event_draft_auction_lots d ON d.id=v.id", Integer.class)).isZero();
    }

    @Test
    void publishesAllFiftyCaseSectorsInOrder() throws Exception {
        var sectors = java.util.stream.IntStream.range(0, 50)
            .mapToObj(i -> new GameModels.CaseSector(UUID.randomUUID(), "Сектор " + i, 1, "POINTS", (long) i, null, null))
            .toList();
        var stage = new GameModels.Stage(UUID.randomUUID(), "CASE", "Кейс", null, null, null, null, null, null, new GameModels.CaseSettings("AUTO", sectors));
        UUID event = UUID.randomUUID();
        assertThat(save(event, new GameModels.SaveRequest("Игра", 0L, List.of(stage))).getResponse().getStatus()).isEqualTo(200);
        publishedVersion(event, 1);
        var expected = java.util.stream.IntStream.range(0, 50).mapToObj(i -> "Сектор " + i).toList();
        assertThat(db.queryForList("SELECT title FROM event_draft_case_sectors ORDER BY position", String.class)).containsExactlyElementsOf(expected);
        assertThat(db.queryForList("SELECT title FROM event_version_case_sectors ORDER BY position", String.class)).containsExactlyElementsOf(expected);
        assertThat(db.queryForObject("SELECT count(*) FROM event_version_case_sectors v JOIN event_draft_case_sectors d ON d.id=v.id", Integer.class)).isZero();
    }

    @Test
    void caseSettingsRoundTripCopyIntoSessionsAndRejectZeroWeight() throws Exception {
        var sectors = List.of(
            new GameModels.CaseSector(UUID.randomUUID(), "Плюс", 30, "POINTS", 500L, null, null),
            new GameModels.CaseSector(UUID.randomUUID(), "Процент", 20, "PERCENT", null, -20, 30));
        var stage = new GameModels.Stage(UUID.randomUUID(), "CASE", "Кейс", null, null, null, null, null, null, new GameModels.CaseSettings("HOST", sectors));
        UUID event = UUID.randomUUID(); var request = new GameModels.SaveRequest("Игра", 0L, List.of(stage));
        assertThat(save(event, request).getResponse().getStatus()).isEqualTo(200);
        assertThat(save(event, request).getResponse().getStatus()).isEqualTo(200);
        assertThat(db.queryForList("SELECT id FROM event_draft_case_sectors ORDER BY position", UUID.class))
            .containsExactly(sectors.get(0).id(), sectors.get(1).id());
        mvc.perform(get("/api/events/{id}", event)).andExpect(status().isOk())
            .andExpect(jsonPath("$.stages[0].caseSettings.launchMode").value("HOST"))
            .andExpect(jsonPath("$.stages[0].caseSettings.sectors[0].title").value("Плюс"))
            .andExpect(jsonPath("$.stages[0].caseSettings.sectors[0].amount").value(500))
            .andExpect(jsonPath("$.stages[0].caseSettings.sectors[1].minPercent").value(-20))
            .andExpect(jsonPath("$.stages[0].caseSettings.sectors[1].maxPercent").value(30));
        publishedVersion(event, 1);
        assertThat(db.queryForObject("SELECT launch_mode FROM event_version_case_settings", String.class)).isEqualTo("HOST");
        assertThat(db.queryForList("SELECT kind FROM event_version_case_sectors ORDER BY position", String.class)).containsExactly("POINTS", "PERCENT");
        assertThat(db.queryForList("SELECT weight FROM event_version_case_sectors ORDER BY position", Integer.class)).containsExactly(30, 20);
        var zero = new GameModels.CaseSettings("AUTO", List.of(new GameModels.CaseSector(UUID.randomUUID(), "Пусто", 0, "POINTS", 10L, null, null)));
        var badStage = new GameModels.Stage(UUID.randomUUID(), "CASE", "Кейс", null, null, null, null, null, null, zero);
        assertThat(save(UUID.randomUUID(), new GameModels.SaveRequest("Ошибка", 0L, List.of(badStage))).getResponse().getStatus()).isBetween(400, 499);
    }

    @Test
    void jeopardyCollectionPublishesOpenAnswerWithoutQuizOptions() throws Exception {
        var card = quizCard();
        card.setId("card-a");
        card.setQuizOptions(null);
        card.setCorrectOption(null);
        provideCards("open-deck", List.of(card));
        var deck = access.getDeckForRead("open-deck", owner);
        deck.setType(DeckType.JEOPARDY);
        UUID event = UUID.randomUUID();
        var category = new GameModels.JeopardyCategory(UUID.randomUUID(), "Космос", "open-deck", List.of(new GameModels.JeopardyPrice("card-a", 500)));
        var stage = new GameModels.Stage(UUID.randomUUID(), "JEOPARDY", "Своя игра", null, null, null, new GameModels.JeopardySettings(List.of(category)));
        assertThat(save(event, new GameModels.SaveRequest("Игра", 0L, List.of(stage))).getResponse().getStatus()).isEqualTo(200);
        publishedVersion(event, 1);
        assertThat(db.queryForObject("SELECT answer::text FROM event_version_questions", String.class)).contains("оксид железа");
        assertThat(db.queryForObject("SELECT count(*) FROM event_version_options", Integer.class)).isZero();
    }

    @Test
    void jeopardyConstructorCopiesCategoriesAndRollsBackInvalidPublication() throws Exception {
        var card = quizCard(); card.setId("card-a");
        provideCards("astronomy", List.of(card));
        UUID event = UUID.randomUUID();
        var category = new GameModels.JeopardyCategory(UUID.randomUUID(), "Космос", "astronomy", List.of(new GameModels.JeopardyPrice("card-a", 500)));
        var stage = new GameModels.Stage(UUID.randomUUID(), "JEOPARDY", "Своя игра", null, null, null, new GameModels.JeopardySettings(List.of(category), 45, 0));
        var request = new GameModels.SaveRequest("Игра", 0L, List.of(stage));
        assertThat(save(event, request).getResponse().getStatus()).isEqualTo(200);
        assertThat(save(event, request).getResponse().getStatus()).isEqualTo(200);
        var duplicate = new GameModels.JeopardyCategory(category.id(), category.title(), category.deckId(), List.of(category.prices().getFirst(), category.prices().getFirst()));
        var invalidStage = new GameModels.Stage(stage.id(), stage.type(), stage.title(), null, null, null, new GameModels.JeopardySettings(List.of(duplicate)));
        assertThat(save(UUID.randomUUID(), new GameModels.SaveRequest("Ошибка", 0L, List.of(invalidStage))).getResponse().getStatus()).isBetween(400, 499);
        var duplicateStage = new GameModels.Stage(stage.id(), stage.type(), stage.title(), null, null, null, new GameModels.JeopardySettings(List.of(category, category)));
        assertThat(save(UUID.randomUUID(), new GameModels.SaveRequest("Ошибка", 0L, List.of(duplicateStage))).getResponse().getStatus()).isBetween(400, 499);
        mvc.perform(get("/api/events/{id}", event)).andExpect(status().isOk()).andExpect(jsonPath("$.stages[0].jeopardy.categories[0].prices[0].points").value(500))
            .andExpect(jsonPath("$.stages[0].jeopardy.seconds").value(45)).andExpect(jsonPath("$.stages[0].jeopardy.wrongPenalty").value(0));
        publishedVersion(event, 1);
        assertThat(db.queryForObject("SELECT points FROM event_version_jeopardy_questions", Integer.class)).isEqualTo(500);
        assertThat(db.queryForObject("SELECT seconds FROM event_version_stages WHERE type='JEOPARDY'", Integer.class)).isEqualTo(45);
        assertThat(db.queryForObject("SELECT wrong_penalty FROM event_version_jeopardy_settings", Integer.class)).isZero();
        assertThat(new GameModels.JeopardySettings(List.of()).seconds()).isEqualTo(30);
        assertThat(new GameModels.JeopardySettings(List.of()).wrongPenalty()).isNull();
        card.setQuizOptions(List.of("Изменено", "Марс"));
        assertThat(db.queryForObject("SELECT answer::text FROM event_version_questions", String.class)).contains("оксид железа");
        var invalid = new GameModels.JeopardyCategory(category.id(), "Космос", "astronomy", List.of());
        var changed = new GameModels.Stage(stage.id(), stage.type(), stage.title(), null, null, null, new GameModels.JeopardySettings(List.of(invalid)));
        assertThat(save(event, new GameModels.SaveRequest("Игра", 1L, List.of(changed))).getResponse().getStatus()).isEqualTo(200);
        mvc.perform(post("/api/events/{id}/publish", event).contentType(MediaType.APPLICATION_JSON).content("{\"revision\":2}")).andExpect(status().is4xxClientError());
        assertThat(db.queryForObject("SELECT count(*) FROM event_versions", Integer.class)).isEqualTo(1);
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

    private long insertUser(String email, String username) {
        return db.queryForObject("""
            INSERT INTO users (email, username, password_hash, role, created_at)
            VALUES (?, ?, 'hash', 'USER', now()) RETURNING id
            """, Long.class, email, username);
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
