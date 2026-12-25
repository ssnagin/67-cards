package com.cards.modules.accounts.auth;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.web.FilterChainProxy;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.junit.jupiter.web.SpringJUnitWebConfig;
import org.springframework.test.json.JsonCompareMode;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.web.context.WebApplicationContext;
import tools.jackson.databind.json.JsonMapper;

import java.util.HashMap;
import java.util.Map;
import java.util.stream.Stream;

import static org.hamcrest.Matchers.startsWith;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.setup.MockMvcBuilders.webAppContextSetup;

/**
 * HTTP-тесты регистрации и входа без запуска БД: CORS preflight, валидация полей, граничные длины и совместимость payload.
 */
@SpringJUnitWebConfig(RegistrationWebConfiguration.class)
@TestPropertySource(properties = "app.cors.allowed-origins=http://localhost:3000")
class RegistrationHttpTest {
    private static final RegisterRequest VALID =
        /** Проверяет сценарий: Register запрос. */
        new RegisterRequest("maria@example.com", "Мария", "Abcdef12");
    private static final JsonMapper JSON = new JsonMapper();

    @Autowired
    private WebApplicationContext context;
    @Autowired
    private FilterChainProxy securityFilters;
    @MockitoBean
    private AuthService authService;
    private MockMvc mvc;

    /** Проверяет сценарий: создаёт мок MVC. */
    @BeforeEach
    void createMockMvc() {
        mvc = webAppContextSetup(context).addFilters(securityFilters).build();
    }

