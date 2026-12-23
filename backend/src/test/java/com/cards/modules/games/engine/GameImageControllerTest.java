package com.cards.modules.games.engine;

import com.cards.modules.games.api.*;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.*;

import com.cards.commons.security.CurrentUserId;
import com.cards.commons.web.NotFoundException;
import com.cards.modules.media.ImageStorage;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/**
 * Тест контроллера изображений игры: недоступное изображение другого раунда
 * отклоняется до обращения к хранилищу.
 */
class GameImageControllerTest {
    /** Проверяет, что NotFoundException сервиса пробрасывается, а ImageStorage не вызывается. */
    @Test void guestCannotFetchAnImageOutsideTheCurrentRound() {
        var play = mock(PlayService.class);
        var storage = mock(ImageStorage.class);
        UUID session = UUID.randomUUID();
        UUID requested = UUID.randomUUID();
        when(play.guestImage(session, "token", requested)).thenThrow(new NotFoundException("Изображение недоступно"));
        var controller = new GameImageController(play, storage, mock(CurrentUserId.class));
        assertThrows(NotFoundException.class, () -> controller.guest(session, requested, "token"));
        verifyNoInteractions(storage);
    }
}
