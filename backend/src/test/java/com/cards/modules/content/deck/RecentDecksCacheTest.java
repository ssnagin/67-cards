package com.cards.modules.content.deck;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.redisson.api.RBucket;
import org.redisson.api.RedissonClient;
import org.redisson.api.bucket.CompareAndSetParams;
import org.redisson.client.RedisConnectionException;
import org.redisson.client.codec.StringCodec;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class RecentDecksCacheTest {
    private final RedissonClient redis = mock(RedissonClient.class);
    @SuppressWarnings("unchecked")
    private final RBucket<String> bucket = mock(RBucket.class);
    private final RecentDecksCache cache = new RecentDecksCache(redis, new JsonMapper());
    private final AtomicReference<String> stored = new AtomicReference<>();

    @BeforeEach
    void useOwnerBucket() {
        when(redis.<String>getBucket("cards:recent-decks:v1:42", StringCodec.INSTANCE)).thenReturn(bucket);
    }

    @Test
    void servesCachedPageWithCollectionFieldsAndTotal() {
        modelRedisBucket();
        Page<Deck> source = page("Первая коллекция");
        cache.getOrLoad(42L, () -> source);

        Page<Deck> cached = cache.getOrLoad(42L, () -> {
            throw new AssertionError("Cache hit must not load MongoDB");
        });
        assertThat(cached.getTotalElements()).isEqualTo(12);
        assertThat(cached.getContent()).usingRecursiveComparison().isEqualTo(source.getContent());
    }

    @Test
    void invalidationDuringLoadPreventsPublishingAnOldPage() {
        modelRedisBucket();
        cache.getOrLoad(42L, () -> {
            cache.invalidate(42L);
            return page("Старое название");
        });

        assertThat(stored.get()).isNull();
        assertThat(cache.getOrLoad(42L, () -> page("Новое название")).getContent().getFirst().getTitle())
            .isEqualTo("Новое название");
    }

    @Test
    void readsFromMongoWhenRedisIsUnavailable() {
        when(bucket.get()).thenThrow(new RedisConnectionException("Redis unavailable"));
        Page<Deck> source = page("Коллекция");
        assertThat(cache.getOrLoad(42L, () -> source)).isSameAs(source);
    }

    private void modelRedisBucket() {
        when(bucket.get()).thenAnswer(call -> stored.get());
        when(bucket.setIfAbsent(anyString(), any(Duration.class)))
            .thenAnswer(call -> stored.compareAndSet(null, call.getArgument(0)));
        when(bucket.delete()).thenAnswer(call -> stored.getAndSet(null) != null);
        when(bucket.compareAndSet(any())).thenAnswer(call -> {
            CompareAndSetParams<String> change = call.getArgument(0);
            assertThat(change.getTimeToLive()).isEqualTo(Duration.ofMinutes(10));
            String previous = stored.getAndUpdate(current ->
                Objects.equals(current, change.getExpectedValue()) ? change.getNewValue() : current);
            return Objects.equals(previous, change.getExpectedValue());
        });
    }

    private Page<Deck> page(String title) {
        Deck deck = new Deck();
        deck.setId("deck-1");
        deck.setOwnerId(42L);
        deck.setTitle(title);
        deck.setPublic(true);
        deck.setType(DeckType.QUIZ);
        deck.setUpdatedAt(Instant.parse("2026-12-05T10:00:00Z"));
        return new PageImpl<>(List.of(deck), RecentDecksCache.PAGE, 12);
    }
}
