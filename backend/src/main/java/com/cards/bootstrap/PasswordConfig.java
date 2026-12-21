package com.cards.bootstrap;

import com.cards.modules.accounts.auth.BcryptSha256PasswordEncoder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.crypto.password.PasswordEncoder;

/**
 * Конфигурация кодировщика паролей.
 * Регистрирует в контексте Spring бин {@link PasswordEncoder},
 * который использует двойное хеширование (bcrypt + sha256) для хранения паролей пользователей.
 */
@Configuration 
public class PasswordConfig {
  
  /**
   * Создаёт бин кодировщика паролей на основе {@link BcryptSha256PasswordEncoder}.
   *
   * @return экземпляр {@link PasswordEncoder} для хеширования и проверки паролей
   */
  @Bean
  public PasswordEncoder passwordEncoder(){
    return new BcryptSha256PasswordEncoder();
  }
}
