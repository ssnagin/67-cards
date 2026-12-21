package com.cards.modules.media;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Schema;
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

/**
 * REST-контроллер медиа: загрузка изображений в хранилище
 * ({@link ImageStorage}) для колод и событий и их выдача в формате WebP
 * (эндпоинты /api/decks/{deckId}/images и /api/events/{eventId}/images).
 * Ответы с изображениями отдаются без кэширования (no-store) и с заголовком
 * X-Content-Type-Options: nosniff. Права доступа проверяются через
 * {@link AccessService} и {@link GameService}.
 */
@RestController
@RequestMapping("/api")
@Tag(name = "Медиа", description = "Загрузка и получение изображений для колод и событий")
@RequiredArgsConstructor
public class ImageController {
    private final ImageStorage images;
    private final AccessService access;
    private final GameService games;
    private final CurrentUserId user;
    /**
     * Ответ с идентификатором загруженного изображения.
     *
     * @param id идентификатор загруженного изображения
     */
    public record Upload(@Schema(description = "Идентификатор загруженного изображения", example = "550e8400-e29b-41d4-a716-446655440000") UUID id) {}

    /**
     * Загружает изображение колоды в хранилище и возвращает его идентификатор.
     *
     * @param deckId идентификатор колоды
     * @param file файл изображения (multipart-поле file)
     * @return идентификатор загруженного изображения
     * @throws java.io.IOException при ошибке ввода-вывода или обработки файла
     * @throws java.lang.InterruptedException если ожидание обработки прервано
     */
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
    @io.swagger.v3.oas.annotations.parameters.RequestBody(description = "Multipart-запрос с полем file (изображение колоды)", required = true)
    public Upload uploadDeck(@Parameter(description = "Идентификатор колоды", example = "665f1a2b3c4d5e6f7a8b9c0e") @PathVariable String deckId, @Parameter(description = "Файл изображения для колоды (multipart-поле file)", example = "cover.webp") @RequestParam("file") MultipartFile file) throws IOException, InterruptedException {
        access.getDeckForWrite(deckId, user.getCurrentUserId());
        return new Upload(images.upload(deckScope(deckId), file));
    }

    /**
     * Возвращает байты изображения, связанного с колодой.
     *
     * @param deckId идентификатор колоды
     * @param imageId идентификатор изображения
     * @return ответ 200 с байтами изображения в формате WebP
     */
    @GetMapping("/decks/{deckId}/images/{imageId}")
    @Operation(summary = "Получение изображения для колоды", description = "Эндпоинт позволяет получить изображение, связанное с колодой. Вызывается клиентом при отображении изображения. Требуется JWT токен авторизации и доступ к колоде.")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Изображение успешно получено"),
        @ApiResponse(responseCode = "401", description = "Пользователь не авторизован"),
        @ApiResponse(responseCode = "403", description = "Доступ запрещен"),
        @ApiResponse(responseCode = "404", description = "Колода или изображение не найдены")
    })
    @SecurityRequirement(name = "bearerAuth")
    public ResponseEntity<byte[]> deckImage(@Parameter(description = "Идентификатор колоды", example = "665f1a2b3c4d5e6f7a8b9c0e") @PathVariable String deckId, @Parameter(description = "Идентификатор изображения", example = "550e8400-e29b-41d4-a716-446655440000") @PathVariable UUID imageId) {
        access.getDeckForRead(deckId, user.getCurrentUserId());
        return response(images.read(deckScope(deckId), imageId));
    }

    /**
     * Загружает изображение события в хранилище и возвращает его идентификатор.
     *
     * @param eventId идентификатор события
     * @param file файл изображения (multipart-поле file)
     * @return идентификатор загруженного изображения
     * @throws java.io.IOException при ошибке ввода-вывода или обработки файла
     * @throws java.lang.InterruptedException если ожидание обработки прервано
     */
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
    @io.swagger.v3.oas.annotations.parameters.RequestBody(description = "Multipart-запрос с полем file (изображение события)", required = true)
    public Upload uploadEvent(@Parameter(description = "Идентификатор события", example = "550e8400-e29b-41d4-a716-446655440000") @PathVariable UUID eventId, @Parameter(description = "Файл изображения для события (multipart-поле file)", example = "banner.webp") @RequestParam("file") MultipartFile file) throws IOException, InterruptedException {
        games.get(eventId, user.getCurrentUserId());
        return new Upload(images.upload(eventScope(eventId), file));
    }

    /**
     * Возвращает байты изображения, связанного с событием.
     *
     * @param eventId идентификатор события
     * @param imageId идентификатор изображения
     * @return ответ 200 с байтами изображения в формате WebP
     */
    @GetMapping("/events/{eventId}/images/{imageId}")
    @Operation(summary = "Получение изображения для события", description = "Эндпоинт позволяет получить изображение, связанное с событием. Вызывается клиентом при отображении изображения. Требуется JWT токен авторизации и доступ к событию.")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Изображение успешно получено"),
        @ApiResponse(responseCode = "401", description = "Пользователь не авторизован"),
        @ApiResponse(responseCode = "403", description = "Доступ запрещен"),
        @ApiResponse(responseCode = "404", description = "Событие или изображение не найдены")
    })
    @SecurityRequirement(name = "bearerAuth")
    public ResponseEntity<byte[]> eventImage(@Parameter(description = "Идентификатор события", example = "550e8400-e29b-41d4-a716-446655440000") @PathVariable UUID eventId, @Parameter(description = "Идентификатор изображения", example = "550e8400-e29b-41d4-a716-446655440000") @PathVariable UUID imageId) {
        games.get(eventId, user.getCurrentUserId());
        return response(images.read(eventScope(eventId), imageId));
    }

    /**
     * Формирует каталог хранилища для изображения колоды, проверяя, что
     * идентификатор задан 24-значной шестнадцатеричной строкой ObjectId.
     *
     * @param id идентификатор колоды
     * @return путь вида {@code decks/<id>}
     */
    public static String deckScope(String id) {
        if (!id.matches("[a-fA-F0-9]{24}")) throw new IllegalArgumentException("Некорректный идентификатор коллекции");
        return "decks/" + id;
    }

    /**
     * Формирует каталог хранилища для изображения события.
     *
     * @param id идентификатор события
     * @return путь вида {@code events/<id>}
     */
    public static String eventScope(UUID id) { return "events/" + id; }

    /**
     * Оборачивает байты изображения в ответ 200 с типом image/webp,
     * заголовком nosniff и запретом кэширования.
     *
     * @param bytes байты изображения
     * @return ответ с изображением
     */
    public static ResponseEntity<byte[]> response(byte[] bytes) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).header("X-Content-Type-Options", "nosniff")
            .contentType(MediaType.parseMediaType("image/webp")).body(bytes);
    }
}
