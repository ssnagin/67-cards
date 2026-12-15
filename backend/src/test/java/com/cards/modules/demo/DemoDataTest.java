package com.cards.modules.demo;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.cards.modules.accounts.auth.AuthService;
import com.cards.modules.accounts.persistence.UserRepository;
import com.cards.modules.content.card.CardService;
import com.cards.modules.content.deck.DeckService;
import com.cards.modules.games.GameService;
import com.cards.modules.media.ImageStorage;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.jdbc.core.JdbcTemplate;

class DemoDataTest {
    @Test void existingAccountIsNeverChanged() {
        var users = mock(UserRepository.class);
        var auth = mock(AuthService.class);
        var decks = mock(DeckService.class);
        var cards = mock(CardService.class);
        var games = mock(GameService.class);
        when(users.existsByEmail("demo@example.invalid")).thenReturn(true);
        var demo = new DemoData(auth, users, decks, cards, games, mock(ImageStorage.class), mock(JdbcTemplate.class));
        ReflectionTestUtils.setField(demo, "password", "a-valid-password");

        try { demo.run(null); } catch (Exception failure) { throw new AssertionError(failure); }

        verifyNoInteractions(auth, decks, cards, games);
    }
}
