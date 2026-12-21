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

/**
 * REST-контроллер профиля: изменение и удаление учётных данных текущего
 * аутентифицированного пользователя (PATCH и DELETE /api/users/me).
 * Идентификация пользователя берётся из JWT через {@link CurrentUserService}.
 * Массивы паролей {@link UpdateProfileRequest} очищаются после обработки
 * запроса, даже если валидация или обновление завершились ошибкой.
 */
@RestController
@RequestMapping("/api/users")
@Tag(name = "Профиль", description = "Изменение профиля текущего пользователя")
@RequiredArgsConstructor
public class ProfileController {
    private final UserService userService;
    private final CurrentUserService currentUserService;
    private final Validator validator;

    /**
     * Внутреннее исключение невалидных данных профиля. Перехватывается
     * {@link #invalidProfile(InvalidProfile)} и превращается в ответ 400.
     */
    private static class InvalidProfile extends RuntimeException {
        /**
         * Создаёт исключение невалидного профиля.
         *
         * @param message человекочитаемое описание нарушенного ограничения
         */
        InvalidProfile(String message) { super(message); }
    }

    // GET /api/users/me вынесен в UserController (возвращает UserResponse с username);
    // здесь остались только операции изменения профиля.

    /**
     * Обновляет профиль текущего пользователя. Тело запроса валидируется
     * {@link Validator}; при нарушенных ограничениях выбрасывается
     * {@link InvalidProfile}, который отвечает статусом 400. Массивы паролей
     * очищаются в блоке finally при любой ветке выполнения, включая ошибку
     * валидации и исключение сервиса.
     *
     * @param request новые значения полей профиля (email, пароль, никнейм, описание)
     * @return обновлённые данные пользователя
     * @throws InvalidProfile если тело запроса не прошло валидацию
     */
    @PatchMapping("/me")
    @Operation(summary = "Обновить информацию о пользователе", description = "Эндпоинт позволяет обновить информацию о текущем пользователе. Вызывается клиентом для редактирования данных профиля. Возвращает обновленные данные пользователя. При успешном обновлении возвращает статус OK с обновленными данными пользователя.")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Информация о пользователе успешно обновлена"),
        @ApiResponse(responseCode = "400", description = "Некорректные данные запроса или невалидные данные профиля"),
        @ApiResponse(responseCode = "401", description = "Пользователь не авторизован"),
        @ApiResponse(responseCode = "404", description = "Пользователь не найден")
    })
    @SecurityRequirement(name = "bearerAuth")
    @io.swagger.v3.oas.annotations.parameters.RequestBody(description = "Новые значения полей профиля (email, пароли, никнейм, описание)", required = true)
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

    /**
     * Превращает {@link InvalidProfile} в HTTP-ответ 400 Bad Request
     * с текстом нарушенного ограничения.
     *
     * @param error исключение с описанием ошибки валидации профиля
     * @return ответ 400 с телом {@link ErrorResponse}
     */
    @ExceptionHandler(InvalidProfile.class)
    public ResponseEntity<ErrorResponse> invalidProfile(InvalidProfile error) {
        return ResponseEntity.badRequest().body(new ErrorResponse(error.getMessage()));
    }

    /**
     * Удаляет аккаунт текущего пользователя вместе с его материалами
     * (см. {@link UserService#deleteAccount(Long)}). Записи refresh-токенов
     * удаляются каскадно при удалении пользователя; уже выданные access JWT
     * не отзываются криптографически, но запросы с ними больше не найдут аккаунт.
     *
     * @return пустой ответ со статусом 204 No Content
     */
    @DeleteMapping("/me")
    @Operation(summary = "Удалить аккаунт пользователя", description = "Эндпоинт удаляет аккаунт текущего пользователя и его данные в PostgreSQL/MongoDB. Записи refresh-токенов удаляются каскадно; медиафайлы во внешнем хранилище автоматически не очищаются. При успешном удалении возвращается статус NO CONTENT.")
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
