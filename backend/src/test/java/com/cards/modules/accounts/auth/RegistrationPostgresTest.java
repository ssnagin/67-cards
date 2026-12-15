package com.cards.modules.accounts.auth;

import com.cards.bootstrap.AuthenticationConfig;
import com.cards.bootstrap.PasswordConfig;
import com.cards.modules.accounts.persistence.Role;
import com.cards.modules.accounts.persistence.UserRepository;
import com.cards.modules.accounts.persistence.Users;
import org.assertj.core.api.ObjectAssert;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.flyway.autoconfigure.FlywayAutoConfiguration;
import org.springframework.boot.hibernate.autoconfigure.HibernateJpaAutoConfiguration;
import org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration;
import org.springframework.boot.persistence.autoconfigure.EntityScan;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestComponent;
import org.springframework.boot.transaction.autoconfigure.TransactionAutoConfiguration;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.http.MediaType;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.FilterChainProxy;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.web.context.WebApplicationContext;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;
import tools.jackson.databind.json.JsonMapper;

import java.sql.DriverManager;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.setup.MockMvcBuilders.webAppContextSetup;

@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest(classes = RegistrationPostgresTest.Context.class, properties = {
    "logging.file.name="
})
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class RegistrationPostgresTest {
    private static final JsonMapper JSON = new JsonMapper();
    private static final String PASSWORD = "Abcdef12";
    private static final String DATABASE = "cards_test";

    @Container
    private static final GenericContainer<?> POSTGRES = new GenericContainer<>(
        DockerImageName.parse("postgres:18.6-alpine3.24"))
        .withEnv("POSTGRES_DB", DATABASE)
        .withEnv("POSTGRES_USER", DATABASE)
        .withEnv("POSTGRES_PASSWORD", DATABASE)
        .withExposedPorts(5432);

    @DynamicPropertySource
    static void databaseProperties(DynamicPropertyRegistry properties) {
        properties.add("spring.datasource.url", RegistrationPostgresTest::databaseUrl);
        properties.add("spring.datasource.username", () -> DATABASE);
        properties.add("spring.datasource.password", () -> DATABASE);
    }

    private static String databaseUrl() {
        return "jdbc:postgresql://%s:%d/%s".formatted(POSTGRES.getHost(), POSTGRES.getMappedPort(5432), DATABASE);
    }

    @Test
    void backfillsLegacyAccountsWithoutChangingExistingNamesOrCredentials() throws Exception {
        try (var connection = DriverManager.getConnection(databaseUrl(), DATABASE, DATABASE);
             var statement = connection.createStatement()) {
            statement.execute("CREATE SCHEMA legacy");
            statement.execute("SET search_path TO legacy");
            statement.execute("""
                CREATE TABLE users (id bigint PRIMARY KEY, email varchar(255), password_hash varchar(255))
                """);
            statement.execute("""
                INSERT INTO users VALUES (1, 'legacy@example.test', 'legacy-hash')
                """);

            Flyway flyway = Flyway.configure()
                .dataSource(databaseUrl(), DATABASE, DATABASE)
                .schemas("legacy")
                .baselineOnMigrate(true)
                .baselineVersion("1")
                // This test checks the legacy V2–V4 transition; later migrations recreate game sessions.
                .target("4")
                .load();

            assertThat(flyway.migrate().migrationsExecuted).isEqualTo(3);
            try (var row = statement.executeQuery("SELECT to_regclass('legacy.game_sessions')")) {
                assertThat(row.next()).isTrue();
                assertThat(row.getString(1)).isNull();
            }
            try (var row = statement.executeQuery("SELECT * FROM users WHERE id = 1")) {
                assertThat(row.next()).isTrue();
                assertThat(row.getString("email")).isEqualTo("legacy@example.test");
                assertThat(row.getString("password_hash")).isEqualTo("legacy-hash");
                assertThat(row.getString("username")).isEqualTo("Пользователь 1");
            }
            statement.execute("UPDATE users SET username = 'Моё имя' WHERE id = 1");
            assertThat(flyway.migrate().migrationsExecuted).isZero();
            try (var row = statement.executeQuery("SELECT username FROM users WHERE id = 1")) {
                assertThat(row.next()).isTrue();
                assertThat(row.getString("username")).isEqualTo("Моё имя");
            }
        }
    }

    @Configuration(proxyBeanMethods = false)
    @TestComponent
    @Import({
        RegistrationWebConfiguration.class, AuthService.class, PasswordConfig.class,
        AuthenticationConfig.class, CustomUserDetailsService.class
    })
    @ImportAutoConfiguration({
        DataSourceAutoConfiguration.class,
        FlywayAutoConfiguration.class,
        HibernateJpaAutoConfiguration.class,
        TransactionAutoConfiguration.class
    })
    @EntityScan(basePackageClasses = Users.class)
    @EnableJpaRepositories(basePackageClasses = UserRepository.class)
    static class Context {}

    @Autowired
    private WebApplicationContext context;
    @Autowired
    private FilterChainProxy securityFilters;
    @Autowired
    private UserRepository userRepository;
    @MockitoBean
    private JwtService jwtService;
    @MockitoSpyBean
    private PasswordEncoder passwordEncoder;
    private MockMvc mvc;

    @BeforeEach
    void createMockMvc() {
        mvc = webAppContextSetup(context).addFilters(securityFilters).build();
    }

    @Test
    void persistsAccountAndBcryptHash() throws Exception {
        String password = "я".repeat(72);
        var request = new RegisterRequest("created@example.com", "  Мария  ", password);

        assertThat(register(request).getResponse().getStatus()).isEqualTo(201);

        assertSingleAccount(request.email()).satisfies(user -> {
            assertThat(user.getId()).isNotNull();
            assertThat(user.getCreatedAt()).isNotNull();
            assertThat(user.getUsername()).isEqualTo("Мария");
            assertThat(user.getRole()).isEqualTo(Role.USER);
            assertThat(user.getPasswordHash()).startsWith("$bcrypt-sha256$").isNotEqualTo(password);
            assertThat(passwordEncoder.matches(password, user.getPasswordHash())).isTrue();
        });

        Users user = userRepository.findByEmail(request.email()).orElseThrow();
        when(jwtService.generateAccessToken(any(UserDetails.class), eq(user.getId()))).thenReturn("test-token");

        mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content(JSON.writeValueAsString(new LoginRequest(request.email(), password))))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.accessToken").value("test-token"));
        mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content(JSON.writeValueAsString(new LoginRequest(request.email(), "я".repeat(71) + "ё"))))
            .andExpect(status().isUnauthorized());
    }

    @Test
    void existingAccountCanStillLogInWithLegacyBcryptHash() throws Exception {
        String legacyHash = new BCryptPasswordEncoder().encode(PASSWORD);
        Users user = userRepository.save(new Users("legacy@example.com", "Иван", legacyHash, Role.USER));
        when(jwtService.generateAccessToken(any(UserDetails.class), eq(user.getId()))).thenReturn("test-token");

        mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content(JSON.writeValueAsString(new LoginRequest(user.getEmail(), PASSWORD))))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.accessToken").value("test-token"));

        assertThat(userRepository.findByEmail(user.getEmail()).orElseThrow().getPasswordHash()).isEqualTo(legacyHash);
    }

    @Test
    void saltsTheSamePasswordDifferentlyForTwoAccounts() throws Exception {
        String password = "я".repeat(72);
        var first = new RegisterRequest("first@example.com", "Мария", password);
        var second = new RegisterRequest("second@example.com", "Иван", password);

        assertThat(register(first).getResponse().getStatus()).isEqualTo(201);
        assertThat(register(second).getResponse().getStatus()).isEqualTo(201);

        String firstHash = userRepository.findByEmail(first.email()).orElseThrow().getPasswordHash();
        String secondHash = userRepository.findByEmail(second.email()).orElseThrow().getPasswordHash();
        assertThat(firstHash).isNotEqualTo(secondHash);
        assertThat(passwordEncoder.matches(password, firstHash)).isTrue();
        assertThat(passwordEncoder.matches(password, secondHash)).isTrue();
    }

    @Test
    void duplicateRequestDoesNotOverwriteAccount() throws Exception {
        var original = new RegisterRequest("duplicate@example.com", "Мария", PASSWORD);
        var duplicate = new RegisterRequest(original.email(), "Иван", "Changed123");
        assertThat(register(original).getResponse().getStatus()).isEqualTo(201);
        Users before = userRepository.findByEmail(original.email()).orElseThrow();

        assertThat(register(duplicate).getResponse().getStatus()).isEqualTo(409);

        assertSingleAccount(original.email()).satisfies(after -> {
            assertThat(after.getId()).isEqualTo(before.getId());
            assertThat(after.getUsername()).isEqualTo(before.getUsername());
            assertThat(after.getPasswordHash()).isEqualTo(before.getPasswordHash());
        });
    }

    @Test
    void concurrentRegistrationsReturnCreatedAndConflict() throws Exception {
        var request = new RegisterRequest("concurrent@example.com", "Мария", PASSWORD);
        var bothCheckedEmail = new CyclicBarrier(2);
        // Encoding starts only after the email lookup has reported that the address is free.
        doAnswer(invocation -> {
            bothCheckedEmail.await(10, TimeUnit.SECONDS);
            return invocation.callRealMethod();
        }).when(passwordEncoder).encode(PASSWORD);

        try (var executor = Executors.newFixedThreadPool(2)) {
            var first = executor.submit(() -> register(request).getResponse().getStatus());
            var second = executor.submit(() -> register(request).getResponse().getStatus());
            assertThat(new Integer[] {first.get(20, TimeUnit.SECONDS), second.get(20, TimeUnit.SECONDS)})
                .containsExactlyInAnyOrder(201, 409);
        }

        assertSingleAccount(request.email());
    }

    private MvcResult register(RegisterRequest request) throws Exception {
        return mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON)
            .content(JSON.writeValueAsString(request))).andReturn();
    }

    private ObjectAssert<Users> assertSingleAccount(String email) {
        return assertThat(userRepository.findAll()).filteredOn(user -> user.getEmail().equals(email)).singleElement();
    }
}
