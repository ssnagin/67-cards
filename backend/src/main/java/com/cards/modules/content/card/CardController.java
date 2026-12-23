package com.cards.modules.content.card;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.cards.commons.security.CurrentUserId;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;

/**
 * REST-контроллер карточек колоды: создание (в том числе пакетное),
 * просмотр, редактирование и удаление карточек (эндпоинты
 * /api/decks/{deckId}/cards). Идентификатор текущего пользователя берётся
 * из JWT ({@link CurrentUserId}); права доступа к колоде проверяются
 * в {@link CardService}.
 */
@RestController
@RequestMapping("/api/decks/{deckId}/cards")
@Tag(name = "Карточки и категории", description = "Управление карточками в колоде: создание, просмотр, редактирование и удаление")
@RequiredArgsConstructor
public class CardController {
    /**
     * Тело запроса пакетного создания карточек.
     *
     * @param cards список карточек (от 1 до 100 элементов)
     */
@Schema(description = "Запрос пакетного создания карточек")
    public record Batch(@Schema(description = "Список карточек для пакетного создания: от 1 до 100 элементов") @NotEmpty @Size(max = 100) List<@NotNull @Valid Card> cards) {}
    private final CardService cardService;
    private final CurrentUserId currentUserService;

    /**
     * Создаёт карточку в колоде.
     *
     * @param deckId идентификатор колоды
     * @param card данные новой карточки
     * @return ответ 201 с созданной карточкой
     */
    @PostMapping
    @Operation(summary = "Создание новой карточки", description = "Эндпоинт позволяет создать новую карточку в колоде. Вызывается клиентом при добавлении новой карточки. Возвращает созданную карточку с присвоенным идентификатором. Требуется JWT токен авторизации и доступ к колоде.")
    @ApiResponses({
        @ApiResponse(responseCode = "201", description = "Карточка успешно создана"),
        @ApiResponse(responseCode = "400", description = "Некорректные данные запроса"),
        @ApiResponse(responseCode = "401", description = "Пользователь не авторизован"),
        @ApiResponse(responseCode = "403", description = "Доступ запрещен"),
        @ApiResponse(responseCode = "404", description = "Колода не найдена")
    })
    @SecurityRequirement(name = "bearerAuth")
    @io.swagger.v3.oas.annotations.parameters.RequestBody(description = "Данные новой карточки", required = true)
    public ResponseEntity<Card> create(@Parameter(description = "Идентификатор колоды", example = "665f1a2b3c4d5e6f7a8b9c0e") @PathVariable String deckId, @Valid @RequestBody Card card) {
        Card saved = cardService.create(deckId, currentUserService.getCurrentUserId(), card);
        return ResponseEntity.status(HttpStatus.CREATED).body(saved);
    }

    /**
     * Создаёт пакет карточек в колоде (до 100 элементов за один запрос).
     *
     * @param deckId идентификатор колоды
     * @param request список карточек для создания
     * @return ответ 201 со списком созданных карточек
     */
    @PostMapping("/batch")
    @Operation(summary = "Пакетное создание карточек", description = "Эндпоинт позволяет создать несколько карточек одновременно. Вызывается клиентом при массовом добавлении карточек. Возвращает список созданных карточек. Требуется JWT токен авторизации и доступ к колоде.")
    @ApiResponses({
        @ApiResponse(responseCode = "201", description = "Карточки успешно созданы"),
        @ApiResponse(responseCode = "400", description = "Некорректные данные запроса или слишком много карточек"),
        @ApiResponse(responseCode = "401", description = "Пользователь не авторизован"),
        @ApiResponse(responseCode = "403", description = "Доступ запрещен"),
        @ApiResponse(responseCode = "404", description = "Колода не найдена")
    })
    @SecurityRequirement(name = "bearerAuth")
    @io.swagger.v3.oas.annotations.parameters.RequestBody(description = "Список карточек для пакетного создания (от 1 до 100 элементов)", required = true)
    public ResponseEntity<List<Card>> createBatch(@Parameter(description = "Идентификатор колоды", example = "665f1a2b3c4d5e6f7a8b9c0e") @PathVariable String deckId, @Valid @RequestBody Batch request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(cardService.createBatch(deckId, currentUserService.getCurrentUserId(), request.cards()));
    }

