package com.cards.modules.games;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.*;

import com.cards.commons.security.CurrentUserId;
import com.cards.commons.web.NotFoundException;
import com.cards.modules.media.ImageStorage;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class GameImageControllerTest {
    @Test void guestCannotFetchAnImageOutsideTheCurrentRound() {
        var play = mock(PlayService.class);
        var storage = mock(ImageStorage.class);
        var view = mock(PlayService.View.class);
        UUID session = UUID.randomUUID();
        UUID actual = UUID.randomUUID();
        when(play.guestView(session, "token")).thenReturn(view);
        when(view.image()).thenReturn(new PlayService.ImageRef("events/" + UUID.randomUUID(), actual));
        var controller = new GameImageController(play, storage, mock(CurrentUserId.class));
        assertThrows(NotFoundException.class, () -> controller.guest(session, UUID.randomUUID(), "token"));
        verifyNoInteractions(storage);
    }
}
