package com.cards.modules.content.deck;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.List;
import java.util.UUID;
import com.cards.commons.security.CurrentUserId;
import com.cards.commons.web.NotFoundException;
import com.cards.modules.content.access.AccessService;
import com.cards.modules.content.card.CardRepository;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.data.mongodb.core.MongoOperations;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Update;

/**
 * REST-контроллер категорий колоды: создание, просмотр, переименование,
 * перестановка порядка и удаление категорий (эндпоинты
 * /api/decks/{deckId}/categories). Категории доступны только в колодах
 * режима «Своя игра»; операции записи выполняются под блокировкой содержимого
 * колоды ({@link DeckContentLock}) и фиксируются как правка контента
 * ({@link DeckService#recordCardEdit}).
 */
@RestController
@RequestMapping("/api/decks/{deckId}/categories")
@Tag(name = "Карточки и категории", description = "Управление категориями карточек в колоде: создание, просмотр, редактирование и удаление")
@RequiredArgsConstructor
public class DeckCategoryController {
    /**
     * Тело запроса с названием категории.
     *
     * @param title новое название категории (не пустое, до 200 символов)
     */
@Schema(description = "Запрос на создание или переименование категории")
    public record CategoryInput(@Schema(description = "Название категории: непустое, максимум 200 символов", example = "Природные катастрофы") @NotBlank @Size(max=200) String title) {}
    /**
     * Тело запроса с новым порядком категорий колоды.
     *
     * @param ids идентификаторы всех категорий колоды в новом порядке
     */
@Schema(description = "Запрос нового порядка категорий колоды")
    public record CategoryOrder(@Schema(description = "Идентификаторы всех категорий колоды в новом порядке", example = "[\"550e8400-e29b-41d4-a716-446655440001\", \"550e8400-e29b-41d4-a716-446655440002\"]") @jakarta.validation.constraints.NotNull List<String> ids) {}
    private final DeckCategoryRepository categories;
    private final CardRepository cards;
    private final AccessService access;
    private final DeckService decks;
    private final CurrentUserId user;
    private final DeckContentLock contentLock;
    private final MongoOperations mongo;

