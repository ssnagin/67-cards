package com.cards.modules.content.card;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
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

@RestController
@RequestMapping("/api/decks/{deckId}/cards")
@Tag(name = "Карточки и категории", description = "Управление карточками в колоде: создание, просмотр, редактирование и удаление")
@RequiredArgsConstructor
public class CardController {
    public record Batch(@NotEmpty @Size(max = 100) List<@NotNull @Valid Card> cards) {}
    private final CardService cardService;
    private final CurrentUserId currentUserService;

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
    @Parameter(description = "Идентификатор колоды")
    public ResponseEntity<Card> create(@PathVariable String deckId, @Valid @RequestBody Card card) {
        Card saved = cardService.create(deckId, currentUserService.getCurrentUserId(), card);
        return ResponseEntity.status(HttpStatus.CREATED).body(saved);
    }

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
    @Parameter(description = "Идентификатор колоды")
    public ResponseEntity<List<Card>> createBatch(@PathVariable String deckId, @Valid @RequestBody Batch request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(cardService.createBatch(deckId, currentUserService.getCurrentUserId(), request.cards()));
    }

    @GetMapping
    @Operation(summary = "Получение списка карточек", description = "Эндпоинт возвращает список карточек в колоде. Вызывается клиентом при отображении карточек. Требуется JWT токен авторизации и доступ к колоде.")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Список карточек успешно получен"),
        @ApiResponse(responseCode = "401", description = "Пользователь не авторизован"),
        @ApiResponse(responseCode = "403", description = "Доступ запрещен"),
        @ApiResponse(responseCode = "404", description = "Колода не найдена")
    })
    @SecurityRequirement(name = "bearerAuth")
    @Parameter(description = "Идентификатор колоды")
    public List<Card> list(@PathVariable String deckId) {
        return cardService.list(deckId, currentUserService.getCurrentUserId());
    }

    @GetMapping("/{cardId}")
    @Operation(summary = "Получение информации о карточке", description = "Эндпоинт возвращает информацию о конкретной карточке по её идентификатору. Вызывается клиентом при открытии карточки. Требуется JWT токен авторизации и доступ к колоде.")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Информация о карточке успешно получена"),
        @ApiResponse(responseCode = "401", description = "Пользователь не авторизован"),
        @ApiResponse(responseCode = "403", description = "Доступ запрещен"),
        @ApiResponse(responseCode = "404", description = "Карточка или колода не найдены")
    })
    @SecurityRequirement(name = "bearerAuth")
    @Parameter(description = "Идентификатор колоды")
    @Parameter(description = "Идентификатор карточки")
    public Card get(@PathVariable String deckId, @PathVariable String cardId) {
        return cardService.get(deckId, cardId, currentUserService.getCurrentUserId());
    }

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
    @Parameter(description = "Идентификатор колоды")
    @Parameter(description = "Идентификатор карточки")
    public Card update(@PathVariable String deckId, @PathVariable String cardId, @Valid @RequestBody Card changes) {
        return cardService.update(deckId, cardId, currentUserService.getCurrentUserId(), changes);
    }

    @DeleteMapping("/{cardId}")
    @Operation(summary = "Удаление карточки", description = "Эндпоинт позволяет удалить карточку из колоды. Вызывается клиентом при удалении карточки. Требуется JWT токен авторизации и доступ к колоде.")
    @ApiResponses({
        @ApiResponse(responseCode = "204", description = "Карточка успешно удалена"),
        @ApiResponse(responseCode = "401", description = "Пользователь не авторизован"),
        @ApiResponse(responseCode = "403", description = "Доступ запрещен"),
        @ApiResponse(responseCode = "404", description = "Карточка или колода не найдены")
    })
    @SecurityRequirement(name = "bearerAuth")
    @Parameter(description = "Идентификатор колоды")
    @Parameter(description = "Идентификатор карточки")
    public ResponseEntity<Void> delete(@PathVariable String deckId, @PathVariable String cardId) {
        cardService.delete(deckId, cardId, currentUserService.getCurrentUserId());
        return ResponseEntity.noContent().build();
    }
}
