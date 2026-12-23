package com.cards.modules.accounts.auth;

import io.swagger.v3.oas.annotations.media.Schema;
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
@Schema(description = "Запрос на вход в систему (логин). Имя пользователя может быть передано также под псевдонимом email, поэтому вход возможен по email или по username.")
public record LoginRequest(
  @Schema(description = "имя пользователя или email (через @JsonAlias(\"email\")); обязателен", example = "maria_ivanova") @JsonAlias("email")
  @NotBlank
  String username,

  @Schema(description = "пароль в открытом виде (сравнивается с хешем на сервере); обязателен", example = "secret1234") @NotBlank
  String password
){}
