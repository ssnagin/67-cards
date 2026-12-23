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

/**
 * Тесты Redis-кэша недавних колод: попадание и промах, инвалидация во время загрузки и деградация без Redis.
 */
class RecentDecksCacheTest {
    private final RedissonClient redis = mock(RedissonClient.class);
    @SuppressWarnings("unchecked")
    private final RBucket<String> bucket = mock(RBucket.class);
    private final RecentDecksCache cache = new RecentDecksCache(redis, new JsonMapper());
    private final AtomicReference<String> stored = new AtomicReference<>();

    /** Проверяет сценарий: использование владелец бакет. */
    @BeforeEach
    void useOwnerBucket() {
      /** Проверяет сценарий: когда. */
        when(redis.<String>getBucket("cards:recent-decks:v1:42", StringCodec.INSTANCE)).thenReturn(bucket);
    }

    /** Проверяет сценарий: отдаёт кэшированная страница с коллекция поля и общий. */
    @Test
    void servesCachedPageWithCollectionFieldsAndTotal() {
      /** Проверяет сценарий: модель Redis бакет. */
        modelRedisBucket();
        Page<Deck> source = page("Первая коллекция");
        cache.getOrLoad(42L, () -> source);

        Page<Deck> cached = cache.getOrLoad(42L, () -> {
            /** Проверяет сценарий: Assertion Error. */
            throw new AssertionError("Cache hit must not load MongoDB");
        });
      /** Проверяет сценарий: проверяет что. */
        assertThat(cached.getTotalElements()).isEqualTo(12);
      /** Проверяет сценарий: проверяет что. */
        assertThat(cached.getContent()).usingRecursiveComparison().isEqualTo(source.getContent());
    }

    /** Проверяет сценарий: инвалидация во время загрузка предотвращает публикация один старый страница. */
    @Test
    void invalidationDuringLoadPreventsPublishingAnOldPage() {
      /** Проверяет сценарий: модель Redis бакет. */
        modelRedisBucket();
        cache.getOrLoad(42L, () -> {
            cache.invalidate(42L);
            /** Проверяет сценарий: страница. */
            return page("Старое название");
        });

      /** Проверяет сценарий: проверяет что. */
        assertThat(stored.get()).isNull();
      /** Проверяет сценарий: проверяет что. */
        assertThat(cache.getOrLoad(42L, () -> page("Новое название")).getContent().getFirst().getTitle())
            .isEqualTo("Новое название");
    }

    /** Проверяет сценарий: читает из Mongo когда Redis является недоступный. */
    @Test
    void readsFromMongoWhenRedisIsUnavailable() {
      /** Проверяет сценарий: когда. */
        when(bucket.get()).thenThrow(new RedisConnectionException("Redis unavailable"));
        Page<Deck> source = page("Коллекция");
      /** Проверяет сценарий: проверяет что. */
        assertThat(cache.getOrLoad(42L, () -> source)).isSameAs(source);
    }

    /** Проверяет сценарий: модель Redis бакет. */
    private void modelRedisBucket() {
      /** Проверяет сценарий: когда. */
        when(bucket.get()).thenAnswer(call -> stored.get());
      /** Проверяет сценарий: когда. */
        when(bucket.setIfAbsent(anyString(), any(Duration.class)))
            .thenAnswer(call -> stored.compareAndSet(null, call.getArgument(0)));
      /** Проверяет сценарий: когда. */
        when(bucket.delete()).thenAnswer(call -> stored.getAndSet(null) != null);
      /** Проверяет сценарий: когда. */
        when(bucket.compareAndSet(any())).thenAnswer(call -> {
            CompareAndSetParams<String> change = call.getArgument(0);
          /** Проверяет сценарий: проверяет что. */
            assertThat(change.getTimeToLive()).isEqualTo(Duration.ofMinutes(10));
            String previous = stored.getAndUpdate(current ->
                Objects.equals(current, change.getExpectedValue()) ? change.getNewValue() : current);
            return Objects.equals(previous, change.getExpectedValue());
        });
    }

    /** Проверяет сценарий: страница. */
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
