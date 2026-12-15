package com.cards.modules.content.deck;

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

@RestController
@RequestMapping("/api/decks/{deckId}/categories")
@RequiredArgsConstructor
public class DeckCategoryController {
    public record CategoryInput(@NotBlank @Size(max=200) String title) {}
    public record CategoryOrder(@jakarta.validation.constraints.NotNull List<String> ids) {}
    private final DeckCategoryRepository categories;
    private final CardRepository cards;
    private final AccessService access;
    private final DeckService decks;
    private final CurrentUserId user;

    @GetMapping public List<DeckCategory> list(@PathVariable String deckId) {
        access.getDeckForRead(deckId, user.getCurrentUserId());
        return categories.findByDeckIdOrderByPositionAscIdAsc(deckId);
    }
    @PostMapping public DeckCategory create(@PathVariable String deckId, @Valid @RequestBody CategoryInput input) {
        var owner = user.getCurrentUserId();
        if (access.getDeckForWrite(deckId, owner).getType() != DeckType.JEOPARDY) throw new IllegalArgumentException("Категории доступны в коллекции «Своя игра»");
        int position = categories.findByDeckIdOrderByPositionAscIdAsc(deckId).stream().mapToInt(DeckCategory::position).max().orElse(-1) + 1;
        var result = categories.save(new DeckCategory(UUID.randomUUID().toString(), deckId, input.title().strip(), position));
        decks.recordCardEdit(deckId, owner);
        return result;
    }
    @PutMapping("/{id}") public DeckCategory rename(@PathVariable String deckId, @PathVariable String id, @Valid @RequestBody CategoryInput input) {
        var owner = user.getCurrentUserId(); access.getDeckForWrite(deckId, owner);
        var old = category(deckId, id);
        var result = categories.save(new DeckCategory(old.id(), deckId, input.title().strip(), old.position()));
        decks.recordCardEdit(deckId, owner);
        return result;
    }
    @PutMapping("/order") public List<DeckCategory> reorder(@PathVariable String deckId, @Valid @RequestBody CategoryOrder input) {
        var owner = user.getCurrentUserId(); access.getDeckForWrite(deckId, owner);
        var existing = categories.findByDeckIdOrderByPositionAscIdAsc(deckId);
        if (input.ids().size() != existing.size() || new java.util.HashSet<>(input.ids()).size() != existing.size() || !input.ids().containsAll(existing.stream().map(DeckCategory::id).toList())) throw new IllegalArgumentException("Список категорий изменился. Обновите страницу");
        var byId = existing.stream().collect(java.util.stream.Collectors.toMap(DeckCategory::id, x -> x));
        for (int i = 0; i < input.ids().size(); i++) { var old = byId.get(input.ids().get(i)); categories.save(new DeckCategory(old.id(), deckId, old.title(), i)); }
        decks.recordCardEdit(deckId, owner);
        return categories.findByDeckIdOrderByPositionAscIdAsc(deckId);
    }
    @DeleteMapping("/{id}") public ResponseEntity<Void> delete(@PathVariable String deckId, @PathVariable String id) {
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
