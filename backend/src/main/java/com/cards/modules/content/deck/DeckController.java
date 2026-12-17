package com.cards.modules.content.deck;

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

import com.cards.commons.security.CurrentUserId;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;

@RestController
@RequestMapping("/api/decks")
@RequiredArgsConstructor
public class DeckController {
    private final DeckService deckService;
    private final CurrentUserId currentUserService;

    @PostMapping
    public ResponseEntity<Deck> create(@Valid @RequestBody CreateDeckRequest request) {
        Deck deck = deckService.create(currentUserService.getCurrentUserId(), request);
        return ResponseEntity.status(HttpStatus.CREATED).body(deck);
    }

    @GetMapping
    public Page<Deck> listMine(Pageable pageable) {
        return deckService.listMine(currentUserService.getCurrentUserId(), pageable);
    }

    @GetMapping("/{deckId}")
    public Deck get(@PathVariable String deckId) {
        return deckService.get(deckId, currentUserService.getCurrentUserId());
    }

    @PutMapping("/{deckId}")
    public Deck update(@PathVariable String deckId, @Valid @RequestBody UpdateDeckRequest request) {
        return deckService.update(deckId, currentUserService.getCurrentUserId(), request);
    }

    @PatchMapping("/{deckId}/title")
    public Deck rename(@PathVariable String deckId, @Valid @RequestBody RenameDeckRequest request) {
        return deckService.rename(deckId, currentUserService.getCurrentUserId(), request.title());
    }

    @PatchMapping("/{deckId}/game-mode")
    public Deck updateGameMode(@PathVariable String deckId, @Valid @RequestBody GameModeRequest request) {
        return deckService.updateGameMode(deckId, currentUserService.getCurrentUserId(), request);
    }

    @DeleteMapping("/{deckId}")
    public ResponseEntity<Void> delete(@PathVariable String deckId) {
        deckService.delete(deckId, currentUserService.getCurrentUserId());
        return ResponseEntity.noContent().build();
    }
}
