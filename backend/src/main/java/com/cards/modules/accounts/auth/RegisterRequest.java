package com.cards.modules.accounts.auth;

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
public  record RegisterRequest(
  @NotBlank
  @Email
  @Size(max=254)
  String email,

  @NotBlank
  @Size(max=100)
  String username,

  @NotBlank
  @Size(min = 8, max = 72)
  String password
){}
