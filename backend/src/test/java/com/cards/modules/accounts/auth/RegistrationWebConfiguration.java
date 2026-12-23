package com.cards.modules.accounts.auth;

import com.cards.bootstrap.SecurityConfig;
import com.cards.commons.web.GlobalExceptionHandler;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;

import static org.mockito.Mockito.mock;

/**
 * Минимальная Web-конфигурация для HTTP-теста регистрации: включает MVC, Security,
 * контроллер аутентификации и глобальный обработчик ошибок без запуска хранилищ.
 */
@TestConfiguration(proxyBeanMethods = false)
@EnableWebMvc
@EnableWebSecurity
@Import({AuthController.class, SecurityConfig.class, GlobalExceptionHandler.class})
class RegistrationWebConfiguration {
    /**
     * Подменяет JWT-декодер пустым mock-бином, чтобы тест не зависел от ключей подписи.
     *
     * @return mock-декодер JWT
     */
    @Bean
    JwtDecoder jwtDecoder() {
        return mock(JwtDecoder.class);
    }
}
