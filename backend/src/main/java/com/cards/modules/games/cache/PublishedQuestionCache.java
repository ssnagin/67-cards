package com.cards.modules.games.cache;

import com.cards.modules.games.model.play.Option;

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

/**
 * Кэш неизменяемого содержимого опубликованных вопросов в Redis (ключ
 * {@code cards:published-question:v1:<id>}, TTL 10 минут). Никогда не кэширует
 * ответы или состояние игроков: источником истины остаётся PostgreSQL, Redis —
 * лишь ускоритель. При недоступности Redis или повреждённой записи кэш молча
 * пропускается, игра продолжается за счёт источника данных.
 */
@Component
public class PublishedQuestionCache {
    /**
     * Кэшируемое содержимое опубликованного вопроса без ответов и состояния игроков.
     *
     * @param blocks JSON-представление блоков вопроса
     * @param options варианты ответа в порядке отображения
     * @param answerRule правило проверки ответа (ANY/ALL)
     */
    public record Question(String blocks, List<Option> options, String answerRule) {}
    private final RedissonClient redis;
    private final ObjectMapper json;

    /**
     * Создаёт кэш с заданными зависимостями.
     *
     * @param redis клиент Redisson для доступа к бакетам кэша
     * @param json  JSON-маппер для сериализации и десериализации {@link Question}
     */
    public PublishedQuestionCache(RedissonClient redis, ObjectMapper json) {
        this.redis = redis;
        this.json = json;
    }

    /**
     * Возвращает опубликованный вопрос: из кэша при попадании, иначе загружает его
     * через {@code load} и кладёт в кэш с TTL 10 минут. Ошибки Redis и разбора JSON
     * намеренно игнорируются — кэш не должен влиять на доступность игры.
     *
     * @param id   идентификатор опубликованного вопроса, часть ключа кэша
     * @param load загрузчик вопроса из авторитетного источника (БД) при промахе кэша
     * @return содержимое вопроса; никогда не {@code null}, если {@code load} вернул вопрос
     */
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
