package com.cards.modules.games;

import com.cards.support.AuthenticatedApiTest;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Guest routes must reach room-token validation without requiring an account JWT. */
class JeopardyGuestSecurityTest extends AuthenticatedApiTest {
    @Test
    void guestRoutesAreAccessibleToRoomTokensWithoutAccountAuthentication() throws Exception {
        UUID room = UUID.randomUUID();
        UUID round = UUID.randomUUID();
        mvc.perform(get("/api/lobby/{id}/game/jeopardy", room)).andExpect(status().isNotFound());
        mvc.perform(post("/api/lobby/{id}/game/jeopardy/answer", room).contentType(MediaType.APPLICATION_JSON)
            .content("{\"roundId\":\"" + round + "\",\"option\":0}")).andExpect(status().isNotFound());
        // Readiness validates the player token before looking up the room.
        mvc.perform(post("/api/lobby/{id}/game/jeopardy/ready", room).contentType(MediaType.APPLICATION_JSON)
            .content("{\"roundId\":\"" + round + "\"}")).andExpect(status().isUnauthorized());
    }
}
