package com.cards.modules.games.api;

import com.cards.modules.games.engine.*;

import com.cards.commons.security.CurrentUserId;
import com.cards.commons.web.GlobalExceptionHandler.ErrorResponse;
import com.cards.modules.media.ImageController;
import com.cards.modules.media.ImageStorage;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.enums.ParameterIn;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

/**
 * REST-контроллер выдачи изображений игровых сессий и лобби для эндпоинтов
 * /api/sessions/{id}/game/images/{imageId} и /api/lobby/{id}/game/images/{imageId}.
 * Для хоста доступ проверяется по JWT токену, для гостя — по токену игрока
 * (заголовок X-Player-Token). Файлы читаются из {@link ImageStorage} и отдаются
 * без кэширования через {@link ImageController#response(byte[])}.
 */
@RestController
@RequestMapping("/api")
@Tag(name = "Медиа", description = "Получение изображений игровых сессий и лобби")
@RequiredArgsConstructor
public class GameImageController {
    private final PlayService play;
    private final ImageStorage images;
    private final CurrentUserId user;

    /**
     * Отдаёт изображение игровой сессии хосту: проверяет права владельца
     * сессии и возвращает байты изображения из хранилища.
     *
     * @param id идентификатор игровой сессии
     * @param imageId идентификатор изображения
     * @return ответ 200 с байтами изображения
     */
    @GetMapping("/sessions/{id}/game/images/{imageId}")
    @Operation(summary = "Получение изображения игровой сессии", description = "Отдаёт изображение, связанное с игровой сессией, для показа игрокам во время игры. Вызывается клиентом хоста при отображении изображений в интерфейсе сессии. Требует JWT токен авторизации и прав владельца сессии.")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Изображение успешно получено"),
        @ApiResponse(responseCode = "401", description = "Пользователь не авторизован"),
        @ApiResponse(responseCode = "403", description = "Доступ запрещен"),
        @ApiResponse(responseCode = "404", description = "Сессия или изображение не найдены")
    })
    @SecurityRequirement(name = "bearerAuth")
    public ResponseEntity<byte[]> host(
        @Parameter(description = "Идентификатор игровой сессии", example = "550e8400-e29b-41d4-a716-446655440000") @PathVariable UUID id,
        @Parameter(description = "Идентификатор изображения", example = "550e8400-e29b-41d4-a716-446655440000") @PathVariable UUID imageId) {
        var image = play.hostImage(id, user.getCurrentUserId(), imageId);
        return ImageController.response(images.read(image.scope(), image.id()));
    }

    /**
     * Отдаёт изображение лобби гостю: доступ подтверждается токеном игрока
     * (заголовок X-Player-Token), после чего возвращаются байты изображения.
     *
     * @param id идентификатор лобби
     * @param imageId идентификатор изображения
     * @param token токен игрока из заголовка X-Player-Token
     * @return ответ 200 с байтами изображения
     */
    @GetMapping("/lobby/{id}/game/images/{imageId}")
    @Operation(summary = "Получение изображения лобби", description = "Отдаёт изображение, связанное с лобби, для показа гостям во время ожидания начала игры. Вызывается клиентом госта при отображении изображений в интерфейсе лобби. Эндпоинт публичный, доступ подтверждается токеном игрока.")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Изображение успешно получено"),
        @ApiResponse(responseCode = "404", description = "Лобби или изображение не найдены")
    })
    public ResponseEntity<byte[]> guest(
        @Parameter(description = "Идентификатор лобби", example = "550e8400-e29b-41d4-a716-446655440000") @PathVariable UUID id,
        @Parameter(description = "Идентификатор изображения", example = "550e8400-e29b-41d4-a716-446655440000") @PathVariable UUID imageId,
        @Parameter(description = "Токен игрока", example = "player-token-example", in = ParameterIn.HEADER) @RequestHeader(value = "X-Player-Token", required = false) String token) {
        var image = play.guestImage(id, token, imageId);
        return ImageController.response(images.read(image.scope(), image.id()));
    }

    /**
     * Преобразует исключение лобби в ответ с соответствующим HTTP-статусом
     * и текстом ошибки.
     *
     * @param failure исключение лобби
     * @return ответ с сообщением об ошибке
     */
    @ExceptionHandler(LobbyException.class)
    public ResponseEntity<ErrorResponse> error(LobbyException failure) {
        return ResponseEntity.status(failure.status()).body(new ErrorResponse(failure.getMessage()));
    }
}