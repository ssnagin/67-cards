package com.cards.modules.accounts.auth;

import com.cards.bootstrap.AuthenticationConfig;
import com.cards.bootstrap.PasswordConfig;
import com.cards.modules.accounts.persistence.Role;
import com.cards.modules.accounts.persistence.UserRepository;
import com.cards.modules.accounts.persistence.Users;
import org.assertj.core.api.ObjectAssert;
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
/**
 * Интеграционные тесты регистрации на реальном PostgreSQL/Flyway: сохранение пароля, legacy-хеш, уникальность email и username, конкурентные запросы.
 */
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

    /** Проверяет сценарий: БД свойства. */
    @DynamicPropertySource
    static void databaseProperties(DynamicPropertyRegistry properties) {
        properties.add("spring.datasource.url", RegistrationPostgresTest::databaseUrl);
        properties.add("spring.datasource.username", () -> DATABASE);
        properties.add("spring.datasource.password", () -> DATABASE);
    }

    /** Проверяет сценарий: БД Url. */
    private static String databaseUrl() {
        return "jdbc:postgresql://%s:%d/%s".formatted(POSTGRES.getHost(), POSTGRES.getMappedPort(5432), DATABASE);
    }

    @Configuration(proxyBeanMethods = false)
    @TestComponent
    @Import({
        RegistrationWebConfiguration.class, AuthService.class, RefreshTokenService.class, PasswordConfig.class,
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
    static class Context {
        /** Проверяет сценарий: JDBC Template. */
        @org.springframework.context.annotation.Bean
        org.springframework.jdbc.core.JdbcTemplate jdbcTemplate(javax.sql.DataSource dataSource) {
            return new org.springframework.jdbc.core.JdbcTemplate(dataSource);
        }
    }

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

    /** Проверяет сценарий: создаёт мок MVC. */
    @BeforeEach
    void createMockMvc() {
        mvc = webAppContextSetup(context).addFilters(securityFilters).build();
    }

    /** Проверяет сценарий: сохраняет аккаунт и bcrypt хеш. */
    @Test
    void persistsAccountAndBcryptHash() throws Exception {
        String password = "я".repeat(72);
        var request = new RegisterRequest("created@example.com", "  Мария  ", password);

      /** Проверяет сценарий: проверяет что. */
        assertThat(register(request).getResponse().getStatus()).isEqualTo(201);

      /** Проверяет сценарий: проверяет Single аккаунт. */
        assertSingleAccount(request.email()).satisfies(user -> {
          /** Проверяет сценарий: проверяет что. */
            assertThat(user.getId()).isNotNull();
          /** Проверяет сценарий: проверяет что. */
            assertThat(user.getCreatedAt()).isNotNull();
          /** Проверяет сценарий: проверяет что. */
            assertThat(user.getUsername()).isEqualTo("Мария");
          /** Проверяет сценарий: проверяет что. */
            assertThat(user.getRole()).isEqualTo(Role.USER);
          /** Проверяет сценарий: проверяет что. */
            assertThat(user.getPasswordHash()).startsWith("$bcrypt-sha256$").isNotEqualTo(password);
          /** Проверяет сценарий: проверяет что. */
            assertThat(passwordEncoder.matches(password, user.getPasswordHash())).isTrue();
        });

        Users user = userRepository.findByEmail(request.email()).orElseThrow();
      /** Проверяет сценарий: когда. */
        when(jwtService.generateAccessToken(any(UserDetails.class), eq(user.getId()))).thenReturn("test-token");

        mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content(JSON.writeValueAsString(new LoginRequest(request.email(), password))))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.accessToken").value("test-token"));
        mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content(JSON.writeValueAsString(new LoginRequest(request.email(), "я".repeat(71) + "ё"))))
            .andExpect(status().isUnauthorized());
    }

    /** Проверяет сценарий: существующий аккаунт может всё ещё вход в с legacy bcrypt хеш. */
    @Test
    void existingAccountCanStillLogInWithLegacyBcryptHash() throws Exception {
        String legacyHash = new BCryptPasswordEncoder().encode(PASSWORD);
        Users user = userRepository.save(new Users("legacy@example.com", "Иван", legacyHash, Role.USER));
      /** Проверяет сценарий: когда. */
        when(jwtService.generateAccessToken(any(UserDetails.class), eq(user.getId()))).thenReturn("test-token");

        mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content(JSON.writeValueAsString(new LoginRequest(user.getEmail(), PASSWORD))))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.accessToken").value("test-token"));

      /** Проверяет сценарий: проверяет что. */
        assertThat(userRepository.findByEmail(user.getEmail()).orElseThrow().getPasswordHash()).isEqualTo(legacyHash);
    }

    /** Проверяет сценарий: солит тот же пароль по-разному для два аккаунты. */
    @Test
    void saltsTheSamePasswordDifferentlyForTwoAccounts() throws Exception {
        String password = "я".repeat(72);
        var first = new RegisterRequest("first@example.com", "Анна", password);
        var second = new RegisterRequest("second@example.com", "Пётр", password);

      /** Проверяет сценарий: проверяет что. */
        assertThat(register(first).getResponse().getStatus()).isEqualTo(201);
      /** Проверяет сценарий: проверяет что. */
        assertThat(register(second).getResponse().getStatus()).isEqualTo(201);

        String firstHash = userRepository.findByEmail(first.email()).orElseThrow().getPasswordHash();
        String secondHash = userRepository.findByEmail(second.email()).orElseThrow().getPasswordHash();
      /** Проверяет сценарий: проверяет что. */
        assertThat(firstHash).isNotEqualTo(secondHash);
      /** Проверяет сценарий: проверяет что. */
        assertThat(passwordEncoder.matches(password, firstHash)).isTrue();
      /** Проверяет сценарий: проверяет что. */
        assertThat(passwordEncoder.matches(password, secondHash)).isTrue();
    }

    /** Проверяет сценарий: повторный запрос делает не перезаписывает аккаунт. */
    @Test
    void duplicateRequestDoesNotOverwriteAccount() throws Exception {
        var original = new RegisterRequest("duplicate@example.com", "Вера", PASSWORD);
        var duplicate = new RegisterRequest(original.email(), "Олег", "Changed123");
      /** Проверяет сценарий: проверяет что. */
        assertThat(register(original).getResponse().getStatus()).isEqualTo(201);
        Users before = userRepository.findByEmail(original.email()).orElseThrow();

      /** Проверяет сценарий: проверяет что. */
        assertThat(register(duplicate).getResponse().getStatus()).isEqualTo(409);

      /** Проверяет сценарий: проверяет Single аккаунт. */
        assertSingleAccount(original.email()).satisfies(after -> {
          /** Проверяет сценарий: проверяет что. */
            assertThat(after.getId()).isEqualTo(before.getId());
          /** Проверяет сценарий: проверяет что. */
            assertThat(after.getUsername()).isEqualTo(before.getUsername());
          /** Проверяет сценарий: проверяет что. */
            assertThat(after.getPasswordHash()).isEqualTo(before.getPasswordHash());
        });
    }

    /** Проверяет сценарий: параллельный регистрации возвращает создан и конфликт. */
    @Test
    void concurrentRegistrationsReturnCreatedAndConflict() throws Exception {
        var request = new RegisterRequest("concurrent@example.com", "Софья", PASSWORD);
      /** Проверяет сценарий: проверяет параллельный конфликт. */
        assertConcurrentConflict(request, new RegisterRequest(request.email(), "Алина", PASSWORD));
      /** Проверяет сценарий: проверяет Single аккаунт. */
        assertSingleAccount(request.email());
    }

    /** Проверяет сценарий: параллельный регистрации не может делить обрезанный имя пользователя. */
    @Test
    void concurrentRegistrationsCannotShareTrimmedUsername() throws Exception {
        var first = new RegisterRequest("one@example.com", "  Елена  ", PASSWORD);
        var second = new RegisterRequest("two@example.com", "Елена", PASSWORD);
      /** Проверяет сценарий: проверяет параллельный конфликт. */
        assertConcurrentConflict(first, second);
      /** Проверяет сценарий: проверяет что. */
        assertThat(userRepository.findAll()).filteredOn(u -> u.getUsername().strip().equals("Елена"))
            .singleElement().satisfies(u -> assertThat(u.getUsername()).isEqualTo("Елена"));
    }

    /** Проверяет сценарий: проверяет параллельный конфликт. */
    private void assertConcurrentConflict(RegisterRequest request, RegisterRequest competing) throws Exception {
        var bothCheckedEmail = new CyclicBarrier(2);
        // Encoding starts only after the email lookup has reported that the address is free.
      /** Проверяет сценарий: делает ответ. */
        doAnswer(invocation -> {
            bothCheckedEmail.await(10, TimeUnit.SECONDS);
            return invocation.callRealMethod();
        }).when(passwordEncoder).encode(PASSWORD);

      /** Проверяет сценарий: try. */
        try (var executor = Executors.newFixedThreadPool(2)) {
            var first = executor.submit(() -> register(request).getResponse().getStatus());
            var second = executor.submit(() -> register(competing).getResponse().getStatus());
          /** Проверяет сценарий: проверяет что. */
            assertThat(new Integer[] {first.get(20, TimeUnit.SECONDS), second.get(20, TimeUnit.SECONDS)})
                .containsExactlyInAnyOrder(201, 409);
        }
    }

    /** Проверяет сценарий: register. */
    private MvcResult register(RegisterRequest request) throws Exception {
        return mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON)
            .content(JSON.writeValueAsString(request))).andReturn();
    }

    /** Проверяет сценарий: проверяет Single аккаунт. */
    private ObjectAssert<Users> assertSingleAccount(String email) {
        /** Проверяет сценарий: проверяет что. */
        return assertThat(userRepository.findAll()).filteredOn(user -> user.getEmail().equals(email)).singleElement();
    }
}
