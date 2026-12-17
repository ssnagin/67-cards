package com.cards.modules.content.access;

import com.cards.commons.web.NotFoundException;
import com.cards.modules.content.deck.Deck;
import com.cards.modules.content.deck.DeckRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.access.AccessDeniedException;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AccessServiceTest {
    @Mock
    private DeckRepository decks;
    @InjectMocks
    private AccessService access;

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void ownerCanReadAndWrite(boolean isPublic) {
        Deck deck = existingDeck(isPublic);

        assertThat(access.getDeckForRead("deck", 1L)).isSameAs(deck);
        assertThat(access.getDeckForWrite("deck", 1L)).isSameAs(deck);
    }

    @Test
    void anotherAccountCanOnlyReadPublicDeck() {
        Deck deck = existingDeck(true);

        assertThat(access.getDeckForRead("deck", 2L)).isSameAs(deck);
        assertThatThrownBy(() -> access.getDeckForWrite("deck", 2L)).isInstanceOf(AccessDeniedException.class);
    }

    @Test
    void anotherAccountCannotAccessPrivateDeck() {
        existingDeck(false);

        assertThatThrownBy(() -> access.getDeckForRead("deck", 2L)).isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> access.getDeckForWrite("deck", 2L)).isInstanceOf(AccessDeniedException.class);
    }

    @Test
    void missingDeckIsReportedForReadAndWrite() {
        when(decks.findById("missing")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> access.getDeckForRead("missing", 1L)).isInstanceOf(NotFoundException.class);
        assertThatThrownBy(() -> access.getDeckForWrite("missing", 1L)).isInstanceOf(NotFoundException.class);
    }

    private Deck existingDeck(boolean isPublic) {
        Deck deck = new Deck();
        deck.setOwnerId(1L);
        deck.setPublic(isPublic);
        when(decks.findById("deck")).thenReturn(Optional.of(deck));
        return deck;
    }
}
