package com.cards.modules.accounts.auth;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;


/**
 * Запрос на регистрацию нового пользователя.
 * Валидируется Bean Validation перед обработкой в {@code AuthService#register}.
 *
 * @param email    email учётной записи; обязателен, корректный email, не длиннее 254 символов
 * @param username отображаемое имя пользователя; обязательно, не длиннее 100 символов
 * @param password пароль в открытом виде (на сервере хешируется); обязателен, от 8 до 72 символов
 */
@Schema(description = "Запрос на регистрацию нового пользователя. Валидируется Bean Validation перед обработкой в AuthService#register.")
public  record RegisterRequest(
  @Schema(description = "email учётной записи; обязателен, корректный email, не длиннее 254 символов", example = "maria@example.com") @NotBlank
  @Email
  @Size(max=254)
  String email,

  @Schema(description = "отображаемое имя пользователя; обязательно, не длиннее 100 символов", example = "maria_ivanova") @NotBlank
  @Size(max=100)
  String username,

  @Schema(description = "пароль в открытом виде (на сервере хешируется); обязателен, от 8 до 72 символов", example = "secret1234") @NotBlank
  @Size(min = 8, max = 72)
  String password
){}