    /**
     * Возвращает категории колоды, отсортированные по пользовательскому
     * порядку ({@code categoryOrder} колоды), иначе — по позиции и id.
     *
     * @param deckId идентификатор колоды
     * @return список категорий колоды
     */
    @GetMapping 
    @Operation(summary = "Получение списка категорий", description = "Эндпоинт возвращает список категорий в колоде. Вызывается клиентом при отображении структуры коллекции. Требуется JWT токен авторизации и доступ к колоде.")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Список категорий успешно получен"),
        @ApiResponse(responseCode = "401", description = "Пользователь не авторизован"),
        @ApiResponse(responseCode = "403", description = "Доступ запрещен"),
        @ApiResponse(responseCode = "404", description = "Колода не найдена")
    })
    @SecurityRequirement(name = "bearerAuth")
    public List<DeckCategory> list(@Parameter(description = "Идентификатор колоды", example = "665f1a2b3c4d5e6f7a8b9c0e") @PathVariable String deckId) {
        var deck = access.getDeckForRead(deckId, user.getCurrentUserId());
        var result = new java.util.ArrayList<>(categories.findByDeckIdOrderByPositionAscIdAsc(deckId));
        if (deck.getCategoryOrder() != null) {
            var positions = new java.util.HashMap<String, Integer>();
            for (int i = 0; i < deck.getCategoryOrder().size(); i++) positions.put(deck.getCategoryOrder().get(i), i);
            result.sort(java.util.Comparator.comparingInt(category -> positions.getOrDefault(category.id(), Integer.MAX_VALUE)));
        }
        return result;
    }
    /**
     * Создаёт категорию в колоде режима «Своя игра»; позиция добавляется
     * в конец списка. Фиксируется факт правки контента колоды.
     *
     * @param deckId идентификатор колоды
     * @param input название новой категории
     * @return созданная категория
     */
    @PostMapping 
    @Operation(summary = "Создание новой категории", description = "Эндпоинт позволяет создать новую категорию в колоде. Вызывается клиентом при добавлении новой группы карточек. Требуется JWT токен авторизации, доступ к колоде и режим 'Своя игра'.")
    @ApiResponses({
        @ApiResponse(responseCode = "201", description = "Категория успешно создана"),
        @ApiResponse(responseCode = "400", description = "Некорректные данные запроса или колода не в режиме 'Своя игра'"),
        @ApiResponse(responseCode = "401", description = "Пользователь не авторизован"),
        @ApiResponse(responseCode = "403", description = "Доступ запрещен"),
        @ApiResponse(responseCode = "404", description = "Колода не найдена")
    })
    @SecurityRequirement(name = "bearerAuth")
    @io.swagger.v3.oas.annotations.parameters.RequestBody(description = "Название новой категории", required = true)
    @Transactional public DeckCategory create(@Parameter(description = "Идентификатор колоды", example = "665f1a2b3c4d5e6f7a8b9c0e") @PathVariable String deckId, @Valid @RequestBody CategoryInput input) {
        contentLock.lock(deckId);
        var owner = user.getCurrentUserId();
        if (access.getDeckForWrite(deckId, owner).getType() != DeckType.JEOPARDY) throw new IllegalArgumentException("Категории доступны в коллекции «Своя игра»");
        int position = categories.findByDeckIdOrderByPositionAscIdAsc(deckId).stream().mapToInt(DeckCategory::position).max().orElse(-1) + 1;
        var result = categories.save(new DeckCategory(UUID.randomUUID().toString(), deckId, input.title().strip(), position));
        decks.recordCardEdit(deckId, owner);
        return result;
    }
    /**
     * Переименовывает категорию, сохраняя её позицию в списке.
     *
     * @param deckId идентификатор колоды
     * @param id идентификатор переименовываемой категории
     * @param input новое название категории
     * @return обновлённая категория
     */
    @PutMapping("/{id}") 
    @Operation(summary = "Обновление названия категории", description = "Эндпоинт позволяет изменить название категории. Вызывается клиентом при редактировании названия группы карточек. Требуется JWT токен авторизации и доступ к колоде.")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Название категории успешно обновлено"),
        @ApiResponse(responseCode = "400", description = "Некорректные данные запроса"),
        @ApiResponse(responseCode = "401", description = "Пользователь не авторизован"),
        @ApiResponse(responseCode = "403", description = "Доступ запрещен"),
        @ApiResponse(responseCode = "404", description = "Категория или колода не найдены")
    })
    @SecurityRequirement(name = "bearerAuth")
    @io.swagger.v3.oas.annotations.parameters.RequestBody(description = "Новое название категории", required = true)
    @Transactional public DeckCategory rename(@Parameter(description = "Идентификатор колоды", example = "665f1a2b3c4d5e6f7a8b9c0e") @PathVariable String deckId, @Parameter(description = "Идентификатор категории", example = "665f1a2b3c4d5e6f7a8b9c0e") @PathVariable String id, @Valid @RequestBody CategoryInput input) {
        contentLock.lock(deckId);
        var owner = user.getCurrentUserId(); access.getDeckForWrite(deckId, owner);
        var old = category(deckId, id);
        var result = categories.save(new DeckCategory(old.id(), deckId, input.title().strip(), old.position()));
        decks.recordCardEdit(deckId, owner);
        return result;
    }
    /**
     * Меняет порядок категорий колоды атомарным обновлением поля
     * {@code categoryOrder}; список id должен совпадать с текущим составом
     * категорий, иначе возвращается ошибка.
     *
     * @param deckId идентификатор колоды
     * @param input идентификаторы категорий в новом порядке
     * @return категории в новом порядке
     */
    @PutMapping("/order") 
    @Operation(summary = "Изменение порядка категорий", description = "Эндпоинт позволяет изменить порядок категорий в колоде. Вызывается клиентом при сортировке групп карточек. Требуется JWT токен авторизации и доступ к колоде.")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Порядок категорий успешно обновлён"),
        @ApiResponse(responseCode = "400", description = "Некорректные данные запроса или список категорий изменился"),
        @ApiResponse(responseCode = "401", description = "Пользователь не авторизован"),
        @ApiResponse(responseCode = "403", description = "Доступ запрещен"),
        @ApiResponse(responseCode = "404", description = "Колода не найдена")
    })
    @SecurityRequirement(name = "bearerAuth")
    @io.swagger.v3.oas.annotations.parameters.RequestBody(description = "Идентификаторы всех категорий колоды в новом порядке", required = true)
    @Transactional public List<DeckCategory> reorder(@Parameter(description = "Идентификатор колоды", example = "665f1a2b3c4d5e6f7a8b9c0e") @PathVariable String deckId, @Valid @RequestBody CategoryOrder input) {
        contentLock.lock(deckId);
        var owner = user.getCurrentUserId(); access.getDeckForWrite(deckId, owner);
        var existing = categories.findByDeckIdOrderByPositionAscIdAsc(deckId);
        if (input.ids().size() != existing.size() || new java.util.HashSet<>(input.ids()).size() != existing.size() || !input.ids().containsAll(existing.stream().map(DeckCategory::id).toList())) throw new IllegalArgumentException("Список категорий изменился. Обновите страницу");
        // A single atomic document update cannot leave a partially reordered category list.
        mongo.updateFirst(Query.query(Criteria.where("_id").is(deckId)), new Update().set("categoryOrder", input.ids()), Deck.class);
        decks.recordCardEdit(deckId, owner);
        var byId = existing.stream().collect(java.util.stream.Collectors.toMap(DeckCategory::id, x -> x));
        return input.ids().stream().map(byId::get).toList();
    }
    /**
     * Удаляет категорию из колоды; удаление запрещено, пока в категории
     * остаются карточки.
     *
     * @param deckId идентификатор колоды
     * @param id идентификатор удаляемой категории
     * @return пустой ответ 204 No Content
     */
    @DeleteMapping("/{id}") 
    @Operation(summary = "Удаление категории", description = "Эндпоинт позволяет удалить категорию из колоды. Вызывается клиентом при удалении группы карточек. Требуется JWT токен авторизации, доступ к колоде и отсутствие карточек в категории.")
    @ApiResponses({
        @ApiResponse(responseCode = "204", description = "Категория успешно удалена"),
        @ApiResponse(responseCode = "400", description = "Категория содержит карточки или некорректные данные"),
        @ApiResponse(responseCode = "401", description = "Пользователь не авторизован"),
        @ApiResponse(responseCode = "403", description = "Доступ запрещен"),
        @ApiResponse(responseCode = "404", description = "Категория или колода не найдены")
    })
    @SecurityRequirement(name = "bearerAuth")
    @Transactional public ResponseEntity<Void> delete(@Parameter(description = "Идентификатор колоды", example = "665f1a2b3c4d5e6f7a8b9c0e") @PathVariable String deckId, @Parameter(description = "Идентификатор категории", example = "665f1a2b3c4d5e6f7a8b9c0e") @PathVariable String id) {
        contentLock.lock(deckId);
        var owner = user.getCurrentUserId(); access.getDeckForWrite(deckId, owner);
        var old = category(deckId, id);
        if (cards.findByDeckId(deckId).stream().anyMatch(card -> id.equals(card.getCategoryId()))) throw new IllegalArgumentException("Сначала переместите карточки из категории");
        categories.delete(old); decks.recordCardEdit(deckId, owner);
        return ResponseEntity.noContent().build();
    }
    /**
     * Находит категорию и проверяет, что она принадлежит указанной колоде.
     *
     * @param deckId идентификатор колоды
     * @param id идентификатор категории
     * @return найденная категория
     * @throws NotFoundException если категория не найдена или принадлежит другой колоде
     */
    private DeckCategory category(String deckId, String id) {
        return categories.findById(id).filter(value -> deckId.equals(value.deckId())).orElseThrow(() -> new NotFoundException("Категория не найдена"));
    }
}
