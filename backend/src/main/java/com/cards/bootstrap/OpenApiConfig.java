package com.cards.bootstrap;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Contact;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.info.License;
import io.swagger.v3.oas.models.security.SecurityScheme;
import io.swagger.v3.oas.models.tags.Tag;
import org.springdoc.core.customizers.OpenApiCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Конфигурация OpenAPI/Swagger для backend 67 Cards.
 * Задаёт метаданные спецификации, схемы безопасности и единый порядок тегов.
 */
@Configuration
public class OpenApiConfig {

    private static final Map<String, String> CANONICAL_TAGS = new LinkedHashMap<>();

    static {
        CANONICAL_TAGS.put("Аутентификация", "Регистрация, вход, обновление и отзыв токенов");
        CANONICAL_TAGS.put("Профиль", "Получение, изменение и удаление профиля пользователя");
        CANONICAL_TAGS.put("Колоды", "Создание, изменение и публикация колод карточек");
        CANONICAL_TAGS.put("Карточки и категории", "Карточки, категории и порядок их отображения");
        CANONICAL_TAGS.put("Медиа", "Загрузка и выдача изображений и видео");
        CANONICAL_TAGS.put("Игры и события", "События, этапы и публикация игр");
        CANONICAL_TAGS.put("Лобби и сессии", "Открытие, управление и посещение лобби и сессий");
        CANONICAL_TAGS.put("Ход игры (ведущий)", "Управление ходом игры со стороны ведущего");
        CANONICAL_TAGS.put("Ход игры (игрок)", "Действия игрока в лобби и игровой сессии");
    }

    @Bean
    public OpenAPI customOpenAPI() {
        return new OpenAPI()
                .info(new Info()
                        .title("67 Cards API")
                        .version("0.0.1")
                        .description("REST API платформы викторин и интерактивных мероприятий 67 Cards")
                        .contact(new Contact()
                                .name("SSNagin")
                                .url("https://github.com/ssnagin"))
                        .license(new License()
                                .name("MIT")
                                .url("https://github.com/ssnagin/67-cards/blob/main/LICENSE")))
                .schemaRequirement("bearerAuth", new SecurityScheme()
                        .type(SecurityScheme.Type.HTTP)
                        .scheme("bearer")
                        .bearerFormat("JWT"))
                .schemaRequirement("playerToken", new SecurityScheme()
                        .type(SecurityScheme.Type.APIKEY)
                        .in(SecurityScheme.In.HEADER)
                        .name("X-Player-Token"));
    }

    /**
     * Убирает дубли тегов, которые springdoc собирает из @Tag на контроллерах,
     * и задаёт единый канонический список тегов спецификации.
     */
    @Bean
    public OpenApiCustomizer canonicalTagsCustomizer() {
        return openApi -> {
            List<Tag> tags = CANONICAL_TAGS.entrySet().stream()
                    .map(entry -> new Tag().name(entry.getKey()).description(entry.getValue()))
                    .toList();
            openApi.setTags(tags);
        };
    }
}
