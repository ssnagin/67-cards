package com.cards.modules.games.api;

import com.cards.modules.games.engine.*;

import com.cards.commons.security.CurrentUserId;
import com.cards.modules.media.MarketVideoStorage;
import java.io.IOException;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.core.io.InputStreamResource;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import com.cards.commons.web.GlobalExceptionHandler.ErrorResponse;

@RestController
@RequestMapping("/api")
@RequiredArgsConstructor
public class MarketVideoController {
    private final GameService games;
    private final PlayService play;
    private final MarketVideoStorage videos;
    private final CurrentUserId user;
    public record Upload(UUID id) {}

    @PostMapping(value = "/events/{eventId}/market-videos", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public Upload upload(@PathVariable UUID eventId, @RequestParam("file") MultipartFile file) throws IOException, InterruptedException {
        games.get(eventId, user.getCurrentUserId());
        return new Upload(videos.upload(eventId, file));
    }

    @GetMapping("/sessions/{id}/game/market/videos/{videoId}")
    public ResponseEntity<InputStreamResource> stream(@PathVariable UUID id, @PathVariable UUID videoId) {
        var video = play.marketVideo(id, user.getCurrentUserId(), videoId);
        var stream = videos.read(video.eventId(), video.videoId());
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).header("X-Content-Type-Options", "nosniff")
            .contentType(MediaType.parseMediaType("video/mp4")).contentLength(stream.response().contentLength())
            .body(new InputStreamResource(stream));
    }

    @ExceptionHandler(LobbyException.class)
    public ResponseEntity<ErrorResponse> error(LobbyException failure) {
        return ResponseEntity.status(failure.status()).cacheControl(CacheControl.noStore()).body(new ErrorResponse(failure.getMessage()));
    }
}
