package com.cards.modules.accounts.profile;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;

import com.cards.modules.accounts.persistence.Users;

import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * REST-контроллер чтения профиля: возвращает данные текущего
 * аутентифицированного пользователя (GET /api/users/me). Изменение и удаление
 * профиля вынесены в {@link ProfileController}.
 */
@RestController
@RequestMapping("/api/users")
@Tag(name = "Профиль", description = "Информация о профиле текущего пользователя")
public class UserController {
  private final CurrentUserService currentUserService;

  /**
   * Создаёт контроллер профиля текущего пользователя.
   *
   * @param currentUserService сервис определения текущего аутентифицированного пользователя
   */
  public UserController(CurrentUserService currentUserService) {
    this.currentUserService = currentUserService;
  }

  /**
   * Возвращает данные текущего пользователя (без пароля); ответ не подлежит
   * кэшированию (Cache-Control: no-store).
   *
   * @return идентификатор, никнейм, email, роль и описание пользователя
   */
  @GetMapping("/me")
  @Operation(summary = "Получить информацию о текущем пользователе", description = "Эндпоинт возвращает информацию о текущем авторизованном пользователе. Вызывается клиентом для получения данных профиля. Возвращает все данные пользователя, кроме пароля. При успешном получении возвращает статус OK с данными пользователя.")
  @ApiResponses({
    @ApiResponse(responseCode = "200", description = "Информация о пользователе успешно получена"),
    @ApiResponse(responseCode = "401", description = "Пользователь не авторизован"),
    @ApiResponse(responseCode = "404", description = "Пользователь не найден")
  })
  @SecurityRequirement(name = "bearerAuth")
  public ResponseEntity<UserResponse> me() {

    Users user = currentUserService.getCurrentUser();

    return ResponseEntity.ok()
        .cacheControl(CacheControl.noStore())
        .body(new UserResponse(user.getId(), user.getUsername(), user.getEmail(), user.getRole().name(), user.getDescription()));
  }
}