    /** Проверяет сценарий: разрешает аутентификация preflight из опубликованный и настроенный origin. */
    @ParameterizedTest
    @ValueSource(strings = {"https://ssnagin.ssngn.ru", "https://ssnagin.github.io", "https://temp-backend-is.ssngn.ru", "http://localhost:3000"})
    void allowsAuthPreflightFromPublishedAndConfiguredOrigins(String origin) throws Exception {
        mvc.perform(options("/api/auth/refresh")
                .header(HttpHeaders.ORIGIN, origin)
                .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "POST")
                .header(HttpHeaders.ACCESS_CONTROL_REQUEST_HEADERS, "content-type"))
            .andExpect(status().isOk())
            .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, origin));
    }

    /** Проверяет сценарий: отклоняет аутентификация preflight из другой origin. */
    @Test
    void rejectsAuthPreflightFromOtherOrigins() throws Exception {
        mvc.perform(options("/api/auth/refresh")
                .header(HttpHeaders.ORIGIN, "https://other.example")
                .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "POST"))
            .andExpect(status().isForbidden())
            .andExpect(header().doesNotExist(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN));
    }

    /** Проверяет сценарий: регистрирует без токен и возвращает только статус. */
    @Test
    void registersWithoutTokenAndReturnsOnlyStatus() throws Exception {
      /** Проверяет сценарий: когда. */
        when(authService.register(VALID)).thenReturn(new StatusResponse(Status.OK));

      /** Проверяет сценарий: register. */
        register(JSON.writeValueAsString(VALID))
            .andExpect(status().isCreated())
            .andExpect(content().json("""
                {"status":"OK"}
                """, JsonCompareMode.STRICT));

      /** Проверяет сценарий: verify. */
        verify(authService).register(VALID);
    }

    /** Проверяет сценарий: возвращает конфликт для существующий email. */
    @Test
    void returnsConflictForExistingEmail() throws Exception {
      /** Проверяет сценарий: когда. */
        when(authService.register(VALID)).thenThrow(new IllegalArgumentException("Этот адрес уже зарегистрирован"));

      /** Проверяет сценарий: register. */
        register(JSON.writeValueAsString(VALID))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.message").value("Этот адрес уже зарегистрирован"));
    }

    /** Проверяет сценарий: отклоняет отсутствующий или некорректный JSON. */
    @ParameterizedTest
    @ValueSource(strings = {"", "{"})
    void rejectsMissingOrMalformedJson(String body) throws Exception {
      /** Проверяет сценарий: register. */
        register(body).andExpect(status().isBadRequest());

      /** Проверяет сценарий: verify нет Interactions. */
        verifyNoInteractions(authService);
    }

    /** Проверяет сценарий: отклоняет отсутствующий или пустой поле. */
    @ParameterizedTest(name = "{0}: {1}")
    @MethodSource("missingOrBlankFields")
    void rejectsMissingOrBlankField(String field, String scenario, String value) throws Exception {
        var body = validFields();
        if ("отсутствует".equals(scenario)) {
            body.remove(field);
        } else {
            body.put(field, value);
        }

      /** Проверяет сценарий: проверяет некорректный. */
        assertInvalid(field, body);
    }

    /** Проверяет сценарий: отсутствующий или пустой поля. */
    static Stream<Arguments> missingOrBlankFields() {
        return Stream.of("email", "username", "password").flatMap(field -> Stream.of(
            Arguments.of(field, "отсутствует", null),
            Arguments.of(field, "равно null", null),
            Arguments.of(field, "пустая строка", ""),
            Arguments.of(field, "пробелы", "   ")
        ));
    }

    /** Проверяет сценарий: отклоняет некорректный email. */
    @ParameterizedTest
    @ValueSource(strings = {"maria", "maria@", "maria @example.com"})
    void rejectsMalformedEmail(String email) throws Exception {
      /** Проверяет сценарий: отклоняет некорректный значение. */
        rejectsInvalidValue("email", email);
    }

    /** Проверяет сценарий: отклоняет некорректный длина. */
    @ParameterizedTest(name = "{0}, длина {1}")
    @MethodSource("invalidLengths")
    void rejectsInvalidLength(String field, int length, String value) throws Exception {
      /** Проверяет сценарий: отклоняет некорректный значение. */
        rejectsInvalidValue(field, value);
    }

    /** Проверяет сценарий: некорректный длины. */
    static Stream<Arguments> invalidLengths() {
        return Stream.of(
            Arguments.of("email", 255, emailWithLength(255)),
            Arguments.of("username", 101, "я".repeat(101)),
            Arguments.of("username", 101, " " + "я".repeat(100)),
            Arguments.of("password", 7, "a".repeat(7)),
            Arguments.of("password", 73, "a".repeat(73)),
            Arguments.of("password", 73, "я".repeat(73))
        );
    }

    /** Проверяет сценарий: принимает граничный значения. */
    @ParameterizedTest(name = "{0}, длина {1}")
    @MethodSource("validLengths")
    void acceptsBoundaryValues(String field, int length, String value) throws Exception {
      /** Проверяет сценарий: когда. */
        when(authService.register(any(RegisterRequest.class))).thenReturn(new StatusResponse(Status.OK));
        var body = validFields();
        body.put(field, value);

      /** Проверяет сценарий: register. */
        register(JSON.writeValueAsString(body)).andExpect(status().isCreated());

      /** Проверяет сценарий: verify. */
        verify(authService).register(new RegisterRequest(body.get("email"), body.get("username"), body.get("password")));
    }

    /** Проверяет сценарий: valid длины. */
    static Stream<Arguments> validLengths() {
        return Stream.of(
            Arguments.of("email", 254, emailWithLength(254)),
            Arguments.of("username", 100, "я".repeat(100)),
            Arguments.of("password", 8, "a".repeat(8)),
            Arguments.of("password", 72, "a".repeat(72)),
            Arguments.of("password", 72, "я".repeat(72))
        );
    }

    /** Проверяет сценарий: отклоняет некорректный значение. */
    private void rejectsInvalidValue(String field, String value) throws Exception {
        var body = validFields();
        body.put(field, value);
      /** Проверяет сценарий: проверяет некорректный. */
        assertInvalid(field, body);
    }

    /** Проверяет сценарий: проверяет некорректный. */
    private void assertInvalid(String field, Map<String, String> body) throws Exception {
      /** Проверяет сценарий: register. */
        register(JSON.writeValueAsString(body))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.message").value(startsWith(field + ": ")));

      /** Проверяет сценарий: verify нет Interactions. */
        verifyNoInteractions(authService);
    }

    /** Проверяет сценарий: register. */
    private ResultActions register(String body) throws Exception {
        return mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON).content(body));
    }

    /** Проверяет сценарий: valid поля. */
    private static Map<String, String> validFields() {
        return new HashMap<>(Map.of("email", VALID.email(), "username", VALID.username(), "password", VALID.password()));
    }

    /** Проверяет сценарий: email с длина. */
    private static String emailWithLength(int length) {
        String prefix = "a".repeat(64) + "@" + "b".repeat(63) + "." + "c".repeat(63) + ".";
        return prefix + "d".repeat(length - prefix.length() - ".com".length()) + ".com";
    }

    /** Проверяет сценарий: принимает имя пользователя и legacy email payload. */
    @ParameterizedTest
    @ValueSource(strings = {"username", "email"})
    void acceptsUsernameAndLegacyEmailPayloads(String field) throws Exception {
        String identifier = field.equals("email") ? VALID.email() : VALID.username();
        var request = new LoginRequest(identifier, VALID.password());
      /** Проверяет сценарий: когда. */
        when(authService.login(request)).thenReturn(new LoginResponse("access", "Bearer", "refresh"));

        mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content(JSON.writeValueAsString(Map.of(field, identifier, "password", VALID.password()))))
            .andExpect(status().isOk())
            .andExpect(content().json("""
                {"accessToken":"access","tokenType":"Bearer","refreshToken":"refresh"}
                """, JsonCompareMode.STRICT));
      /** Проверяет сценарий: verify. */
        verify(authService).login(request);
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "{}", "{\"password\":\"Abcdef12\"}", "{\"username\":\"Мария\"}",
        "{\"username\":\"  \",\"password\":\"Abcdef12\"}",
        "{\"username\":\"Мария\",\"password\":\"  \"}"
    })
    /** Проверяет сценарий: отклоняет неполный вход до аутентификация. */
    void rejectsIncompleteLoginBeforeAuthentication(String body) throws Exception {
        mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON).content(body))
            .andExpect(status().isBadRequest());
      /** Проверяет сценарий: verify нет Interactions. */
        verifyNoInteractions(authService);
    }
}
