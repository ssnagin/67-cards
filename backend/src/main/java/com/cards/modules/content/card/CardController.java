package com.cards.modules.content.card;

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
@RequiredArgsConstructor
public class CardController {
    public record Batch(@NotEmpty @Size(max = 100) List<@NotNull @Valid Card> cards) {}
    private final CardService cardService;
    private final CurrentUserId currentUserService;

    @PostMapping
    public ResponseEntity<Card> create(@PathVariable String deckId, @Valid @RequestBody Card card) {
        Card saved = cardService.create(deckId, currentUserService.getCurrentUserId(), card);
        return ResponseEntity.status(HttpStatus.CREATED).body(saved);
    }

    @PostMapping("/batch")
    public ResponseEntity<List<Card>> createBatch(@PathVariable String deckId, @Valid @RequestBody Batch request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(cardService.createBatch(deckId, currentUserService.getCurrentUserId(), request.cards()));
    }

    @GetMapping
    public List<Card> list(@PathVariable String deckId) {
        return cardService.list(deckId, currentUserService.getCurrentUserId());
    }

    @GetMapping("/{cardId}")
    public Card get(@PathVariable String deckId, @PathVariable String cardId) {
        return cardService.get(deckId, cardId, currentUserService.getCurrentUserId());
    }

    @PutMapping("/{cardId}")
    public Card update(@PathVariable String deckId, @PathVariable String cardId, @Valid @RequestBody Card changes) {
        return cardService.update(deckId, cardId, currentUserService.getCurrentUserId(), changes);
    }

    @DeleteMapping("/{cardId}")
    public ResponseEntity<Void> delete(@PathVariable String deckId, @PathVariable String cardId) {
        cardService.delete(deckId, cardId, currentUserService.getCurrentUserId());
        return ResponseEntity.noContent().build();
    }
}
