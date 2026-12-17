package com.cards.modules.games.api;

import com.cards.modules.games.model.GameModels;

import com.cards.modules.games.engine.*;

import com.cards.commons.security.CurrentUserId;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/events")
@RequiredArgsConstructor
public class GameController {
    private final GameService games;
    private final CurrentUserId currentUser;

    @GetMapping
    public List<GameModels.Draft> list() {
        return games.list(currentUser.getCurrentUserId());
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(@PathVariable UUID id) { games.delete(id, currentUser.getCurrentUserId()); return ResponseEntity.noContent().build(); }

    @GetMapping("/{id}")
    public GameModels.Draft get(@PathVariable UUID id) {
        return games.get(id, currentUser.getCurrentUserId());
    }

    @PutMapping("/{id}")
    public GameModels.Draft save(@PathVariable UUID id, @Valid @RequestBody GameModels.SaveRequest request) {
        return games.save(id, currentUser.getCurrentUserId(), request);
    }

    @PostMapping("/{id}/publish")
    public GameModels.Draft publish(@PathVariable UUID id, @Valid @RequestBody GameModels.PublishRequest request) {
        return games.publish(id, currentUser.getCurrentUserId(), request.revision());
    }
}
