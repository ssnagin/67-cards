package com.cards.bootstrap;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.info.Contact;
import io.swagger.v3.oas.models.info.License;
import io.swagger.v3.oas.models.security.SecurityScheme;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.tags.Tag;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.List;

@Configuration
public class OpenApiConfig {

    @Bean
    public OpenAPI customOpenAPI() {
        return new OpenAPI()
                .info(new Info()
                        .title("67 Cards API")
                        .version("0.0.1")
                        .description("API для приложения 67 Cards")
                        .contact(new Contact()
                                .name("SSNagin")
                                .url("https://github.com/ssnagin"))
                        .license(new License()
                                .name("MIT")
                                .url("https://github.com/ssnagin/67-cards/blob/main/LICENSE")))
                .tags(List.of(
                        new Tag().name("Аутентификация").description("Операции аутентификации"),
                        new Tag().name("Профиль").description("Операции профиля пользователя"),
                        new Tag().name("Колоды, карточки и категории").description("Операции с колодами, карточками и категориями"),
                        new Tag().name("Медиа").description("Операции с медиафайлами"),
                        new Tag().name("Игры и события").description("Операции с играми и событиями"),
                        new Tag().name("Лобби и сессии").description("Операции с лобби и игровыми сессиями"),
                        new Tag().name("Ход игры (ведущий)").description("Операции ведущего во время игры"),
                        new Tag().name("Ход игры (игрок)").description("Операции игрока во время игры"),
                        new Tag().name("Служебное").description("Служебные операции")))
                .schemaRequirement("bearerAuth", new SecurityScheme()
                        .type(SecurityScheme.Type.HTTP)
                        .scheme("bearer")
                        .bearerFormat("JWT"))
                .schemaRequirement("playerToken", new SecurityScheme()
                        .type(SecurityScheme.Type.APIKEY)
                        .in(SecurityScheme.In.HEADER)
                        .name("X-Player-Token"));
    }
}