    /**
     * Возвращает список карточек колоды.
     *
     * @param deckId идентификатор колоды
     * @return список карточек колоды
     */
    @GetMapping
    @Operation(summary = "Получение списка карточек", description = "Эндпоинт возвращает список карточек в колоде. Вызывается клиентом при отображении карточек. Требуется JWT токен авторизации и доступ к колоде.")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Список карточек успешно получен"),
        @ApiResponse(responseCode = "401", description = "Пользователь не авторизован"),
        @ApiResponse(responseCode = "403", description = "Доступ запрещен"),
        @ApiResponse(responseCode = "404", description = "Колода не найдена")
    })
    @SecurityRequirement(name = "bearerAuth")
    public List<Card> list(@Parameter(description = "Идентификатор колоды", example = "665f1a2b3c4d5e6f7a8b9c0e") @PathVariable String deckId) {
        return cardService.list(deckId, currentUserService.getCurrentUserId());
    }

    /**
     * Возвращает карточку по её идентификатору.
     *
     * @param deckId идентификатор колоды
     * @param cardId идентификатор карточки
     * @return карточка
     */
    @GetMapping("/{cardId}")
    @Operation(summary = "Получение информации о карточке", description = "Эндпоинт возвращает информацию о конкретной карточке по её идентификатору. Вызывается клиентом при открытии карточки. Требуется JWT токен авторизации и доступ к колоде.")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Информация о карточке успешно получена"),
        @ApiResponse(responseCode = "401", description = "Пользователь не авторизован"),
        @ApiResponse(responseCode = "403", description = "Доступ запрещен"),
        @ApiResponse(responseCode = "404", description = "Карточка или колода не найдены")
    })
    @SecurityRequirement(name = "bearerAuth")
    public Card get(@Parameter(description = "Идентификатор колоды", example = "665f1a2b3c4d5e6f7a8b9c0e") @PathVariable String deckId, @Parameter(description = "Идентификатор карточки", example = "665f1a2b3c4d5e6f7a8b9c0e") @PathVariable String cardId) {
        return cardService.get(deckId, cardId, currentUserService.getCurrentUserId());
    }

    /**
     * Обновляет поля карточки.
     *
     * @param deckId идентификатор колоды
     * @param cardId идентификатор карточки
     * @param changes изменённые поля карточки
     * @return обновлённая карточка
     */
    @PutMapping("/{cardId}")
    @Operation(summary = "Обновление информации о карточке", description = "Эндпоинт позволяет обновить информацию о карточке. Вызывается клиентом при редактировании карточки. Требуется JWT токен авторизации и доступ к колоде.")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Информация о карточке успешно обновлена"),
        @ApiResponse(responseCode = "400", description = "Некорректные данные запроса"),
        @ApiResponse(responseCode = "401", description = "Пользователь не авторизован"),
        @ApiResponse(responseCode = "403", description = "Доступ запрещен"),
        @ApiResponse(responseCode = "404", description = "Карточка или колода не найдены")
    })
    @SecurityRequirement(name = "bearerAuth")
    @io.swagger.v3.oas.annotations.parameters.RequestBody(description = "Изменённые поля карточки", required = true)
    public Card update(@Parameter(description = "Идентификатор колоды", example = "665f1a2b3c4d5e6f7a8b9c0e") @PathVariable String deckId, @Parameter(description = "Идентификатор карточки", example = "665f1a2b3c4d5e6f7a8b9c0e") @PathVariable String cardId, @Valid @RequestBody Card changes) {
        return cardService.update(deckId, cardId, currentUserService.getCurrentUserId(), changes);
    }

    /**
     * Удаляет карточку из колоды.
     *
     * @param deckId идентификатор колоды
     * @param cardId идентификатор удаляемой карточки
     * @return пустой ответ 204 No Content
     */
    @DeleteMapping("/{cardId}")
    @Operation(summary = "Удаление карточки", description = "Эндпоинт позволяет удалить карточку из колоды. Вызывается клиентом при удалении карточки. Требуется JWT токен авторизации и доступ к колоде.")
    @ApiResponses({
        @ApiResponse(responseCode = "204", description = "Карточка успешно удалена"),
        @ApiResponse(responseCode = "401", description = "Пользователь не авторизован"),
        @ApiResponse(responseCode = "403", description = "Доступ запрещен"),
        @ApiResponse(responseCode = "404", description = "Карточка или колода не найдены")
    })
    @SecurityRequirement(name = "bearerAuth")
    public ResponseEntity<Void> delete(@Parameter(description = "Идентификатор колоды", example = "665f1a2b3c4d5e6f7a8b9c0e") @PathVariable String deckId, @Parameter(description = "Идентификатор карточки", example = "665f1a2b3c4d5e6f7a8b9c0e") @PathVariable String cardId) {
        cardService.delete(deckId, cardId, currentUserService.getCurrentUserId());
        return ResponseEntity.noContent().build();
    }
}
