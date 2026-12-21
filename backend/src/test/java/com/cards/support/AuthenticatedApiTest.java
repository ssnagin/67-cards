package com.cards.support;

import com.cards.App;
import com.cards.modules.accounts.auth.JwtService;
import com.cards.modules.accounts.persistence.Role;
import com.cards.modules.accounts.persistence.UserRepository;
import com.cards.modules.accounts.persistence.Users;
import com.cards.modules.content.card.Card;
import com.cards.modules.content.card.CardRepository;
import com.cards.modules.content.deck.Deck;
import com.cards.modules.content.deck.DeckRepository;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.FilterChainProxy;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.context.WebApplicationContext;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import static org.springframework.test.web.servlet.setup.MockMvcBuilders.webAppContextSetup;

/**
 * Базовый интеграционный тест защищённых HTTP-методов: поднимает Spring Boot,
 * PostgreSQL и MongoDB в Testcontainers, настраивает MockMvc с фильтрами Security
 * и предоставляет помощников для создания пользователя, JWT, колоды и карточки.
 * Без Docker тест пропускается через {@code disabledWithoutDocker = true}.
 */
@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest(classes = App.class, properties = {
    "spring.jpa.hibernate.ddl-auto=create-drop",
    "logging.file.name=",
    "app.jwt.secret=Y2FyZHMtbW9kdWxlLXNtb2tlLXRlc3Qta2V5LTAxMjM="
})
@DirtiesContext
public abstract class AuthenticatedApiTest {
    private static final String DATABASE = "cards_test";

    @Container
    private static final GenericContainer<?> POSTGRES = new GenericContainer<>("postgres:18.6-alpine3.24")
        .withEnv("POSTGRES_DB", DATABASE)
        .withEnv("POSTGRES_USER", DATABASE)
        .withEnv("POSTGRES_PASSWORD", DATABASE)
        .withExposedPorts(5432);

    @Container
    private static final GenericContainer<?> MONGO = new GenericContainer<>("mongo:8").withExposedPorts(27017);

    /**
     * Подставляет адреса и учётные данные тестовых контейнеров PostgreSQL и MongoDB
     * в свойства Spring-контекста.
     *
     * @param registry реестр динамических свойств тестового контекста
     */
    @DynamicPropertySource
    static void databaseProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", () -> "jdbc:postgresql://%s:%d/%s"
            .formatted(POSTGRES.getHost(), POSTGRES.getMappedPort(5432), DATABASE));
        registry.add("spring.datasource.username", () -> DATABASE);
        registry.add("spring.datasource.password", () -> DATABASE);
        registry.add("spring.mongodb.uri", () -> "mongodb://%s:%d/%s"
            .formatted(MONGO.getHost(), MONGO.getMappedPort(27017), DATABASE));
    }

    @Autowired
    private WebApplicationContext context;
    @Autowired
    private FilterChainProxy securityFilters;
    @Autowired
    private JwtService jwtService;
    @Autowired
    protected PasswordEncoder passwordEncoder;
    @Autowired
    protected UserRepository users;
    @Autowired
    protected DeckRepository decks;
    @Autowired
    protected CardRepository cards;
    protected MockMvc mvc;

    /**
     * Создаёт MockMvc с подключённой цепочкой фильтров Spring Security перед каждым тестом.
     */
    @BeforeEach
    void createMockMvc() {
        mvc = webAppContextSetup(context).addFilters(securityFilters).build();
    }

    /**
     * Создаёт и сохраняет тестового пользователя с ролью USER и паролем по умолчанию.
     *
     * @param email email пользователя
     * @param username отображаемое имя
     * @return сохранённая сущность пользователя
     */
    protected Users createUser(String email, String username) {
        return users.save(new Users(email, username, passwordEncoder.encode("Abcdef12"), Role.USER));
    }

    /**
     * Формирует заголовок Authorization с действующим access-JWT для пользователя.
     *
     * @param user пользователь, от имени которого выполняется запрос
     * @return значение заголовка Authorization формата Bearer
     */
    protected String bearer(Users user) {
        var principal = User.withUsername(user.getEmail())
            .password(user.getPasswordHash()).roles(user.getRole().name()).build();
        return "Bearer " + jwtService.generateAccessToken(principal, user.getId());
    }

    /**
     * Сохраняет тестовую колоду в MongoDB.
     *
     * @param ownerId идентификатор владельца
     * @param title название колоды
     * @param isPublic признак публичного доступа
     * @return сохранённая колода
     */
    protected Deck saveDeck(Long ownerId, String title, boolean isPublic) {
        Deck deck = new Deck();
        deck.setOwnerId(ownerId);
        deck.setTitle(title);
        deck.setPublic(isPublic);
        return decks.save(deck);
    }

    /**
     * Сохраняет минимальную тестовую карточку в указанной колоде.
     *
     * @param deckId идентификатор колоды
     * @return сохранённая карточка
     */
    protected Card saveCard(String deckId) {
        Card card = new Card();
        card.setDeckId(deckId);
        return cards.save(card);
    }
}
