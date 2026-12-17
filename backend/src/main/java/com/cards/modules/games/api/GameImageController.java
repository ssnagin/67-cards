package com.cards.modules.games.api;

import com.cards.modules.games.engine.*;

import com.cards.commons.security.CurrentUserId;
import com.cards.commons.web.GlobalExceptionHandler.ErrorResponse;
import com.cards.modules.media.ImageController;
import com.cards.modules.media.ImageStorage;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api")
@RequiredArgsConstructor
public class GameImageController {
    private final PlayService play;
    private final ImageStorage images;
    private final CurrentUserId user;

    @GetMapping("/sessions/{id}/game/images/{imageId}")
    public ResponseEntity<byte[]> host(@PathVariable UUID id, @PathVariable UUID imageId) {
        var image = play.hostImage(id, user.getCurrentUserId(), imageId);
        return ImageController.response(images.read(image.scope(), image.id()));
    }

    @GetMapping("/lobby/{id}/game/images/{imageId}")
    public ResponseEntity<byte[]> guest(@PathVariable UUID id, @PathVariable UUID imageId,
        @RequestHeader(value = "X-Player-Token", required = false) String token) {
        var image = play.guestImage(id, token, imageId);
        return ImageController.response(images.read(image.scope(), image.id()));
    }

    @ExceptionHandler(LobbyException.class)
    public ResponseEntity<ErrorResponse> error(LobbyException failure) {
        return ResponseEntity.status(failure.status()).body(new ErrorResponse(failure.getMessage()));
    }
}