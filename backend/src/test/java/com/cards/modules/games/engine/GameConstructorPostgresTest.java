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

/**
 * PostgreSQL-тесты конструктора мероприятий: публикация настроек всех механик, ревизии, откаты, неизменяемость версий и лимиты объёма.
 */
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

    /** Проверяет сценарий: старт БД. */
    @BeforeAll
    static void startDatabase() {
        jdbcUrl = System.getenv("CARDS_GAME_TEST_JDBC_URL");
        if (jdbcUrl != null) {
            // An independently provisioned test PostgreSQL can replace Testcontainers.
            password = System.getenv("CARDS_GAME_TEST_DB_PASSWORD");
            return;
        }
      /** Проверяет сценарий: assume True. */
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

    /** Проверяет сценарий: остановка БД. */
    @AfterAll
    static void stopDatabase() {
        if (postgres != null) postgres.stop();
    }

    /** Проверяет сценарий: устанавливает вверх. */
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
      /** Проверяет сценарий: когда. */
        when(currentUser.getCurrentUserId()).thenReturn(owner);

        var tx = new TransactionInterceptor();
        tx.setTransactionManager(new JdbcTransactionManager(dataSource));
        tx.setTransactionAttributeSource(new AnnotationTransactionAttributeSource());
        var proxy = new ProxyFactory(new GameService(db, cards, access, JSON));
        proxy.addAdvice(tx);
        mvc = standaloneSetup(new GameController((GameService) proxy.getProxy(), currentUser))
            .setControllerAdvice(new GlobalExceptionHandler()).build();
    }

    /** Проверяет сценарий: удаление схема. */
    @AfterEach
    void dropSchema() {
        if (db != null) db.execute("DROP SCHEMA " + schema + " CASCADE");
    }

    /** Проверяет сценарий: публикует больше варианты чем один PostgreSQL оператор может bind. */
    @Test
    void publishesMoreOptionsThanOnePostgresStatementCanBind() throws Exception {
        var card = quizCard();
        card.setQuizOptions(java.util.stream.IntStream.range(0, 16_384).mapToObj(i -> "Вариант " + i).toList());
        card.setCorrectOption(2);
      /** Проверяет сценарий: предоставляет карточки. */
        provideCards("astronomy", List.of(card));
        UUID event = UUID.randomUUID();
      /** Проверяет сценарий: проверяет что. */
        assertThat(save(event, new GameModels.SaveRequest("Игра", 0L, List.of(stage("Викторина", "astronomy"))))
            .getResponse().getStatus()).isEqualTo(200);
      /** Проверяет сценарий: опубликованный версия. */
        publishedVersion(event, 1);
      /** Проверяет сценарий: проверяет что. */
        assertThat(db.queryForObject("SELECT count(*) FROM event_version_options", Integer.class)).isEqualTo(16_384);
      /** Проверяет сценарий: проверяет что. */
        assertThat(db.queryForObject("SELECT count(*) FROM event_version_options WHERE position=16383", Integer.class)).isEqualTo(1);
      /** Проверяет сценарий: проверяет что. */
        assertThat(db.queryForObject("SELECT position FROM event_version_options WHERE correct", Integer.class)).isEqualTo(2);
    }

    /** Проверяет сценарий: опубликованный вопросы сохраняет ответ правила и порядок. */
    @Test
    void publishedQuestionsPreserveAnswerRulesAndOrder() throws Exception {
        var first = quizCard();
        var second = quizCard();
        second.setAnswerRule("ALL");
      /** Проверяет сценарий: предоставляет карточки. */
        provideCards("astronomy", List.of(first, second));
        UUID event = UUID.randomUUID();
      /** Проверяет сценарий: проверяет что. */
        assertThat(save(event, new GameModels.SaveRequest("Тест", 0L, List.of(stage("Космос", "astronomy"))))
            .getResponse().getStatus()).isEqualTo(200);
      /** Проверяет сценарий: опубликованный версия. */
        publishedVersion(event, 1);
      /** Проверяет сценарий: проверяет что. */
        assertThat(db.queryForList("SELECT answer_rule FROM event_version_questions ORDER BY position", String.class))
            .containsExactly("ANY", "ALL");
      /** Проверяет сценарий: проверяет что. */
        assertThat(db.queryForList("""
            SELECT q.position || ':' || o.position || ':' || o.text || ':' || o.correct
            FROM event_version_questions q JOIN event_version_options o ON o.question_id=q.id
            ORDER BY q.position, o.position
            """, String.class)).containsExactly("0:0:Венера:false", "0:1:Марс:true",
                "1:0:Венера:false", "1:1:Марс:true");
    }

    /** Проверяет сценарий: сохраняет порядок и владелец область между повтор и обновление. */
    @Test
    void preservesOrderAndOwnerScopeAcrossRetryAndUpdate() throws Exception {
        UUID id = UUID.randomUUID();
        var first = stage("История", "history-quiz");
        var second = stage("Космос", null);
        var initial = new GameModels.SaveRequest("Первая игра", 0L, List.of(first, second));

      /** Проверяет сценарий: проверяет что. */
        assertThat(save(id, initial).getResponse().getStatus()).isEqualTo(200);
      /** Проверяет сценарий: проверяет что. */
        assertThat(save(id, initial).getResponse().getStatus()).isEqualTo(200);
        mvc.perform(get("/api/events")).andExpect(status().isOk())
            .andExpect(jsonPath("$.length()").value(1));

        var update = new GameModels.SaveRequest("Финал", 1L, List.of(second, first));
      /** Проверяет сценарий: проверяет что. */
        assertThat(save(id, update).getResponse().getStatus()).isEqualTo(200);
      /** Проверяет сценарий: проверяет что. */
        assertThat(save(id, new GameModels.SaveRequest("Устаревшее название", 1L, List.of())).getResponse().getStatus())
            .isEqualTo(409);
        mvc.perform(get("/api/events/{id}", id)).andExpect(status().isOk())
            .andExpect(jsonPath("$.revision").value(2))
            .andExpect(jsonPath("$.stages[0].id").value(second.id().toString()));

      /** Проверяет сценарий: когда. */
        when(currentUser.getCurrentUserId()).thenReturn(other);
        mvc.perform(get("/api/events/{id}", id)).andExpect(status().isNotFound());
        mvc.perform(post("/api/events/{id}/publish", id).contentType(MediaType.APPLICATION_JSON)
            .content("{\"revision\":2}")).andExpect(status().isNotFound());
        mvc.perform(get("/api/events")).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
    }

    /** Проверяет сценарий: параллельный правки в один ревизия принимает только один. */
    @Test
    void concurrentEditsToOneRevisionAcceptOnlyOne() throws Exception {
        UUID id = UUID.randomUUID();
      /** Проверяет сценарий: save. */
        save(id, new GameModels.SaveRequest("Исходный заголовок", 0L, List.of()));
        var barrier = new CyclicBarrier(2);

      /** Проверяет сценарий: try. */
        try (var executor = Executors.newFixedThreadPool(2)) {
            var first = executor.submit(() -> {
                barrier.await(10, TimeUnit.SECONDS);
                /** Проверяет сценарий: save. */
                return save(id, new GameModels.SaveRequest("Правка автора", 1L, List.of())).getResponse().getStatus();
            });
            var second = executor.submit(() -> {
                barrier.await(10, TimeUnit.SECONDS);
                /** Проверяет сценарий: save. */
                return save(id, new GameModels.SaveRequest("Правка в другой вкладке", 1L, List.of())).getResponse().getStatus();
            });
          /** Проверяет сценарий: проверяет что. */
            assertThat(List.of(first.get(15, TimeUnit.SECONDS), second.get(15, TimeUnit.SECONDS)))
                .containsExactlyInAnyOrder(200, 409);
        }
    }

    /** Проверяет сценарий: рынок и настройки сохраняет и являются скопирован в один неизменяемый версия. */
    @Test
    void marketAndSettingsPersistAndAreCopiedIntoAnImmutableVersion() throws Exception {
        UUID id = UUID.randomUUID();
        UUID imageId = UUID.randomUUID();
        var market = new GameModels.MarketSettings("Утонет ли Губка Боб?", "Да", "Нет", 60, 10, 500, true, true, "RETURN", 0, "PENALTY", 50, imageId, 1);
        var stage = new GameModels.Stage(UUID.randomUUID(), "MARKET", "Прогноз", null, null, market);
        var request = new GameModels.SaveRequest("Игра", 0L, List.of(stage), 800);
      /** Проверяет сценарий: проверяет что. */
        assertThat(save(id, request).getResponse().getStatus()).isEqualTo(200);
      /** Проверяет сценарий: проверяет что. */
        assertThat(save(id, request).getResponse().getStatus()).isEqualTo(200);
        mvc.perform(get("/api/events/{id}", id)).andExpect(status().isOk())
            .andExpect(jsonPath("$.initialBalance").value(800))
            .andExpect(jsonPath("$.stages[0].market.question").value("Утонет ли Губка Боб?"))
            .andExpect(jsonPath("$.stages[0].market.noBets").value("PENALTY"))
            .andExpect(jsonPath("$.stages[0].market.presetOutcome").value(1));
        mvc.perform(post("/api/events/{id}/publish", id).contentType(MediaType.APPLICATION_JSON)
            .content("{\"revision\":1}")).andExpect(status().isOk());
      /** Проверяет сценарий: проверяет что. */
        assertThat(db.queryForObject("SELECT question FROM event_version_market_settings", String.class)).isEqualTo("Утонет ли Губка Боб?");
      /** Проверяет сценарий: проверяет что. */
        assertThat(db.queryForObject("SELECT image_id FROM event_version_market_settings", UUID.class)).isEqualTo(imageId);
      /** Проверяет сценарий: проверяет что. */
        assertThat(db.queryForObject("SELECT preset_outcome FROM event_version_market_settings", Integer.class)).isEqualTo(1);
      /** Проверяет сценарий: проверяет что. */
        assertThat(db.queryForObject("SELECT initial_balance FROM event_version_game_settings", Integer.class)).isEqualTo(800);
    }

    /** Проверяет сценарий: старый клиент делает не стирает викторина настройки или начальный баланс. */
    @Test
    void oldClientDoesNotEraseQuizSettingsOrInitialBalance() throws Exception {
        UUID id = UUID.randomUUID();
        UUID stageId = UUID.randomUUID();
        var stage = new GameModels.Stage(stageId, "QUIZ", "Викторина", "history-quiz",
            new GameModels.QuizSettings(45, 500, 200, 30), null);
      /** Проверяет сценарий: проверяет что. */
        assertThat(save(id, new GameModels.SaveRequest("Игра", 0L, List.of(stage), 800)).getResponse().getStatus()).isEqualTo(200);
        var legacy = new GameModels.Stage(stageId, "QUIZ", "Викторина", "history-quiz");
      /** Проверяет сценарий: проверяет что. */
        assertThat(save(id, new GameModels.SaveRequest("Новое название", 1L, List.of(legacy))).getResponse().getStatus()).isEqualTo(200);
        mvc.perform(get("/api/events/{id}", id)).andExpect(status().isOk())
            .andExpect(jsonPath("$.initialBalance").value(800))
            .andExpect(jsonPath("$.stages[0].quiz.seconds").value(45))
            .andExpect(jsonPath("$.stages[0].quiz.speedBonus").value(200));
    }

    /** Проверяет сценарий: переход настройки сохраняет и старый клиенты делает не стирает их. */
    @Test
    void transitionSettingsPersistAndOldClientsDoNotEraseThem() throws Exception {
        UUID id = UUID.randomUUID();
        var transition = new GameModels.TransitionSettings(false, 23);
        var request = new GameModels.SaveRequest("Игра", 0L, List.of(), 0, transition);
      /** Проверяет сценарий: проверяет что. */
        assertThat(save(id, request).getResponse().getStatus()).isEqualTo(200);
      /** Проверяет сценарий: проверяет что. */
        assertThat(save(id, request).getResponse().getStatus()).isEqualTo(200);
      /** Проверяет сценарий: проверяет что. */
        assertThat(save(id, new GameModels.SaveRequest("Название", 1L, List.of())).getResponse().getStatus()).isEqualTo(200);
        mvc.perform(get("/api/events/{id}", id)).andExpect(status().isOk())
            .andExpect(jsonPath("$.transition.enabled").value(false)).andExpect(jsonPath("$.transition.delay").value(23));
    }

    /** Проверяет сценарий: динамический баланс настройки сохраняет и опубликованный версия делает не изменение. */
    @Test
    void dynamicBalanceSettingsPersistAndPublishedVersionDoesNotChange() throws Exception {
      /** Проверяет сценарий: предоставляет карточки. */
        provideCards("astronomy", List.of(quizCard()));
        UUID event = UUID.randomUUID();
        var missingThreshold = new GameModels.DynamicBalance(true, List.of(15, 10, 5), List.of(50, 25, 15), true, null, 2);
      /** Проверяет сценарий: проверяет что. */
        assertThat(save(UUID.randomUUID(), new GameModels.SaveRequest("Ошибка", 0L, List.of(), 0, null, missingThreshold)).getResponse().getStatus()).isBetween(400, 499);
        var dynamic = new GameModels.DynamicBalance(true, List.of(15, 10, 5), List.of(50, 25, 15), true, 80L, 2);
        var stages = List.of(stage("Астрономия", "astronomy"));
      /** Проверяет сценарий: проверяет что. */
        assertThat(save(event, new GameModels.SaveRequest("Игра", 0L, stages, 0, null, dynamic)).getResponse().getStatus()).isEqualTo(200);
        mvc.perform(get("/api/events/{id}", event)).andExpect(status().isOk())
            .andExpect(jsonPath("$.dynamicBalance.enabled").value(true)).andExpect(jsonPath("$.dynamicBalance.leadThresholdPercent").value(80))
            .andExpect(jsonPath("$.dynamicBalance.leaderPenalties[0]").value(15));
      /** Проверяет сценарий: опубликованный версия. */
        publishedVersion(event, 1);
      /** Проверяет сценарий: проверяет что. */
        assertThat(db.queryForObject("SELECT lead_threshold_percent FROM event_version_dynamic_balance", Long.class)).isEqualTo(80);
      /** Проверяет сценарий: проверяет что. */
        assertThat(db.queryForObject("SELECT trailing_bonus FROM event_version_rank_modifiers WHERE position=1", Integer.class)).isEqualTo(50);
      /** Проверяет сценарий: проверяет что. */
        assertThat(db.queryForList("SELECT leader_penalty FROM event_version_rank_modifiers ORDER BY position", Integer.class)).containsExactly(15, 10, 5);
      /** Проверяет сценарий: проверяет что. */
        assertThat(db.queryForList("SELECT trailing_bonus FROM event_version_rank_modifiers ORDER BY position", Integer.class)).containsExactly(50, 25, 15);
        // An older client omitting dynamicBalance must preserve existing settings.
      /** Проверяет сценарий: проверяет что. */
        assertThat(save(event, new GameModels.SaveRequest("Игра", 1L, stages)).getResponse().getStatus()).isEqualTo(200);
        mvc.perform(get("/api/events/{id}", event)).andExpect(jsonPath("$.dynamicBalance.enabled").value(true));
        var changed = new GameModels.DynamicBalance(false, List.of(1,2,3), List.of(4,5,6), false, 1L, 1);
      /** Проверяет сценарий: проверяет что. */
        assertThat(save(event, new GameModels.SaveRequest("Игра", 2L, stages, null, null, changed)).getResponse().getStatus()).isEqualTo(200);
      /** Проверяет сценарий: проверяет что. */
        assertThat(db.queryForObject("SELECT lead_threshold_percent FROM event_version_dynamic_balance", Long.class)).isEqualTo(80);
      /** Проверяет сценарий: проверяет что. */
        assertThat(db.queryForObject("SELECT enabled FROM event_version_dynamic_balance", Boolean.class)).isTrue();
    }

    /** Проверяет сценарий: «Своя игра» публикует смешанный карточки в один категория. */
    @Test
    void jeopardyPublishesMixedCardsInOneCategory() throws Exception {
        var oral = quizCard(); oral.setId("oral"); oral.setQuizOptions(null); oral.setCorrectOption(null);
        var choice = quizCard(); choice.setId("choice");
      /** Проверяет сценарий: предоставляет карточки. */
        provideCards("mixed", List.of(oral, choice));
        UUID event = UUID.randomUUID();
        var category = new GameModels.JeopardyCategory(UUID.randomUUID(), "Вопросы", "mixed", List.of(new GameModels.JeopardyPrice("oral", 100), new GameModels.JeopardyPrice("choice", 200)));
        var stage = new GameModels.Stage(UUID.randomUUID(), "JEOPARDY", "Своя игра", null, null, null, new GameModels.JeopardySettings(List.of(category), 30, null, "CHOICE", 100));
      /** Проверяет сценарий: проверяет что. */
        assertThat(save(event, new GameModels.SaveRequest("Игра", 0L, List.of(stage))).getResponse().getStatus()).isEqualTo(200);
      /** Проверяет сценарий: опубликованный версия. */
        publishedVersion(event, 1);
      /** Проверяет сценарий: проверяет что. */
        assertThat(db.queryForObject("SELECT count(*) FROM event_version_questions", Integer.class)).isEqualTo(2);
      /** Проверяет сценарий: проверяет что. */
        assertThat(db.queryForObject("SELECT count(DISTINCT question_id) FROM event_version_options", Integer.class)).isZero();
    }

    /** Проверяет сценарий: «Своя игра» этап публикует текущий коллекция категории. */
    @Test
    void jeopardyStagePublishesCurrentCollectionCategories() throws Exception {
        var first = quizCard(); first.setId("first"); first.setPoints(300);
        var second = quizCard(); second.setId("second"); second.setPoints(500);
        String categoryA = UUID.randomUUID().toString(); String categoryB = UUID.randomUUID().toString();
        first.setCategoryId(categoryA); second.setCategoryId(categoryB);
      /** Проверяет сценарий: предоставляет карточки. */
        provideCards("my-deck", List.of(first, second));
        access.getDeckForRead("my-deck", owner).setType(DeckType.JEOPARDY);
      /** Проверяет сценарий: когда. */
        when(cards.categories("my-deck", owner)).thenReturn(List.of(new com.cards.modules.content.deck.DeckCategory(categoryB, "my-deck", "Вторая", 0), new com.cards.modules.content.deck.DeckCategory(categoryA, "my-deck", "Первая", 1)));
        UUID event = UUID.randomUUID();
        var stage = new GameModels.Stage(UUID.randomUUID(), "JEOPARDY", "Своя игра", "my-deck", null, null, new GameModels.JeopardySettings(List.of()));
      /** Проверяет сценарий: проверяет что. */
        assertThat(save(event, new GameModels.SaveRequest("Игра", 0L, List.of(stage))).getResponse().getStatus()).isEqualTo(200);
      /** Проверяет сценарий: опубликованный версия. */
        publishedVersion(event, 1);
      /** Проверяет сценарий: проверяет что. */
        assertThat(db.queryForList("SELECT title FROM event_version_jeopardy_categories ORDER BY position", String.class)).containsExactly("Вторая", "Первая");
      /** Проверяет сценарий: проверяет что. */
        assertThat(db.queryForList("SELECT points FROM event_version_jeopardy_questions ORDER BY points", Integer.class)).containsExactly(300, 500);
    }

    /** Проверяет сценарий: рулетка настройки раунд поездка и повтор без потеря веса. */
    @Test
    void rouletteSettingsRoundTripAndRetryWithoutLosingWeights() throws Exception {
        var weights = new java.util.ArrayList<>(java.util.Collections.nCopies(37, 1)); weights.set(0, 0); weights.set(7, 8);
        var settings = new GameModels.RouletteSettings(45, 10, 500, weights, java.util.stream.Stream.of("36", "1.50", "2", "2", "2").map(java.math.BigDecimal::new).toList());
        var stage = new GameModels.Stage(UUID.randomUUID(), "ROULETTE", "Рулетка", null, null, null, null, null, settings);
        UUID event = UUID.randomUUID(); var request = new GameModels.SaveRequest("Игра", 0L, List.of(stage));
      /** Проверяет сценарий: проверяет что. */
        assertThat(save(event, request).getResponse().getStatus()).isEqualTo(200);
      /** Проверяет сценарий: проверяет что. */
        assertThat(save(event, request).getResponse().getStatus()).isEqualTo(200);
      /** Проверяет сценарий: проверяет что. */
        assertThat(db.queryForList("SELECT weight FROM event_draft_roulette_sectors ORDER BY number", Integer.class))
            .containsExactlyElementsOf(weights);
      /** Проверяет сценарий: проверяет что. */
        assertThat(db.queryForList("SELECT kind || ':' || multiplier::text FROM event_draft_roulette_multipliers ORDER BY kind", String.class))
            .containsExactly("BLACK:2.00", "EVEN:2.00", "NUMBER:36.00", "ODD:2.00", "RED:1.50");
        mvc.perform(get("/api/events/{id}", event)).andExpect(status().isOk()).andExpect(jsonPath("$.stages[0].roulette.weights[7]").value(8)).andExpect(jsonPath("$.stages[0].roulette.multipliers[1]").value(1.5));
      /** Проверяет сценарий: опубликованный версия. */
        publishedVersion(event, 1);
      /** Проверяет сценарий: проверяет что. */
        assertThat(db.queryForObject("SELECT weight FROM event_version_roulette_sectors WHERE number=7", Integer.class)).isEqualTo(8);
      /** Проверяет сценарий: проверяет что. */
        assertThat(db.queryForList("SELECT weight FROM event_version_roulette_sectors ORDER BY number", Integer.class))
            .containsExactlyElementsOf(weights);
      /** Проверяет сценарий: проверяет что. */
        assertThat(db.queryForList("SELECT kind || ':' || multiplier::text FROM event_version_roulette_multipliers ORDER BY kind", String.class))
            .containsExactly("BLACK:2.00", "EVEN:2.00", "NUMBER:36.00", "ODD:2.00", "RED:1.50");
    }

    /** Проверяет сценарий: публикует все 100 аукцион лоты в порядок. */
    @Test
    void publishesAllHundredAuctionLotsInOrder() throws Exception {
        var lots = java.util.stream.IntStream.range(0, 100)
            .mapToObj(i -> new GameModels.AuctionLot(UUID.randomUUID(), "Лот " + i, "Описание", "Награда", i))
            .toList();
        var auction = new GameModels.AuctionSettings(30, 1, 0, lots);
        var stage = new GameModels.Stage(UUID.randomUUID(), "AUCTION", "Аукцион", null, null, null, null, auction);
        UUID event = UUID.randomUUID();
      /** Проверяет сценарий: проверяет что. */
        assertThat(save(event, new GameModels.SaveRequest("Игра", 0L, List.of(stage))).getResponse().getStatus()).isEqualTo(200);
      /** Проверяет сценарий: опубликованный версия. */
        publishedVersion(event, 1);
        var expected = java.util.stream.IntStream.range(0, 100).mapToObj(i -> "Лот " + i).toList();
      /** Проверяет сценарий: проверяет что. */
        assertThat(db.queryForList("SELECT title FROM event_draft_auction_lots ORDER BY position", String.class)).containsExactlyElementsOf(expected);
      /** Проверяет сценарий: проверяет что. */
        assertThat(db.queryForList("SELECT title FROM event_version_auction_lots ORDER BY position", String.class)).containsExactlyElementsOf(expected);
      /** Проверяет сценарий: проверяет что. */
        assertThat(db.queryForList("SELECT id FROM event_draft_auction_lots ORDER BY position", UUID.class))
            .containsExactlyElementsOf(lots.stream().map(GameModels.AuctionLot::id).toList());
      /** Проверяет сценарий: проверяет что. */
        assertThat(db.queryForObject("SELECT count(*) FROM event_version_auction_lots v JOIN event_draft_auction_lots d ON d.id=v.id", Integer.class)).isZero();
    }

    /** Проверяет сценарий: публикует все 50 кейс секторы в порядок. */
    @Test
    void publishesAllFiftyCaseSectorsInOrder() throws Exception {
        var sectors = java.util.stream.IntStream.range(0, 50)
            .mapToObj(i -> new GameModels.CaseSector(UUID.randomUUID(), "Сектор " + i, 1, "POINTS", (long) i, null, null))
            .toList();
        var stage = new GameModels.Stage(UUID.randomUUID(), "CASE", "Кейс", null, null, null, null, null, null, new GameModels.CaseSettings("AUTO", sectors));
        UUID event = UUID.randomUUID();
      /** Проверяет сценарий: проверяет что. */
        assertThat(save(event, new GameModels.SaveRequest("Игра", 0L, List.of(stage))).getResponse().getStatus()).isEqualTo(200);
      /** Проверяет сценарий: опубликованный версия. */
        publishedVersion(event, 1);
        var expected = java.util.stream.IntStream.range(0, 50).mapToObj(i -> "Сектор " + i).toList();
      /** Проверяет сценарий: проверяет что. */
        assertThat(db.queryForList("SELECT title FROM event_draft_case_sectors ORDER BY position", String.class)).containsExactlyElementsOf(expected);
      /** Проверяет сценарий: проверяет что. */
        assertThat(db.queryForList("SELECT title FROM event_version_case_sectors ORDER BY position", String.class)).containsExactlyElementsOf(expected);
      /** Проверяет сценарий: проверяет что. */
        assertThat(db.queryForObject("SELECT count(*) FROM event_version_case_sectors v JOIN event_draft_case_sectors d ON d.id=v.id", Integer.class)).isZero();
    }

    /** Проверяет сценарий: кейс настройки раунд поездка копия в сессии и отклоняет ноль вес. */
    @Test
    void caseSettingsRoundTripCopyIntoSessionsAndRejectZeroWeight() throws Exception {
        var sectors = List.of(
            new GameModels.CaseSector(UUID.randomUUID(), "Плюс", 30, "POINTS", 500L, null, null),
            new GameModels.CaseSector(UUID.randomUUID(), "Процент", 20, "PERCENT", null, -20, 30));
        var stage = new GameModels.Stage(UUID.randomUUID(), "CASE", "Кейс", null, null, null, null, null, null, new GameModels.CaseSettings("HOST", sectors));
        UUID event = UUID.randomUUID(); var request = new GameModels.SaveRequest("Игра", 0L, List.of(stage));
      /** Проверяет сценарий: проверяет что. */
        assertThat(save(event, request).getResponse().getStatus()).isEqualTo(200);
      /** Проверяет сценарий: проверяет что. */
        assertThat(save(event, request).getResponse().getStatus()).isEqualTo(200);
      /** Проверяет сценарий: проверяет что. */
        assertThat(db.queryForList("SELECT id FROM event_draft_case_sectors ORDER BY position", UUID.class))
            .containsExactly(sectors.get(0).id(), sectors.get(1).id());
        mvc.perform(get("/api/events/{id}", event)).andExpect(status().isOk())
            .andExpect(jsonPath("$.stages[0].caseSettings.launchMode").value("HOST"))
            .andExpect(jsonPath("$.stages[0].caseSettings.sectors[0].title").value("Плюс"))
            .andExpect(jsonPath("$.stages[0].caseSettings.sectors[0].amount").value(500))
            .andExpect(jsonPath("$.stages[0].caseSettings.sectors[1].minPercent").value(-20))
            .andExpect(jsonPath("$.stages[0].caseSettings.sectors[1].maxPercent").value(30));
      /** Проверяет сценарий: опубликованный версия. */
        publishedVersion(event, 1);
      /** Проверяет сценарий: проверяет что. */
        assertThat(db.queryForObject("SELECT launch_mode FROM event_version_case_settings", String.class)).isEqualTo("HOST");
      /** Проверяет сценарий: проверяет что. */
        assertThat(db.queryForList("SELECT kind FROM event_version_case_sectors ORDER BY position", String.class)).containsExactly("POINTS", "PERCENT");
      /** Проверяет сценарий: проверяет что. */
        assertThat(db.queryForList("SELECT weight FROM event_version_case_sectors ORDER BY position", Integer.class)).containsExactly(30, 20);
        var zero = new GameModels.CaseSettings("AUTO", List.of(new GameModels.CaseSector(UUID.randomUUID(), "Пусто", 0, "POINTS", 10L, null, null)));
        var badStage = new GameModels.Stage(UUID.randomUUID(), "CASE", "Кейс", null, null, null, null, null, null, zero);
      /** Проверяет сценарий: проверяет что. */
        assertThat(save(UUID.randomUUID(), new GameModels.SaveRequest("Ошибка", 0L, List.of(badStage))).getResponse().getStatus()).isBetween(400, 499);
    }

    /** Проверяет сценарий: «Своя игра» коллекция публикует открывает ответ без викторина варианты. */
    @Test
    void jeopardyCollectionPublishesOpenAnswerWithoutQuizOptions() throws Exception {
        var card = quizCard();
        card.setId("card-a");
        card.setQuizOptions(null);
        card.setCorrectOption(null);
      /** Проверяет сценарий: предоставляет карточки. */
        provideCards("open-deck", List.of(card));
        var deck = access.getDeckForRead("open-deck", owner);
        deck.setType(DeckType.JEOPARDY);
        UUID event = UUID.randomUUID();
        var category = new GameModels.JeopardyCategory(UUID.randomUUID(), "Космос", "open-deck", List.of(new GameModels.JeopardyPrice("card-a", 500)));
        var stage = new GameModels.Stage(UUID.randomUUID(), "JEOPARDY", "Своя игра", null, null, null, new GameModels.JeopardySettings(List.of(category)));
      /** Проверяет сценарий: проверяет что. */
        assertThat(save(event, new GameModels.SaveRequest("Игра", 0L, List.of(stage))).getResponse().getStatus()).isEqualTo(200);
      /** Проверяет сценарий: опубликованный версия. */
        publishedVersion(event, 1);
      /** Проверяет сценарий: проверяет что. */
        assertThat(db.queryForObject("SELECT answer::text FROM event_version_questions", String.class)).contains("оксид железа");
      /** Проверяет сценарий: проверяет что. */
        assertThat(db.queryForObject("SELECT count(*) FROM event_version_options", Integer.class)).isZero();
    }

    /** Проверяет сценарий: «Своя игра» конструктор копирует категории и прокручивает назад некорректный публикация. */
    @Test
    void jeopardyConstructorCopiesCategoriesAndRollsBackInvalidPublication() throws Exception {
        var card = quizCard(); card.setId("card-a");
      /** Проверяет сценарий: предоставляет карточки. */
        provideCards("astronomy", List.of(card));
        UUID event = UUID.randomUUID();
        var category = new GameModels.JeopardyCategory(UUID.randomUUID(), "Космос", "astronomy", List.of(new GameModels.JeopardyPrice("card-a", 500)));
        var stage = new GameModels.Stage(UUID.randomUUID(), "JEOPARDY", "Своя игра", null, null, null, new GameModels.JeopardySettings(List.of(category), 45, 0));
        var request = new GameModels.SaveRequest("Игра", 0L, List.of(stage));
      /** Проверяет сценарий: проверяет что. */
        assertThat(save(event, request).getResponse().getStatus()).isEqualTo(200);
      /** Проверяет сценарий: проверяет что. */
        assertThat(save(event, request).getResponse().getStatus()).isEqualTo(200);
        var duplicate = new GameModels.JeopardyCategory(category.id(), category.title(), category.deckId(), List.of(category.prices().getFirst(), category.prices().getFirst()));
        var invalidStage = new GameModels.Stage(stage.id(), stage.type(), stage.title(), null, null, null, new GameModels.JeopardySettings(List.of(duplicate)));
      /** Проверяет сценарий: проверяет что. */
        assertThat(save(UUID.randomUUID(), new GameModels.SaveRequest("Ошибка", 0L, List.of(invalidStage))).getResponse().getStatus()).isBetween(400, 499);
        var duplicateStage = new GameModels.Stage(stage.id(), stage.type(), stage.title(), null, null, null, new GameModels.JeopardySettings(List.of(category, category)));
      /** Проверяет сценарий: проверяет что. */
        assertThat(save(UUID.randomUUID(), new GameModels.SaveRequest("Ошибка", 0L, List.of(duplicateStage))).getResponse().getStatus()).isBetween(400, 499);
        mvc.perform(get("/api/events/{id}", event)).andExpect(status().isOk()).andExpect(jsonPath("$.stages[0].jeopardy.categories[0].prices[0].points").value(500))
            .andExpect(jsonPath("$.stages[0].jeopardy.seconds").value(45)).andExpect(jsonPath("$.stages[0].jeopardy.wrongPenalty").value(0));
      /** Проверяет сценарий: опубликованный версия. */
        publishedVersion(event, 1);
      /** Проверяет сценарий: проверяет что. */
        assertThat(db.queryForObject("SELECT points FROM event_version_jeopardy_questions", Integer.class)).isEqualTo(500);
      /** Проверяет сценарий: проверяет что. */
        assertThat(db.queryForObject("SELECT seconds FROM event_version_stages WHERE type='JEOPARDY'", Integer.class)).isEqualTo(45);
      /** Проверяет сценарий: проверяет что. */
        assertThat(db.queryForObject("SELECT wrong_penalty FROM event_version_jeopardy_settings", Integer.class)).isZero();
      /** Проверяет сценарий: проверяет что. */
        assertThat(new GameModels.JeopardySettings(List.of()).seconds()).isEqualTo(30);
      /** Проверяет сценарий: проверяет что. */
        assertThat(new GameModels.JeopardySettings(List.of()).wrongPenalty()).isNull();
        card.setQuizOptions(List.of("Изменено", "Марс"));
      /** Проверяет сценарий: проверяет что. */
        assertThat(db.queryForObject("SELECT answer::text FROM event_version_questions", String.class)).contains("оксид железа");
        var invalid = new GameModels.JeopardyCategory(category.id(), "Космос", "astronomy", List.of());
        var changed = new GameModels.Stage(stage.id(), stage.type(), stage.title(), null, null, null, new GameModels.JeopardySettings(List.of(invalid)));
      /** Проверяет сценарий: проверяет что. */
        assertThat(save(event, new GameModels.SaveRequest("Игра", 1L, List.of(changed))).getResponse().getStatus()).isEqualTo(200);
        mvc.perform(post("/api/events/{id}/publish", event).contentType(MediaType.APPLICATION_JSON).content("{\"revision\":2}")).andExpect(status().is4xxClientError());
      /** Проверяет сценарий: проверяет что. */
        assertThat(db.queryForObject("SELECT count(*) FROM event_versions", Integer.class)).isEqualTo(1);
    }

    /** Проверяет сценарий: публикует независимый вопрос и защищает ответ. */
    @Test
    void publishesIndependentQuestionAndProtectsTheAnswer() throws Exception {
        var card = quizCard();
        UUID imageId = UUID.randomUUID();
        card.setImageId(imageId.toString());
        card.setDeckId("0123456789abcdef01234567");
      /** Проверяет сценарий: предоставляет карточки. */
        provideCards("astronomy", List.of(card));
        UUID id = UUID.randomUUID();
        var stage = stage("Астрономия", "astronomy");
      /** Проверяет сценарий: save. */
        save(id, new GameModels.SaveRequest("Наука", 0L, List.of(stage)));

        String version = publishedVersion(id, 1);
      /** Проверяет сценарий: проверяет что. */
        assertThat(publishedVersion(id, 1)).isEqualTo(version);
      /** Проверяет сценарий: проверяет что. */
        assertThat(db.queryForObject("SELECT question::text FROM event_version_questions", String.class))
            .contains("Какую планету называют красной?").doesNotContain("Объяснение про оксид железа");
      /** Проверяет сценарий: проверяет что. */
        assertThat(db.queryForObject("SELECT answer::text FROM event_version_questions", String.class))
            .contains("Объяснение про оксид железа");
      /** Проверяет сценарий: проверяет что. */
        assertThat(db.queryForObject("SELECT image_id FROM event_version_questions", UUID.class)).isEqualTo(imageId);
      /** Проверяет сценарий: проверяет что. */
        assertThat(db.queryForObject("SELECT source_deck_id FROM event_version_questions", String.class)).isEqualTo(card.getDeckId());
      /** Проверяет сценарий: проверяет что. */
        assertThat(db.queryForList("SELECT text FROM event_version_options ORDER BY position", String.class))
            .containsExactly("Венера", "Марс");
      /** Проверяет сценарий: проверяет что. */
        assertThat(db.queryForObject("SELECT text FROM event_version_options WHERE correct", String.class)).isEqualTo("Марс");

        card.setQuizOptions(List.of("Венера", "Юпитер"));
      /** Проверяет сценарий: когда. */
        when(cards.list("astronomy", owner)).thenReturn(List.of());
      /** Проверяет сценарий: save. */
        save(id, new GameModels.SaveRequest("Новая версия игры", 1L, List.of()));
        mvc.perform(get("/api/events/{id}", id)).andExpect(status().isOk())
            .andExpect(jsonPath("$.publishedVersionId").value(version))
            .andExpect(jsonPath("$.publishedRevision").value(1));
      /** Проверяет сценарий: проверяет что. */
        assertThat(db.queryForObject("SELECT text FROM event_version_options WHERE correct", String.class)).isEqualTo("Марс");
    }

    /** Проверяет сценарий: прокручивает назад один некорректный публикация и удаляет только владельцы данные. */
    @Test
    void rollsBackAnInvalidPublicationAndDeletesOnlyTheOwnersData() throws Exception {
      /** Проверяет сценарий: предоставляет карточки. */
        provideCards("valid", List.of(quizCard()));
      /** Проверяет сценарий: когда. */
        when(access.getDeckForRead("missing", owner)).thenThrow(new NotFoundException("Колода не найдена"));
        UUID id = UUID.randomUUID();
      /** Проверяет сценарий: save. */
        save(id, new GameModels.SaveRequest("Наука", 0L, List.of(stage("Астрономия", "valid"), stage("История", "missing"))));

        mvc.perform(post("/api/events/{id}/publish", id).contentType(MediaType.APPLICATION_JSON)
            .content("{\"revision\":1}")).andExpect(status().isConflict())
            .andExpect(jsonPath("$.message").isString());
      /** Проверяет сценарий: проверяет что. */
        assertThat(db.queryForObject("SELECT count(*) FROM event_versions", Long.class)).isZero();

      /** Проверяет сценарий: save. */
        save(id, new GameModels.SaveRequest("Наука", 1L, List.of(stage("Астрономия", "valid"))));
      /** Проверяет сценарий: опубликованный версия. */
        publishedVersion(id, 2);
      /** Проверяет сценарий: когда. */
        when(currentUser.getCurrentUserId()).thenReturn(other);
        var another = UUID.randomUUID();
      /** Проверяет сценарий: save. */
        save(another, new GameModels.SaveRequest("Чужая игра", 0L, List.of()));
        db.update("DELETE FROM users WHERE id=?", owner);
      /** Проверяет сценарий: проверяет что. */
        assertThat(db.queryForObject("SELECT count(*) FROM event_versions", Long.class)).isZero();
        mvc.perform(get("/api/events/{id}", another)).andExpect(status().isOk());
    }

    /** Проверяет сценарий: требует legacy вопрос и ответ в быть раздельный до публикация. */
    @Test
    void requiresLegacyQuestionAndAnswerToBeSeparateBeforePublication() throws Exception {
        var card = quizCard();
        card.setFront(textSide("Столица?→Москва"));
      /** Проверяет сценарий: предоставляет карточки. */
        provideCards("geography", List.of(card));
        UUID id = UUID.randomUUID();
      /** Проверяет сценарий: save. */
        save(id, new GameModels.SaveRequest("География", 0L, List.of(stage("Города", "geography"))));
        mvc.perform(post("/api/events/{id}/publish", id).contentType(MediaType.APPLICATION_JSON)
            .content("{\"revision\":1}")).andExpect(status().isConflict());
      /** Проверяет сценарий: проверяет что. */
        assertThat(db.queryForObject("SELECT count(*) FROM event_version_questions", Long.class)).isZero();

        card.setFront(textSide("Как читать запись А→Б?"));
        card.setBack(textSide("Стрелка задаёт направление"));
      /** Проверяет сценарий: опубликованный версия. */
        publishedVersion(id, 1);
      /** Проверяет сценарий: проверяет что. */
        assertThat(db.queryForObject("SELECT question::text FROM event_version_questions", String.class))
            .contains("А→Б").doesNotContain("Стрелка задаёт направление");
    }

    /** Проверяет сценарий: save. */
    private MvcResult save(UUID id, GameModels.SaveRequest body) throws Exception {
        return mvc.perform(put("/api/events/{id}", id).contentType(MediaType.APPLICATION_JSON)
            .content(JSON.writeValueAsString(body))).andReturn();
    }

    /** Проверяет сценарий: опубликованный версия. */
    private String publishedVersion(UUID id, int revision) throws Exception {
        var response = mvc.perform(post("/api/events/{id}/publish", id).contentType(MediaType.APPLICATION_JSON)
            .content(JSON.writeValueAsString(new GameModels.PublishRequest(revision))))
            .andExpect(status().isOk()).andReturn().getResponse();
        return JSON.readTree(response.getContentAsString()).path("publishedVersionId").asString();
    }

    /** Проверяет сценарий: insert User. */
    private long insertUser(String email, String username) {
        return db.queryForObject("""
            /** Проверяет сценарий: users. */
            INSERT INTO users (email, username, password_hash, role, created_at)
          /** Проверяет сценарий: значения. */
            VALUES (?, ?, 'hash', 'USER', now()) RETURNING id
            """, Long.class, email, username);
    }

    /** Проверяет сценарий: предоставляет карточки. */
    private void provideCards(String deckId, List<Card> contents) {
        var deck = new Deck();
        deck.setTitle("Солнечная система");
        deck.setType(DeckType.QUIZ);
      /** Проверяет сценарий: когда. */
        when(access.getDeckForRead(deckId, owner)).thenReturn(deck);
      /** Проверяет сценарий: когда. */
        when(cards.list(deckId, owner)).thenReturn(contents);
    }

    /** Проверяет сценарий: этап. */
    private GameModels.Stage stage(String title, String deckId) {
        return new GameModels.Stage(UUID.randomUUID(), "QUIZ", title, deckId);
    }

    /** Проверяет сценарий: викторина карточка. */
    private Card quizCard() {
        var card = new Card();
        var block = new ContentBlock();
        block.setType("richText");
        block.setData(Map.of("doc", Map.of("type", "doc", "content", List.of(
          /** Проверяет сценарий: paragraph. */
            paragraph("Какую планету называют красной?"), Map.of("type", "horizontalRule"),
          /** Проверяет сценарий: paragraph. */
            paragraph("Объяснение про оксид железа")))));
        var front = new CardSide();
        front.setBlocks(List.of(block));
        card.setFront(front);
        card.setQuizOptions(List.of("Венера", "", "Марс"));
        card.setCorrectOption(2);
        return card;
    }

    /** Проверяет сценарий: paragraph. */
    private Map<String, Object> paragraph(String text) {
        return Map.of("type", "paragraph", "content", List.of(Map.of("type", "text", "text", text)));
    }

    /** Проверяет сценарий: text Side. */
    private CardSide textSide(String text) {
        var block = new ContentBlock();
        block.setType("text");
        block.setContent(text);
        var side = new CardSide();
        side.setBlocks(List.of(block));
        return side;
    }
}
