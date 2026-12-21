package com.cards.modules.accounts.auth;

import com.fasterxml.jackson.annotation.JsonAlias;
import jakarta.validation.constraints.NotBlank;

/**
 * Запрос на вход в систему (логин).
 * Имя пользователя может быть передано также под псевдонимом {@code email},
 * поэтому вход возможен по email или по username.
 *
 * @param username имя пользователя или email (через {@code @JsonAlias("email")}); обязателен
 * @param password пароль в открытом виде (сравнивается с хешем на сервере); обязателен
 */
public record LoginRequest(
  @JsonAlias("email")
  @NotBlank 
  String username,

  @NotBlank 
  String password
){}