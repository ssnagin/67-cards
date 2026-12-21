package com.cards.modules.content.deck;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springdoc.core.annotations.ParameterObject;

import com.cards.commons.security.CurrentUserId;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;

/**
 * REST-контроллер колод: создание, просмотр, редактирование и удаление
 * коллекций карточек пользователя (эндпоинты /api/decks). Идентификатор
 * текущего пользователя берётся из JWT ({@link CurrentUserId}); права доступа
 * к колоде проверяются в {@link DeckService}.
 */
@RestController
@RequestMapping("/api/decks")
@Tag(name = "Колоды", description = "Управление колодами карточек: создание, просмотр, редактирование и удаление")
@RequiredArgsConstructor
public class DeckController {
    private final DeckService deckService;
    private final CurrentUserId currentUserService;

    /**
     * Создаёт новую колоду от имени текущего пользователя.
     *
     * @param request данные новой колоды (название, описание, режим игры)
     * @return ответ 201 с созданной колодой
     */
    @PostMapping
    @Operation(summary = "Создание новой колоды", description = "Эндпоинт позволяет создать новую колоду карточек. Вызывается клиентом при создании новой коллекции. Возвращает созданную колоду с присвоенным идентификатором. Требуется JWT токен авторизации.")
    @ApiResponses({
        @ApiResponse(responseCode = "201", description = "Колода успешно создана"),
        @ApiResponse(responseCode = "400", description = "Некорректные данные запроса"),
        @ApiResponse(responseCode = "401", description = "Пользователь не авторизован"),
        @ApiResponse(responseCode = "403", description = "Доступ запрещен")
    })
    @SecurityRequirement(name = "bearerAuth")
    @io.swagger.v3.oas.annotations.parameters.RequestBody(description = "Данные новой колоды (название, описание, режим игры)", required = true)
    public ResponseEntity<Deck> create(@Valid @RequestBody CreateDeckRequest request) {
        Deck deck = deckService.create(currentUserService.getCurrentUserId(), request);
        return ResponseEntity.status(HttpStatus.CREATED).body(deck);
    }

