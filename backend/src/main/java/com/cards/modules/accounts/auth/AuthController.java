package com.cards.modules.accounts.auth;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * REST-контроллер аутентификации: регистрация, вход, обновление пары токенов
 * и выход с отзывом refresh-токена (эндпоинты /api/auth/*). Не требует
 * JWT-авторизации — учётные данные и токены передаются в теле запроса.
 */
@RestController
@RequestMapping("/api/auth")
@Tag(name = "Аутентификация", description = "Регистрация, вход, обновление и отзыв токенов")
public class AuthController {
  private final AuthService authService;

  /**
   * Создаёт контроллер аутентификации.
   *
   * @param authService сервис регистрации, входа и управления токенами
   */
  public AuthController(AuthService authService) {
    this.authService = authService;
  }

  /**
   * Тело запроса с refresh-токеном для обновления пары токенов или отзыва
   * сессии при выходе.
   *
   * @param refreshToken действующий refresh-токен пользователя
   */
  @Schema(description = "Запрос обновления пары токенов по refresh-токену")
  public record RefreshRequest(@Schema(description = "Действующий refresh-токен пользователя", example = "eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiIxMjM0NTY3ODkwIn0.refresh-signature") @NotBlank String refreshToken) {}

  /**
   * Регистрирует нового пользователя.
   *
   * @param request данные нового пользователя (email, никнейм, пароль)
   * @return ответ 201 с результатом регистрации
   */
  @PostMapping("/register")
  @io.swagger.v3.oas.annotations.parameters.RequestBody(description = "Данные нового пользователя для регистрации", required = true)
  @Operation(summary = "Регистрация нового пользователя", description = "Эндпоинт позволяет зарегистрировать нового пользователя в системе. Вызывается клиентом при создании аккаунта. В случае успешной регистрации возвращает статус CREATED с сообщением о результате. Требуется корректный запрос с данными пользователя.")
  @ApiResponses({
    @ApiResponse(responseCode = "201", description = "Пользователь успешно зарегистрирован"),
    @ApiResponse(responseCode = "400", description = "Некорректные данные запроса или пользователь с таким email уже существует")
  })
  public ResponseEntity<StatusResponse> register(@Valid @RequestBody RegisterRequest request) {
    StatusResponse response = authService.register(request);
    return ResponseEntity.status(HttpStatus.CREATED).body(response);
  }

  /**
   * Аутентифицирует пользователя и выдаёт пару токенов.
   *
   * @param request учётные данные пользователя (email и пароль)
   * @return access- и refresh-токены
   */
  @PostMapping("/login")
  @io.swagger.v3.oas.annotations.parameters.RequestBody(description = "Учётные данные пользователя для входа", required = true)
  @Operation(summary = "Вход пользователя в систему", description = "Эндпоинт позволяет авторизовать пользователя в системе. Вызывается клиентом при попытке входа. Возвращает токены доступа и обновления. При успешной аутентификации возвращает статус OK с данными токенов. При неуспешной аутентификации возвращает ошибку.")
  @ApiResponses({
    @ApiResponse(responseCode = "200", description = "Пользователь успешно авторизован"),
    @ApiResponse(responseCode = "400", description = "Некорректные данные запроса или неверные учетные данные"),
    @ApiResponse(responseCode = "401", description = "Пользователь не авторизован")
  })
  public ResponseEntity<LoginResponse> login(@Valid @RequestBody LoginRequest request) {
    return ResponseEntity.ok(authService.login(request));
  }

  /**
   * Обновляет пару токенов по действующему refresh-токену.
   *
   * @param request refresh-токен для обновления
   * @return новая пара access- и refresh-токенов
   */
  @PostMapping("/refresh")
  @io.swagger.v3.oas.annotations.parameters.RequestBody(description = "Refresh-токен для обновления пары токенов", required = true)
  @Operation(summary = "Обновление токенов доступа", description = "Эндпоинт позволяет обновить токены доступа пользователя по токену обновления. Вызывается клиентом при истечении срока действия токена доступа. Возвращает новые токены доступа и обновления. При успешном обновлении возвращает статус OK с новыми токенами.")
  @ApiResponses({
    @ApiResponse(responseCode = "200", description = "Токены успешно обновлены"),
    @ApiResponse(responseCode = "400", description = "Некорректные данные запроса или недействительный токен обновления"),
    @ApiResponse(responseCode = "401", description = "Токен обновления недействителен или истек")
  })
  public ResponseEntity<LoginResponse> refresh(@Valid @RequestBody RefreshRequest request) {
    return ResponseEntity.ok(authService.refresh(request.refreshToken()));
  }

  /**
   * Завершает сессию и отзывает refresh-токен, если он передан в теле.
   *
   * @param request тело с refresh-токеном; необязательное
   * @return пустой ответ 204 No Content
   */
  @PostMapping("/logout")
  @io.swagger.v3.oas.annotations.parameters.RequestBody(description = "Refresh-токен для отзыва при выходе; тело необязательно", required = false)
  @Operation(summary = "Выход пользователя из системы", description = "Эндпоинт позволяет выйти пользователю из системы и отозвать токен обновления. Вызывается клиентом при завершении сессии. При успешном завершении сессии возвращает статус NO CONTENT. Если токен обновления предоставлен, он будет отозван.")
  @ApiResponses({
    @ApiResponse(responseCode = "204", description = "Сессия успешно завершена"),
    @ApiResponse(responseCode = "400", description = "Некорректные данные запроса"),
    @ApiResponse(responseCode = "401", description = "Пользователь не авторизован")
  })
  public ResponseEntity<Void> logout(@RequestBody(required = false) RefreshRequest request) {
    if (request != null && request.refreshToken() != null) authService.logout(request.refreshToken());
    return ResponseEntity.noContent().build();
  }
}
