package com.cards.modules.content.deck;

import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;

import org.redisson.api.RBucket;
import org.redisson.api.RedissonClient;
import org.redisson.api.bucket.CompareAndSetArgs;
import org.redisson.client.RedisException;
import org.redisson.client.codec.StringCodec;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Component;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

/**
 * Кэш первой страницы недавних колод пользователя в Redis (Redisson).
 * Ключ — {@code "cards:recent-decks:v1:" + ownerId}, TTL опубликованного снимка —
 * 10 минут; страница фиксирована: 10 записей, сортировка по {@code updatedAt}
 * (убывание) и {@code id} (возрастание). При промахе кэша один запрос занимает
 * маркер загрузки ({@code loading:<uuid>}, TTL 2 секунды) и публикует результат
 * через compare-and-set, чтобы инвалидация не была затёрта устаревшими данными;
 * остальные запросы возвращают собственную выборку без публикации. Инвалидация
 * удаляет ключ целиком. Ошибки Redis и сериализации логируются на уровне debug
 * и не прерывают обработку запроса.
 */
@Component
@RequiredArgsConstructor
@Slf4j
class RecentDecksCache {
    static final Pageable PAGE = PageRequest.of(0, 10,
        Sort.by(Sort.Order.desc("updatedAt"), Sort.Order.asc("id")));
    private static final Duration TTL = Duration.ofMinutes(10);
    private static final Duration LOAD_TIMEOUT = Duration.ofSeconds(2);
    private static final String LOADING = "loading:";

    private final RedissonClient redis;
    private final ObjectMapper json;

    /**
     * Возвращает первую страницу недавних колод: из кэша, если снимок валиден,
     * иначе выполняет загрузку через {@code load}. Публикация в кэш выполняется
     * только запросом, захватившим маркер загрузки, и только пока маркер не
     * инвалидирован (compare-and-set по ожидаемому маркеру).
     *
     * @param ownerId идентификатор пользователя-владельца колод
     * @param load    поставщик данных, загружающий страницу из источника
     * @return первая страница недавних колод пользователя
     */
    Page<Deck> getOrLoad(Long ownerId, Supplier<Page<Deck>> load) {
        RBucket<String> cache = bucket(ownerId);
        String marker = LOADING + UUID.randomUUID();
        boolean mayPublish = false;
        try {
            String value = cache.get();
            if (value == null) {
                mayPublish = cache.setIfAbsent(marker, LOAD_TIMEOUT);
            } else if (!value.startsWith(LOADING)) {
                Snapshot snapshot = json.readValue(value, Snapshot.class);
                return new PageImpl<>(snapshot.decks(), PAGE, snapshot.total());
            }
        } catch (RedisException | JacksonException failure) {
            log.debug("Could not read the recent collections cache for user {}", ownerId, failure);
        }

        Page<Deck> page = load.get();
        if (mayPublish) {
            try {
                String value = json.writeValueAsString(new Snapshot(page.getContent(), page.getTotalElements()));
                // Инвалидация удаляет маркер. Старый запрос не сможет вернуть устаревшие данные в кэш.
                cache.compareAndSet(CompareAndSetArgs.<String>expected(marker).set(value).timeToLive(TTL));
            } catch (RedisException | JacksonException failure) {
                log.debug("Could not fill the recent collections cache for user {}", ownerId, failure);
            }
        }
        return page;
    }

    /**
     * Инвалидирует кэш недавних колод пользователя, удаляя ключ целиком.
     * Вызывается при любых изменениях содержимого колод владельца.
     *
     * @param ownerId идентификатор пользователя-владельца колод
     */
    void invalidate(Long ownerId) {
        try {
            bucket(ownerId).delete();
        } catch (RedisException failure) {
            log.debug("Could not invalidate the recent collections cache for user {}", ownerId, failure);
        }
    }

    /**
     * Возвращает Redis-бакет снимка недавних колод пользователя.
     *
     * @param ownerId идентификатор владельца колод
     * @return бакет для чтения, записи и инвалидации снимка
     */
    private RBucket<String> bucket(Long ownerId) {
        return redis.getBucket("cards:recent-decks:v1:" + ownerId, StringCodec.INSTANCE);
    }

    /**
     * Сериализованный в Redis снимок первой страницы колод и общего числа записей.
     * Нужен, чтобы восстановить {@link Page} без повторного обращения к MongoDB.
     *
     * @param decks колоды первой страницы
     * @param total общее число колод владельца
     */
    private record Snapshot(List<Deck> decks, long total) {}
}
