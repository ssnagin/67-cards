package com.cards.modules.games.engine;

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
    void accountJoinRequiresAuthentication() throws Exception {
        String body = "{\"code\":\"123456\"}";
        String id = UUID.randomUUID().toString();
        String secret = java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(new byte[32]);
        mvc.perform(post("/api/sessions/join").header("X-Join-Request-Id", id).header("X-Join-Request-Secret", secret)
            .contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isUnauthorized());
        var user = createUser("lobby-" + UUID.randomUUID() + "@example.com", "Игрок");
        mvc.perform(post("/api/sessions/join").header("Authorization", bearer(user)).header("X-Join-Request-Id", id).header("X-Join-Request-Secret", secret)
            .contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isNotFound());
    }

    @Test
    void rouletteGuestEndpointsReachRoomValidationWithoutAccount() throws Exception {
        UUID room = UUID.randomUUID(); UUID round = UUID.randomUUID();
        mvc.perform(get("/api/lobby/{id}/game/roulette", room)).andExpect(status().isNotFound());
        mvc.perform(post("/api/lobby/{id}/game/roulette/bet", room).contentType(MediaType.APPLICATION_JSON)
            .content("{\"roundId\":\"" + round + "\",\"commandId\":\"" + UUID.randomUUID() + "\",\"kind\":\"RED\",\"amount\":1}")).andExpect(status().isNotFound());
    }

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