    /**
     * Возвращает постраничный список колод текущего пользователя.
     *
     * @param pageable параметры постраничной выборки (page, size, sort)
     * @return страница колод пользователя
     */
    @GetMapping
    @Operation(summary = "Получение списка колод пользователя", description = "Эндпоинт возвращает список колод, принадлежащих текущему пользователю. Вызывается клиентом для отображения коллекций. Поддерживает пагинацию. Требуется JWT токен авторизации.")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Список колод успешно получен"),
        @ApiResponse(responseCode = "401", description = "Пользователь не авторизован"),
        @ApiResponse(responseCode = "403", description = "Доступ запрещен")
    })
    @SecurityRequirement(name = "bearerAuth")
    public Page<Deck> listMine(@Parameter(description = "Параметры постраничной выборки (page, size, sort)", example = "page=0&size=20") @ParameterObject Pageable pageable) {
        return deckService.listMine(currentUserService.getCurrentUserId(), pageable);
    }

    /**
     * Возвращает информацию о колоде по её идентификатору.
     *
     * @param deckId идентификатор колоды
     * @return колода
     */
    @GetMapping("/{deckId}")
    @Operation(summary = "Получение информации о колоде", description = "Эндпоинт возвращает информацию о конкретной колоде по её идентификатору. Вызывается клиентом при открытии коллекции. Требуется JWT токен авторизации и доступ к колоде.")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Информация о колоде успешно получена"),
        @ApiResponse(responseCode = "401", description = "Пользователь не авторизован"),
        @ApiResponse(responseCode = "403", description = "Доступ запрещен"),
        @ApiResponse(responseCode = "404", description = "Колода не найдена")
    })
    @SecurityRequirement(name = "bearerAuth")
    public Deck get(@Parameter(description = "Идентификатор колоды", example = "665f1a2b3c4d5e6f7a8b9c0e") @PathVariable String deckId) {
        return deckService.get(deckId, currentUserService.getCurrentUserId());
    }

    /**
     * Обновляет название, описание и режим игры колоды.
     *
     * @param deckId идентификатор колоды
     * @param request новые значения полей колоды
     * @return обновлённая колода
     */
    @PutMapping("/{deckId}")
    @Operation(summary = "Обновление информации о колоде", description = "Эндпоинт позволяет обновить информацию о колоде. Вызывается клиентом при редактировании коллекции. Требуется JWT токен авторизации и доступ к колоде.")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Информация о колоде успешно обновлена"),
        @ApiResponse(responseCode = "400", description = "Некорректные данные запроса"),
        @ApiResponse(responseCode = "401", description = "Пользователь не авторизован"),
        @ApiResponse(responseCode = "403", description = "Доступ запрещен"),
        @ApiResponse(responseCode = "404", description = "Колода не найдена")
    })
    @SecurityRequirement(name = "bearerAuth")
    @io.swagger.v3.oas.annotations.parameters.RequestBody(description = "Новые значения полей колоды (название, описание, режим игры)", required = true)
    public Deck update(@Parameter(description = "Идентификатор колоды", example = "665f1a2b3c4d5e6f7a8b9c0e") @PathVariable String deckId, @Valid @RequestBody UpdateDeckRequest request) {
        return deckService.update(deckId, currentUserService.getCurrentUserId(), request);
    }

    /**
     * Изменяет название колоды.
     *
     * @param deckId идентификатор колоды
     * @param request новое название колоды
     * @return колода с обновлённым названием
     */
    @PatchMapping("/{deckId}/title")
    @Operation(summary = "Изменение названия колоды", description = "Эндпоинт позволяет изменить название колоды. Вызывается клиентом при редактировании названия коллекции. Требуется JWT токен авторизации и доступ к колоде.")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Название колоды успешно изменено"),
        @ApiResponse(responseCode = "400", description = "Некорректные данные запроса"),
        @ApiResponse(responseCode = "401", description = "Пользователь не авторизован"),
        @ApiResponse(responseCode = "403", description = "Доступ запрещен"),
        @ApiResponse(responseCode = "404", description = "Колода не найдена")
    })
    @SecurityRequirement(name = "bearerAuth")
    @io.swagger.v3.oas.annotations.parameters.RequestBody(description = "Новое название колоды", required = true)
    public Deck rename(@Parameter(description = "Идентификатор колоды", example = "665f1a2b3c4d5e6f7a8b9c0e") @PathVariable String deckId, @Valid @RequestBody RenameDeckRequest request) {
        return deckService.rename(deckId, currentUserService.getCurrentUserId(), request.title());
    }

    /**
     * Обновляет режим игры колоды.
     *
     * @param deckId идентификатор колоды
     * @param request новый режим игры колоды
     * @return колода с обновлённым режимом игры
     */
    @PatchMapping("/{deckId}/game-mode")
    @Operation(summary = "Обновление режима игры для колоды", description = "Эндпоинт позволяет изменить режим игры для колоды. Вызывается клиентом при настройке режима отображения коллекции. Требуется JWT токен авторизации и доступ к колоде.")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Режим игры успешно обновлён"),
        @ApiResponse(responseCode = "400", description = "Некорректные данные запроса"),
        @ApiResponse(responseCode = "401", description = "Пользователь не авторизован"),
        @ApiResponse(responseCode = "403", description = "Доступ запрещен"),
        @ApiResponse(responseCode = "404", description = "Колода не найдена")
    })
    @SecurityRequirement(name = "bearerAuth")
    @io.swagger.v3.oas.annotations.parameters.RequestBody(description = "Новый режим игры колоды", required = true)
    public Deck updateGameMode(@Parameter(description = "Идентификатор колоды", example = "665f1a2b3c4d5e6f7a8b9c0e") @PathVariable String deckId, @Valid @RequestBody GameModeRequest request) {
        return deckService.updateGameMode(deckId, currentUserService.getCurrentUserId(), request);
    }

    /**
     * Удаляет колоду вместе с её содержимым.
     *
     * @param deckId идентификатор удаляемой колоды
     * @return пустой ответ 204 No Content
     */
    @DeleteMapping("/{deckId}")
    @Operation(summary = "Удаление колоды", description = "Эндпоинт позволяет удалить колоду. Вызывается клиентом при удалении коллекции. Требуется JWT токен авторизации и доступ к колоде.")
    @ApiResponses({
        @ApiResponse(responseCode = "204", description = "Колода успешно удалена"),
        @ApiResponse(responseCode = "401", description = "Пользователь не авторизован"),
        @ApiResponse(responseCode = "403", description = "Доступ запрещен"),
        @ApiResponse(responseCode = "404", description = "Колода не найдена")
    })
    @SecurityRequirement(name = "bearerAuth")
    public ResponseEntity<Void> delete(@Parameter(description = "Идентификатор колоды", example = "665f1a2b3c4d5e6f7a8b9c0e") @PathVariable String deckId) {
        deckService.delete(deckId, currentUserService.getCurrentUserId());
        return ResponseEntity.noContent().build();
    }
}
