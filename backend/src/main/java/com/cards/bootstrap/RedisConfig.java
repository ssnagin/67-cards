package com.cards.bootstrap;

import org.redisson.Redisson;
import org.redisson.api.RedissonClient;
import org.redisson.config.Config;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Конфигурация клиента Redis (Redisson).
 * Создаёт и настраивает {@link RedissonClient} для единственного сервера Redis,
 * читая адрес из application-свойств {@code app.redis.host} и {@code app.redis.port}.
 */
@Configuration(proxyBeanMethods = false)
public class RedisConfig {

    /**
     * Создаёт бин Redisson-клиента с заданными параметрами подключения.
     * Клиент завершает работу при уничтожении контекста Spring ({@code destroyMethod = "shutdown"}).
     *
     * @param host адрес сервера Redis из свойства {@code app.redis.host}
     * @param port порт сервера Redis из свойства {@code app.redis.port}
     * @return настроенный {@link RedissonClient} для единственного сервера
     */
    @Bean(destroyMethod = "shutdown")
    RedissonClient redissonClient(@Value("${app.redis.host}") String host, @Value("${app.redis.port}") int port) {

        Config config = new Config();

        config.setLazyInitialization(true);
        config.useSingleServer()
            .setAddress("redis://" + host + ":" + port)
            .setConnectTimeout(300)
            .setTimeout(300)
            .setRetryAttempts(0)
            .setConnectionMinimumIdleSize(1);
        return Redisson.create(config);

    }
}
