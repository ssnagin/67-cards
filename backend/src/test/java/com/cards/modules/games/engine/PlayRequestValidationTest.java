package com.cards.modules.games.engine;

import com.cards.modules.games.api.*;

import jakarta.validation.Validation;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import com.cards.commons.security.CurrentUserId;
import com.cards.commons.web.GlobalExceptionHandler;
import org.springframework.http.MediaType;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.setup.MockMvcBuilders.standaloneSetup;
import static org.assertj.core.api.Assertions.assertThat;

class PlayRequestValidationTest {
    @Test
    void missingAndInvalidGameActionFieldsAreRejected() {
        try (var factory = Validation.buildDefaultValidatorFactory()) {
            var validator = factory.getValidator();
            assertThat(validator.validate(new PlayController.Choice(UUID.randomUUID(), null))).isNotEmpty();
            assertThat(validator.validate(new PlayController.Bet(UUID.randomUUID(), null, null, null))).hasSize(3);
            assertThat(validator.validate(new PlayController.Bet(UUID.randomUUID(), 2, -1L, -1L))).hasSize(3);
        }
    }

    @Test
    void missingDecisionDoesNotInvokeService() throws Exception {
        PlayService service = mock(PlayService.class);
        CurrentUserId user = mock(CurrentUserId.class);
        when(user.getCurrentUserId()).thenReturn(1L);
        var mvc = standaloneSetup(new PlayController(service, user)).setControllerAdvice(new GlobalExceptionHandler()).build();
        mvc.perform(post("/api/sessions/{id}/game/resolve", UUID.randomUUID())
            .contentType(MediaType.APPLICATION_JSON).content("{\"roundId\":\"" + UUID.randomUUID() + "\"}"))
            .andExpect(status().isBadRequest());
        verifyNoInteractions(service);
    }
}
