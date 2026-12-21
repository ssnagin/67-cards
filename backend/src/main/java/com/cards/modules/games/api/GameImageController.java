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

@RestController
@RequestMapping("/api")
@Tag(name = "Медиа", description = "Получение изображений игровых сессий и лобби")
@RequiredArgsConstructor
public class GameImageController {
    private final PlayService play;
    private final ImageStorage images;
    private final CurrentUserId user;

    @GetMapping("/sessions/{id}/game/images/{imageId}")
    @Operation(summary = "Получение изображения игровой сессии", description = "Отдаёт изображение, связанное с игровой сессией, для показа игрокам во время игры. Вызывается клиентом хоста при отображении изображений в интерфейсе сессии. Требует JWT токен авторизации и прав владельца сессии.")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Изображение успешно получено"),
        @ApiResponse(responseCode = "401", description = "Пользователь не авторизован"),
        @ApiResponse(responseCode = "403", description = "Доступ запрещен"),
        @ApiResponse(responseCode = "404", description = "Сессия или изображение не найдены")
    })
    @SecurityRequirement(name = "bearerAuth")
    @Parameter(description = "Идентификатор игровой сессии")
    @Parameter(description = "Идентификатор изображения")
    public ResponseEntity<byte[]> host(@PathVariable UUID id, @PathVariable UUID imageId) {
        var image = play.hostImage(id, user.getCurrentUserId(), imageId);
        return ImageController.response(images.read(image.scope(), image.id()));
    }

    @GetMapping("/lobby/{id}/game/images/{imageId}")
    @Operation(summary = "Получение изображения лобби", description = "Отдаёт изображение, связанное с лобби, для показа гостям во время ожидания начала игры. Вызывается клиентом госта при отображении изображений в интерфейсе лобби. Эндпоинт публичный, доступ подтверждается токеном игрока.")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Изображение успешно получено"),
        @ApiResponse(responseCode = "404", description = "Лобби или изображение не найдены")
    })
    @Parameter(description = "Токен игрока", in = ParameterIn.HEADER)
    @Parameter(description = "Идентификатор лобби")
    @Parameter(description = "Идентификатор изображения")
    public ResponseEntity<byte[]> guest(@PathVariable UUID id, @PathVariable UUID imageId,
        @RequestHeader(value = "X-Player-Token", required = false) String token) {
        var image = play.guestImage(id, token, imageId);
        return ImageController.response(images.read(image.scope(), image.id()));
    }

    @ExceptionHandler(LobbyException.class)
    public ResponseEntity<ErrorResponse> error(LobbyException failure) {
        return ResponseEntity.status(failure.status()).body(new ErrorResponse(failure.getMessage()));
    }
}