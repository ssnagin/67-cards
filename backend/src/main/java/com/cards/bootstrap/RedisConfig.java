package com.cards.bootstrap;

import org.redisson.Redisson;
import org.redisson.api.RedissonClient;
import org.redisson.config.Config;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
public class RedisConfig {
    @Bean(destroyMethod = "shutdown")
    RedissonClient redissonClient(@Value("${app.redis.host}") String host, @Value("${app.redis.port}") int port) {
        Config config = new Config();
        // Redis обслуживает восстанавливаемые данные. Подключение откладывается до первой операции.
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
