package com.cards.modules.media;

import com.cards.commons.security.CurrentUserId;
import com.cards.modules.content.access.AccessService;
import com.cards.modules.games.engine.GameService;
import java.io.IOException;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api")
@RequiredArgsConstructor
public class ImageController {
    private final ImageStorage images;
    private final AccessService access;
    private final GameService games;
    private final CurrentUserId user;
    public record Upload(UUID id) {}

    @PostMapping(value = "/decks/{deckId}/images", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public Upload uploadDeck(@PathVariable String deckId, @RequestParam("file") MultipartFile file) throws IOException, InterruptedException {
        access.getDeckForWrite(deckId, user.getCurrentUserId());
        return new Upload(images.upload(deckScope(deckId), file));
    }

    @GetMapping("/decks/{deckId}/images/{imageId}")
    public ResponseEntity<byte[]> deckImage(@PathVariable String deckId, @PathVariable UUID imageId) {
        access.getDeckForRead(deckId, user.getCurrentUserId());
        return response(images.read(deckScope(deckId), imageId));
    }

    @PostMapping(value = "/events/{eventId}/images", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public Upload uploadEvent(@PathVariable UUID eventId, @RequestParam("file") MultipartFile file) throws IOException, InterruptedException {
        games.get(eventId, user.getCurrentUserId());
        return new Upload(images.upload(eventScope(eventId), file));
    }

    @GetMapping("/events/{eventId}/images/{imageId}")
    public ResponseEntity<byte[]> eventImage(@PathVariable UUID eventId, @PathVariable UUID imageId) {
        games.get(eventId, user.getCurrentUserId());
        return response(images.read(eventScope(eventId), imageId));
    }

    public static String deckScope(String id) {
        if (!id.matches("[a-fA-F0-9]{24}")) throw new IllegalArgumentException("Некорректный идентификатор коллекции");
        return "decks/" + id;
    }

    public static String eventScope(UUID id) { return "events/" + id; }

    public static ResponseEntity<byte[]> response(byte[] bytes) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).header("X-Content-Type-Options", "nosniff")
            .contentType(MediaType.parseMediaType("image/webp")).body(bytes);
    }
}
