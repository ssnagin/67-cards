package com.cards.modules.games.cache;

import com.cards.modules.games.engine.PlayService;

import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;
import org.redisson.api.RedissonClient;
import org.redisson.client.RedisException;
import org.redisson.client.codec.StringCodec;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

/** Cache only immutable published question content, never answers or player state. */
@Component
public class PublishedQuestionCache {
    public record Question(String blocks, List<PlayService.Option> options, String answerRule) {}
    private final RedissonClient redis;
    private final ObjectMapper json;

    public PublishedQuestionCache(RedissonClient redis, ObjectMapper json) {
        this.redis = redis;
        this.json = json;
    }

    public Question get(UUID id, Supplier<Question> load) {
        var bucket = redis.<String>getBucket("cards:published-question:v1:" + id, StringCodec.INSTANCE);
        try {
            String value = bucket.get();
            if (value != null) return json.readValue(value, Question.class);
        } catch (RedisException | JacksonException ignored) {
            // PostgreSQL remains authoritative if Redis is unavailable or the entry is invalid.
        }
        Question question = load.get();
        try {
            bucket.set(json.writeValueAsString(question), Duration.ofMinutes(10));
        } catch (RedisException | JacksonException ignored) {
            // A cache write failure must not prevent the game from continuing.
        }
        return question;
    }
}
