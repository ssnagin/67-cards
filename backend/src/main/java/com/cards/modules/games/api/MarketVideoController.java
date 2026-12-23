package com.cards.modules.games.api;

import com.cards.modules.games.engine.*;

import com.cards.commons.security.CurrentUserId;
import com.cards.modules.media.MarketVideoStorage;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.io.IOException;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.core.io.InputStreamResource;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import com.cards.commons.web.GlobalExceptionHandler.ErrorResponse;

/**
 * REST-контроллер видеороликов для рынков событий ({@link MarketVideoStorage}):
 * загрузка видеофайла в хранилище при редактировании рынка события
 * (/api/events/{eventId}/market-videos) и воспроизведение видео текущей игры
 * (/api/sessions/{id}/game/market/videos/{videoId}). Все эндпоинты требуют
 * JWT токен авторизации; права владельца проверяются через {@link GameService}
 * и {@link PlayService}.
 */
@RestController
@RequestMapping("/api")
@Tag(name = "Медиа", description = "Загрузка и воспроизведение видеороликов для рынков событий")
@RequiredArgsConstructor
public class MarketVideoController {
    private final GameService games;
    private final PlayService play;
    private final MarketVideoStorage videos;
    private final CurrentUserId user;

    /**
     * Ответ с идентификатором загруженного видеоролика.
     *
     * @param id идентификатор загруженного видео
     */
    @Schema(description = "Ответ с идентификатором загруженного видеоролика")
    public record Upload(@Schema(description = "Идентификатор загруженного видео", example = "550e8400-e29b-41d4-a716-446655440000") UUID id) {}

    /**
     * Загружает видеофайл в хранилище и связывает его с событием владельца.
     *
     * @param eventId идентификатор события
     * @param file видеофайл MP4 (multipart-поле file)
     * @return идентификатор загруженного видео
     * @throws IOException при ошибке чтения файла или записи в хранилище
     * @throws java.lang.InterruptedException если ожидание обработки прервано
     */
    @PostMapping(value = "/events/{eventId}/market-videos", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @Operation(summary = "Загрузка видеоролика для рынка", description = "Загружает видеофайл в хранилище и связывает его с событием владельца. Вызывается клиентом при редактировании рынка события. Размер файла не должен превышать 50 МБ. Требует JWT токен авторизации и прав владельца события.")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Видеофайл загружен, возвращен идентификатор загрузки"),
        @ApiResponse(responseCode = "400", description = "Файл не передан или некорректен"),
        @ApiResponse(responseCode = "401", description = "Пользователь не авторизован"),
        @ApiResponse(responseCode = "404", description = "Событие не найдено"),
        @ApiResponse(responseCode = "413", description = "Размер видео превышает допустимый лимит")
    })
    @SecurityRequirement(name = "bearerAuth")
    @io.swagger.v3.oas.annotations.parameters.RequestBody(description = "Multipart-запрос с полем file (видеофайл MP4, кодеком H.264, до 50 МБ)", required = true)
    public Upload upload(
        @Parameter(description = "Идентификатор события", example = "550e8400-e29b-41d4-a716-446655440000") @PathVariable UUID eventId,
        @Parameter(description = "Видеофайл MP4 для рынка (multipart-поле file)", example = "market-video.mp4") @RequestParam("file") MultipartFile file) throws IOException, InterruptedException {
        games.get(eventId, user.getCurrentUserId());
        return new Upload(videos.upload(eventId, file));
    }

    /**
     * Отдаёт видеофайл рынка текущей игры для показа игрокам.
     *
     * @param id идентификатор игровой сессии
     * @param videoId идентификатор видео
     * @return видеопоток MP4
     */
    @GetMapping("/sessions/{id}/game/market/videos/{videoId}")
    @Operation(summary = "Воспроизведение видеоролика рынка", description = "Отдаёт видеофайл рынка текущей игры для показа игрокам. Вызывается клиентом во время раунда с фазой ожидания результата. Требует JWT токен авторизации и прав владельца сессии.")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Видеопоток успешно отдан"),
        @ApiResponse(responseCode = "401", description = "Пользователь не авторизован"),
        @ApiResponse(responseCode = "404", description = "Сессия или видео не найдены"),
        @ApiResponse(responseCode = "409", description = "Игра не идёт или видео недоступно")
    })
    @SecurityRequirement(name = "bearerAuth")
    public ResponseEntity<InputStreamResource> stream(
        @Parameter(description = "Идентификатор игровой сессии", example = "550e8400-e29b-41d4-a716-446655440000") @PathVariable UUID id,
        @Parameter(description = "Идентификатор видео", example = "550e8400-e29b-41d4-a716-446655440000") @PathVariable UUID videoId) {
        var video = play.marketVideo(id, user.getCurrentUserId(), videoId);
        var stream = videos.read(video.eventId(), video.videoId());
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).header("X-Content-Type-Options", "nosniff")
            .contentType(MediaType.parseMediaType("video/mp4")).contentLength(stream.response().contentLength())
            .body(new InputStreamResource(stream));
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
        return ResponseEntity.status(failure.status()).cacheControl(CacheControl.noStore()).body(new ErrorResponse(failure.getMessage()));
    }
}
