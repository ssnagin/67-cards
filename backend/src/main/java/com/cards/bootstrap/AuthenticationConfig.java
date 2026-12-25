package com.cards.bootstrap;



import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.config.annotation.authentication.configuration.AuthenticationConfiguration;

/**
 * Конфигурация менеджера аутентификации.
 * Экспонирует {@link AuthenticationManager} как бинов Spring,
 * чтобы его можно было внедрять в сервисы для проверки учётных данных.
 */
@Configuration 
public class AuthenticationConfig {
  
  /**
   * Создаёт бин менеджера аутентификации из конфигурации Spring Security.
   *
   * @param configuration автоконфигурация аутентификации Spring Security
   * @return настроенный {@link AuthenticationManager} для проверки учётных данных
   * @throws Exception если не удалось получить менеджер аутентификации
   */
  @Bean 
  public AuthenticationManager authenticationManager(AuthenticationConfiguration configuration) throws Exception{
      return configuration.getAuthenticationManager();
  }
}
