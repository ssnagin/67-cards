package com.cards.modules.accounts.profile;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.bind.annotation.ExceptionHandler;
import com.cards.commons.web.GlobalExceptionHandler.ErrorResponse;

import com.cards.modules.accounts.persistence.Users;

import jakarta.validation.Validator;
import lombok.RequiredArgsConstructor;

@RestController
@RequestMapping("/api/users")
@Tag(name = "Профиль", description = "Изменение профиля текущего пользователя")
@RequiredArgsConstructor
public class ProfileController {
    private final UserService userService;
    private final CurrentUserService currentUserService;
    private final Validator validator;

    private static class InvalidProfile extends RuntimeException {
        InvalidProfile(String message) { super(message); }
    }

    // GET /api/users/me вынесен в UserController (возвращает UserResponse с username);
    // здесь остались только операции изменения профиля.

    @PatchMapping("/me")
    @Operation(summary = "Обновить информацию о пользователе", description = "Эндпоинт позволяет обновить информацию о текущем пользователе. Вызывается клиентом для редактирования данных профиля. Возвращает обновленные данные пользователя. При успешном обновлении возвращает статус OK с обновленными данными пользователя.")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Информация о пользователе успешно обновлена"),
        @ApiResponse(responseCode = "400", description = "Некорректные данные запроса или невалидные данные профиля"),
        @ApiResponse(responseCode = "401", description = "Пользователь не авторизован"),
        @ApiResponse(responseCode = "404", description = "Пользователь не найден")
    })
    @SecurityRequirement(name = "bearerAuth")
    public UserResponse update(@RequestBody UpdateProfileRequest request) {
        // Validate inside the cleanup boundary, including failed validation and authentication.
        try {
            var violations = validator.validate(request);

            if (!violations.isEmpty()) {
                var violation = violations.iterator().next();
                throw new InvalidProfile(violation.getPropertyPath() + ": " + violation.getMessage());
            }

            Users updated = userService.updateProfile(currentUserService.getCurrentUserId(), request);
            return new UserResponse(updated.getId(), updated.getUsername(), updated.getEmail(), updated.getRole().name(), updated.getDescription());

        } finally {
            request.clearPasswords();
        }
    }

    @ExceptionHandler(InvalidProfile.class)
    public ResponseEntity<ErrorResponse> invalidProfile(InvalidProfile error) {
        return ResponseEntity.badRequest().body(new ErrorResponse(error.getMessage()));
    }

    @DeleteMapping("/me")
    @Operation(summary = "Удалить аккаунт пользователя", description = "Эндпоинт позволяет удалить аккаунт текущего пользователя. Вызывается клиентом для завершения сессии и удаления данных. При успешном удалении возвращает статус NO CONTENT. Аккаунт полностью удаляется из системы.")
    @ApiResponses({
        @ApiResponse(responseCode = "204", description = "Аккаунт пользователя успешно удален"),
        @ApiResponse(responseCode = "400", description = "Некорректные данные запроса"),
        @ApiResponse(responseCode = "401", description = "Пользователь не авторизован"),
        @ApiResponse(responseCode = "404", description = "Пользователь не найден")
    })
    @SecurityRequirement(name = "bearerAuth")
    public ResponseEntity<Void> delete() {
        userService.deleteAccount(currentUserService.getCurrentUserId());
        return ResponseEntity.noContent().build();
    }

}
