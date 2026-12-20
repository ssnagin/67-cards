package com.cards.modules.accounts.auth;

import io.swagger.v3.oas.annotations.Operation;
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

@RestController
@RequestMapping("/api/auth")
@Tag(name = "Аутентификация", description = "Регистрация, вход, обновление и отзыв токенов")
public class AuthController {
  private final AuthService authService;

  public AuthController(AuthService authService) {
    this.authService = authService;
  }

  public record RefreshRequest(@NotBlank String refreshToken) {}

  @PostMapping("/register")
  @Operation(summary = "Регистрация нового пользователя", description = "Эндпоинт позволяет зарегистрировать нового пользователя в системе. Вызывается клиентом при создании аккаунта. В случае успешной регистрации возвращает статус CREATED с сообщением о результате. Требуется корректный запрос с данными пользователя.")
  @ApiResponses({
    @ApiResponse(responseCode = "201", description = "Пользователь успешно зарегистрирован"),
    @ApiResponse(responseCode = "400", description = "Некорректные данные запроса или пользователь с таким email уже существует")
  })
  public ResponseEntity<StatusResponse> register(@Valid @RequestBody RegisterRequest request) {
    StatusResponse response = authService.register(request);
    return ResponseEntity.status(HttpStatus.CREATED).body(response);
  }

  @PostMapping("/login")
  @Operation(summary = "Вход пользователя в систему", description = "Эндпоинт позволяет авторизовать пользователя в системе. Вызывается клиентом при попытке входа. Возвращает токены доступа и обновления. При успешной аутентификации возвращает статус OK с данными токенов. При неуспешной аутентификации возвращает ошибку.")
  @ApiResponses({
    @ApiResponse(responseCode = "200", description = "Пользователь успешно авторизован"),
    @ApiResponse(responseCode = "400", description = "Некорректные данные запроса или неверные учетные данные"),
    @ApiResponse(responseCode = "401", description = "Пользователь не авторизован")
  })
  public ResponseEntity<LoginResponse> login(@Valid @RequestBody LoginRequest request) {
    return ResponseEntity.ok(authService.login(request));
  }

  @PostMapping("/refresh")
  @Operation(summary = "Обновление токенов доступа", description = "Эндпоинт позволяет обновить токены доступа пользователя по токену обновления. Вызывается клиентом при истечении срока действия токена доступа. Возвращает новые токены доступа и обновления. При успешном обновлении возвращает статус OK с новыми токенами.")
  @ApiResponses({
    @ApiResponse(responseCode = "200", description = "Токены успешно обновлены"),
    @ApiResponse(responseCode = "400", description = "Некорректные данные запроса или недействительный токен обновления"),
    @ApiResponse(responseCode = "401", description = "Токен обновления недействителен или истек")
  })
  public ResponseEntity<LoginResponse> refresh(@Valid @RequestBody RefreshRequest request) {
    return ResponseEntity.ok(authService.refresh(request.refreshToken()));
  }

  @PostMapping("/logout")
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
