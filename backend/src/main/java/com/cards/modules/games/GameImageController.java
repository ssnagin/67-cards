package com.cards.modules.games;

import com.cards.commons.security.CurrentUserId;
import com.cards.commons.web.NotFoundException;
import com.cards.modules.media.ImageController;
import com.cards.modules.media.ImageStorage;
import com.cards.commons.web.GlobalExceptionHandler.ErrorResponse;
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
        return image(play.hostView(id, user.getCurrentUserId()), imageId);
    }

    @GetMapping("/lobby/{id}/game/images/{imageId}")
    public ResponseEntity<byte[]> guest(@PathVariable UUID id, @PathVariable UUID imageId,
        @RequestHeader(value = "X-Player-Token", required = false) String token) {
        return image(play.guestView(id, token), imageId);
    }

    private ResponseEntity<byte[]> image(PlayService.View view, UUID imageId) {
        var image = view.image();
        if (image == null || !image.id().equals(imageId)) throw new NotFoundException("Изображение недоступно");
        return ImageController.response(images.read(image.scope(), image.id()));
    }

    @ExceptionHandler(LobbyException.class)
    public ResponseEntity<ErrorResponse> error(LobbyException failure) {
        return ResponseEntity.status(failure.status()).body(new ErrorResponse(failure.getMessage()));
    }
}
