package com.cards.modules.media;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import com.cards.commons.security.CurrentUserId;
import com.cards.modules.content.access.AccessService;
import com.cards.modules.games.engine.GameService;
import java.io.IOException;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api")
@Tag(name = "Медиа", description = "Загрузка и получение изображений для колод и событий")
@RequiredArgsConstructor
public class ImageController {
    private final ImageStorage images;
    private final AccessService access;
    private final GameService games;
    private final CurrentUserId user;
    public record Upload(UUID id) {}

    @PostMapping(value = "/decks/{deckId}/images", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @Operation(summary = "Загрузка изображения для колоды", description = "Эндпоинт позволяет загрузить изображение для колоды. Вызывается клиентом при добавлении изображения к коллекции. Возвращает идентификатор загруженного файла. Требуется JWT токен авторизации и доступ к колоде.")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Изображение успешно загружено"),
        @ApiResponse(responseCode = "400", description = "Некорректные данные запроса или файл не является изображением"),
        @ApiResponse(responseCode = "401", description = "Пользователь не авторизован"),
        @ApiResponse(responseCode = "403", description = "Доступ запрещен"),
        @ApiResponse(responseCode = "404", description = "Колода не найдена"),
        @ApiResponse(responseCode = "413", description = "Размер файла превышает допустимый лимит")
    })
    @SecurityRequirement(name = "bearerAuth")
    @Parameter(description = "Идентификатор колоды")
    public Upload uploadDeck(@PathVariable String deckId, @RequestParam("file") MultipartFile file) throws IOException, InterruptedException {
        access.getDeckForWrite(deckId, user.getCurrentUserId());
        return new Upload(images.upload(deckScope(deckId), file));
    }

    @GetMapping("/decks/{deckId}/images/{imageId}")
    @Operation(summary = "Получение изображения для колоды", description = "Эндпоинт позволяет получить изображение, связанное с колодой. Вызывается клиентом при отображении изображения. Требуется JWT токен авторизации и доступ к колоде.")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Изображение успешно получено"),
        @ApiResponse(responseCode = "401", description = "Пользователь не авторизован"),
        @ApiResponse(responseCode = "403", description = "Доступ запрещен"),
        @ApiResponse(responseCode = "404", description = "Колода или изображение не найдены")
    })
    @SecurityRequirement(name = "bearerAuth")
    @Parameter(description = "Идентификатор колоды")
    @Parameter(description = "Идентификатор изображения")
    public ResponseEntity<byte[]> deckImage(@PathVariable String deckId, @PathVariable UUID imageId) {
        access.getDeckForRead(deckId, user.getCurrentUserId());
        return response(images.read(deckScope(deckId), imageId));
    }

    @PostMapping(value = "/events/{eventId}/images", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @Operation(summary = "Загрузка изображения для события", description = "Эндпоинт позволяет загрузить изображение для события. Вызывается клиентом при добавлении изображения к событию. Возвращает идентификатор загруженного файла. Требуется JWT токен авторизации и доступ к событию.")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Изображение успешно загружено"),
        @ApiResponse(responseCode = "400", description = "Некорректные данные запроса или файл не является изображением"),
        @ApiResponse(responseCode = "401", description = "Пользователь не авторизован"),
        @ApiResponse(responseCode = "403", description = "Доступ запрещен"),
        @ApiResponse(responseCode = "404", description = "Событие не найдено"),
        @ApiResponse(responseCode = "413", description = "Размер файла превышает допустимый лимит")
    })
    @SecurityRequirement(name = "bearerAuth")
    @Parameter(description = "Идентификатор события")
    public Upload uploadEvent(@PathVariable UUID eventId, @RequestParam("file") MultipartFile file) throws IOException, InterruptedException {
        games.get(eventId, user.getCurrentUserId());
        return new Upload(images.upload(eventScope(eventId), file));
    }

    @GetMapping("/events/{eventId}/images/{imageId}")
    @Operation(summary = "Получение изображения для события", description = "Эндпоинт позволяет получить изображение, связанное с событием. Вызывается клиентом при отображении изображения. Требуется JWT токен авторизации и доступ к событию.")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Изображение успешно получено"),
        @ApiResponse(responseCode = "401", description = "Пользователь не авторизован"),
        @ApiResponse(responseCode = "403", description = "Доступ запрещен"),
        @ApiResponse(responseCode = "404", description = "Событие или изображение не найдены")
    })
    @SecurityRequirement(name = "bearerAuth")
    @Parameter(description = "Идентификатор события")
    @Parameter(description = "Идентификатор изображения")
    public ResponseEntity<byte[]> eventImage(@PathVariable UUID eventId, @PathVariable UUID imageId) {
        games.get(eventId, user.getCurrentUserId());
        return response(images.read(eventScope(eventId), imageId));
    }

    public static String deckScope(String id) {
        if (!id.matches("[a-fA-F0-9]{24}")) throw new IllegalArgumentException("Некорректный идентификатор коллекции");
        return "decks/" + id;
    }

    public static String eventScope(UUID id) { return "events/" + id; }

    public static ResponseEntity<byte[]> response(byte[] bytes) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).header("X-Content-Type-Options", "nosniff")
            .contentType(MediaType.parseMediaType("image/webp")).body(bytes);
    }
}
