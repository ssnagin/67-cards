package com.cards.modules.games.engine;

import com.cards.modules.games.model.play.*;

import com.cards.modules.games.cache.PublishedQuestionCache;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.redisson.api.RBucket;
import org.redisson.api.RedissonClient;
import org.redisson.client.RedisException;
import org.redisson.client.codec.StringCodec;
import tools.jackson.databind.json.JsonMapper;

/**
 * Тесты кэша опубликованного вопроса: попадание/промах, запись с TTL 10 минут
 * и деградация к загрузчику при отказе Redis.
 */
class PublishedQuestionCacheTest {
    /** Проверяет однократную загрузку, повторное чтение из кэша и fallback при исключениях Redis. */
    @Test
    void cachesPublishedContentAndFallsBackWhenRedisFails() {
        RedissonClient redis = mock(RedissonClient.class);
        @SuppressWarnings("unchecked") RBucket<String> bucket = mock(RBucket.class);
        UUID id = UUID.randomUUID();
        when(redis.<String>getBucket("cards:published-question:v1:" + id, StringCodec.INSTANCE)).thenReturn(bucket);
        JsonMapper json = new JsonMapper();
        var expected = new PublishedQuestionCache.Question("[]", List.of(new Option(0, "Ответ")), "SINGLE");
        var cache = new PublishedQuestionCache(redis, json);
        AtomicInteger loads = new AtomicInteger();
        java.util.function.Supplier<PublishedQuestionCache.Question> load = () -> { loads.incrementAndGet(); return expected; };

        when(bucket.get()).thenReturn(null, json.writeValueAsString(expected)).thenThrow(new RedisException("offline"));
        assertThat(cache.get(id, load)).isEqualTo(expected);
        verify(bucket).set(any(String.class), eq(Duration.ofMinutes(10)));
        assertThat(cache.get(id, load)).isEqualTo(expected);
        assertThat(loads.get()).isEqualTo(1);
        doThrow(new RedisException("offline")).when(bucket).set(any(String.class), any(Duration.class));
        assertThat(cache.get(id, load)).isEqualTo(expected);
        assertThat(loads.get()).isEqualTo(2);
    }
}
