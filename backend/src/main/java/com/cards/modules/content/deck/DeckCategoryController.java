package com.cards.modules.content.deck;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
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

@RestController
@RequestMapping("/api/decks/{deckId}/categories")
@Tag(name = "Карточки и категории", description = "Управление категориями карточек в колоде: создание, просмотр, редактирование и удаление")
@RequiredArgsConstructor
public class DeckCategoryController {
    public record CategoryInput(@NotBlank @Size(max=200) String title) {}
    public record CategoryOrder(@jakarta.validation.constraints.NotNull List<String> ids) {}
    private final DeckCategoryRepository categories;
    private final CardRepository cards;
    private final AccessService access;
    private final DeckService decks;
    private final CurrentUserId user;
    private final DeckContentLock contentLock;
    private final MongoOperations mongo;

    @GetMapping 
    @Operation(summary = "Получение списка категорий", description = "Эндпоинт возвращает список категорий в колоде. Вызывается клиентом при отображении структуры коллекции. Требуется JWT токен авторизации и доступ к колоде.")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Список категорий успешно получен"),
        @ApiResponse(responseCode = "401", description = "Пользователь не авторизован"),
        @ApiResponse(responseCode = "403", description = "Доступ запрещен"),
        @ApiResponse(responseCode = "404", description = "Колода не найдена")
    })
    @SecurityRequirement(name = "bearerAuth")
    @Parameter(description = "Идентификатор колоды")
    public List<DeckCategory> list(@PathVariable String deckId) {
        var deck = access.getDeckForRead(deckId, user.getCurrentUserId());
        var result = new java.util.ArrayList<>(categories.findByDeckIdOrderByPositionAscIdAsc(deckId));
        if (deck.getCategoryOrder() != null) {
            var positions = new java.util.HashMap<String, Integer>();
            for (int i = 0; i < deck.getCategoryOrder().size(); i++) positions.put(deck.getCategoryOrder().get(i), i);
            result.sort(java.util.Comparator.comparingInt(category -> positions.getOrDefault(category.id(), Integer.MAX_VALUE)));
        }
        return result;
    }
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
    @Parameter(description = "Идентификатор колоды")
    @Transactional public DeckCategory create(@PathVariable String deckId, @Valid @RequestBody CategoryInput input) {
        contentLock.lock(deckId);
        var owner = user.getCurrentUserId();
        if (access.getDeckForWrite(deckId, owner).getType() != DeckType.JEOPARDY) throw new IllegalArgumentException("Категории доступны в коллекции «Своя игра»");
        int position = categories.findByDeckIdOrderByPositionAscIdAsc(deckId).stream().mapToInt(DeckCategory::position).max().orElse(-1) + 1;
        var result = categories.save(new DeckCategory(UUID.randomUUID().toString(), deckId, input.title().strip(), position));
        decks.recordCardEdit(deckId, owner);
        return result;
    }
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
    @Parameter(description = "Идентификатор колоды")
    @Parameter(description = "Идентификатор категории")
    @Transactional public DeckCategory rename(@PathVariable String deckId, @PathVariable String id, @Valid @RequestBody CategoryInput input) {
        contentLock.lock(deckId);
        var owner = user.getCurrentUserId(); access.getDeckForWrite(deckId, owner);
        var old = category(deckId, id);
        var result = categories.save(new DeckCategory(old.id(), deckId, input.title().strip(), old.position()));
        decks.recordCardEdit(deckId, owner);
        return result;
    }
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
    @Parameter(description = "Идентификатор колоды")
    @Transactional public List<DeckCategory> reorder(@PathVariable String deckId, @Valid @RequestBody CategoryOrder input) {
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
    @Parameter(description = "Идентификатор колоды")
    @Parameter(description = "Идентификатор категории")
    @Transactional public ResponseEntity<Void> delete(@PathVariable String deckId, @PathVariable String id) {
        contentLock.lock(deckId);
        var owner = user.getCurrentUserId(); access.getDeckForWrite(deckId, owner);
        var old = category(deckId, id);
        if (cards.findByDeckId(deckId).stream().anyMatch(card -> id.equals(card.getCategoryId()))) throw new IllegalArgumentException("Сначала переместите карточки из категории");
        categories.delete(old); decks.recordCardEdit(deckId, owner);
        return ResponseEntity.noContent().build();
    }
    private DeckCategory category(String deckId, String id) {
        return categories.findById(id).filter(value -> deckId.equals(value.deckId())).orElseThrow(() -> new NotFoundException("Категория не найдена"));
    }
}
