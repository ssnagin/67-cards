package com.cards.bootstrap;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.Operation;
import io.swagger.v3.oas.models.PathItem;
import io.swagger.v3.oas.models.info.Contact;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.info.License;
import io.swagger.v3.oas.models.media.Content;
import io.swagger.v3.oas.models.media.MediaType;
import io.swagger.v3.oas.models.media.Schema;
import io.swagger.v3.oas.models.security.SecurityScheme;
import io.swagger.v3.oas.models.tags.Tag;
import org.springdoc.core.customizers.OpenApiCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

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

    /**
     * Создаёт корневой объект OpenAPI с метаданными API и схемами безопасности.
     *
     * @return описание OpenAPI с контактом, лицензией и схемами bearerAuth/playerToken
     */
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
     * @return результат выполнения операции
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

    /**
     * Дополняет схемы Spring Data Page и примеры тел запросов. Аннотации DTO
     * задают описания и примеры отдельных полей; этот проход собирает из них
     * цельный пример JSON-запроса и закрывает описаниями служебные Page-схемы,
     * которые springdoc генерирует автоматически.
     *
     * @return результат выполнения операции
     */
    @Bean
    @Order(Ordered.LOWEST_PRECEDENCE)
    public OpenApiCustomizer requestExamplesCustomizer() {
        return openApi -> {
            if (openApi.getComponents() == null || openApi.getComponents().getSchemas() == null) {
                return;
            }
            Map<String, Schema> schemas = openApi.getComponents().getSchemas();
            describeGeneratedPageSchemas(schemas);
            if (openApi.getPaths() == null) {
                return;
            }
            for (PathItem pathItem : openApi.getPaths().values()) {
                for (Operation operation : pathItem.readOperations()) {
                    if (operation.getParameters() != null) {
                        for (io.swagger.v3.oas.models.parameters.Parameter parameter : operation.getParameters()) {
                            boolean hasExample = parameter.getExample() != null
                                    || (parameter.getExamples() != null && !parameter.getExamples().isEmpty());
                            if (!hasExample && parameter.getSchema() != null) {
                                Object sample = sampleForSchema(parameter.getSchema(), schemas, new HashSet<>());
                                if (sample != null) {
                                    parameter.setExample(sample);
                                    if (parameter.getSchema().getExample() == null && isScalarSchema(parameter.getSchema())) {
                                        parameter.getSchema().setExample(sample);
                                    }
                                }
                            }
                        }
                    }
                    if (operation.getRequestBody() == null || operation.getRequestBody().getContent() == null) {
                        continue;
                    }
                    Content content = operation.getRequestBody().getContent();
                    for (MediaType media : content.values()) {
                        if (media.getSchema() == null) {
                            continue;
                        }
                        boolean hasExample = media.getExample() != null
                                || (media.getExamples() != null && !media.getExamples().isEmpty());
                        if (!hasExample) {
                            Object sample = sampleForSchema(media.getSchema(), schemas, new HashSet<>());
                            if (sample != null) {
                                media.setExample(sample);
                            }
                        }
                    }
                }
            }
        };
    }

    /**
     * Задаёт описания и примеры для автоматически сгенерированных схем Page Spring Data.
     *
     * @param schemas компоненты OpenAPI, которые нужно дополнить
     */
    @SuppressWarnings({"rawtypes", "unchecked"})
    private static void describeGeneratedPageSchemas(Map<String, Schema> schemas) {
        describeSchema(schemas, "PageDeck", "Страница списка колод текущего пользователя", Map.of(
                "totalPages", "Общее число страниц",
                "totalElements", "Общее число колод",
                "size", "Размер страницы",
                "number", "Номер текущей страницы (с 0)",
                "numberOfElements", "Число колод на текущей странице",
                "first", "Является ли страница первой",
                "last", "Является ли страница последней",
                "empty", "Пуста ли страница"), Map.of(
                "totalPages", 1, "totalElements", 1, "size", 10, "number", 0,
                "numberOfElements", 1, "first", true, "last", true, "empty", false));
        describeSchema(schemas, "Pageable", "Параметры постраничной выборки", Map.of(
                "page", "Номер страницы (начиная с 0)",
                "size", "Размер страницы",
                "sort", "Параметры сортировки"), Map.of("page", 0, "size", 10));
        describeSchema(schemas, "PageableObject", "Сведения о текущей постраничной выборке", Map.of(
                "offset", "Смещение от начала списка",
                "paged", "Включена ли постраничная выборка",
                "pageNumber", "Номер текущей страницы",
                "pageSize", "Размер страницы",
                "sort", "Параметры сортировки",
                "unpaged", "Выборка без пагинации"), Map.of(
                "offset", 0, "paged", true, "pageNumber", 0, "pageSize", 10, "unpaged", false));
        describeSchema(schemas, "SortObject", "Описание сортировки результатов", Map.of(
                "empty", "Пустая ли сортировка",
                "sorted", "Отсортированы ли результаты",
                "unsorted", "Не отсортированы ли результаты"), Map.of(
                "empty", false, "sorted", true, "unsorted", false));
        if (schemas.get("PageDeck") != null && schemas.get("PageDeck").getProperties() != null) {
            Map<String, Schema> props = schemas.get("PageDeck").getProperties();
            Map<String, String> extra = new LinkedHashMap<>();
            extra.put("content", "Колоды на текущей странице");
            extra.put("sort", "Параметры сортировки");
            extra.put("pageable", "Сведения о пагинации");
            for (Map.Entry<String, String> entry : extra.entrySet()) {
                Schema property = props.get(entry.getKey());
                if (property != null && property.getDescription() == null) {
                    property.setDescription(entry.getValue());
                }
            }
        }
    }

    /**
     * Заполняет описания и скалярные примеры свойств указанной схемы, не перезаписывая
     * значения, заданные аннотациями DTO.
     *
     * @param schemas компоненты OpenAPI
     * @param name имя схемы
     * @param description описание схемы
     * @param descriptions описания свойств по имени
     * @param examples примеры скалярных свойств по имени
     */
    @SuppressWarnings({"rawtypes", "unchecked"})
    private static void describeSchema(
            Map<String, Schema> schemas,
            String name,
            String description,
            Map<String, String> descriptions,
            Map<String, Object> examples
    ) {
        Schema schema = schemas.get(name);
        if (schema == null) {
            return;
        }
        if (schema.getDescription() == null) {
            schema.setDescription(description);
        }
        if (schema.getProperties() == null) {
            return;
        }
        Map<String, Schema> properties = schema.getProperties();
        for (Map.Entry<String, Schema> entry : properties.entrySet()) {
            String propertyName = entry.getKey();
            Schema property = entry.getValue();
            if (property == null) {
                continue;
            }
            if (property.getDescription() == null && descriptions.containsKey(propertyName)) {
                property.setDescription(descriptions.get(propertyName));
            }
            if (property.getExample() == null && examples.containsKey(propertyName)) {
                property.setExample(examples.get(propertyName));
            }
        }
    }

    /**
     * Строит пример значения по схеме: использует явный example из аннотаций,
     * разворачивает объекты и ссылки, а для коллекций берёт один элемент.
     * Для рекурсивных ссылок возвращает пустой объект, чтобы не зациклиться.
     *
     * @param schema схема значения
     * @param schemas компоненты OpenAPI для разрешения ссылок
     * @param stack имена схем в текущей ветке обхода
     * @return значение примера или {@code null}, если пример не удалось построить
     */
    private static Object sampleForSchema(Schema<?> schema, Map<String, Schema> schemas, Set<String> stack) {
        if (schema == null) {
            return null;
        }
        String ref = schema.get$ref();
        if (ref != null && ref.startsWith("#/components/schemas/")) {
            String name = ref.substring("#/components/schemas/".length());
            if (!stack.add(name)) {
                return new LinkedHashMap<>();
            }
            Object sample = sampleForSchema(schemas.get(name), schemas, stack);
            stack.remove(name);
            return sample;
        }
        if (schema.getExample() != null) {
            return coerceExample(schema.getExample(), schema);
        }
        Map<String, Schema> properties = schema.getProperties();
        if ((properties != null && !properties.isEmpty()) || "object".equals(schema.getType())) {
            Map<String, Object> sample = new LinkedHashMap<>();
            if (properties != null) {
                for (Map.Entry<String, Schema> entry : properties.entrySet()) {
                    Object value = sampleForSchema(entry.getValue(), schemas, stack);
                    if (value != null) {
                        sample.put(entry.getKey(), value);
                    }
                }
            }
            return sample;
        }
        if ("array".equals(schema.getType())) {
            Schema<?> item = schema.getItems();
            if (item == null) {
                return null;
            }
            Object one = sampleForSchema(item, schemas, stack);
            if (one == null) {
                return null;
            }
            List<Object> list = new ArrayList<>();
            list.add(one);
            return list;
        }
        String type = schema.getType();
        String format = schema.getFormat();
        if ("boolean".equals(type)) {
            return true;
        }
        if ("integer".equals(type)) {
            return 1;
        }
        if ("number".equals(type)) {
            return BigDecimal.ONE;
        }
        if ("string".equals(type)) {
            if ("uuid".equals(format)) {
                return "550e8400-e29b-41d4-a716-446655440000";
            }
            if ("date-time".equals(format)) {
                return "2026-12-21T12:00:00Z";
            }
            if ("binary".equals(format)) {
                return "example-file.bin";
            }
            return "Пример значения";
        }
        return null;
    }

    /**
     * Приводит строковый пример из аннотации к типу схемы OpenAPI.
     *
     * @param example исходное значение примера
     * @param schema схема, определяющая целевой тип
     * @return пример, приведённый к числу, булеву или строке
     */
    private static boolean isScalarSchema(Schema<?> schema) {
        String type = schema.getType();
        return "string".equals(type) || "integer".equals(type) || "number".equals(type) || "boolean".equals(type);
    }

    private static Object coerceExample(Object example, Schema<?> schema) {
        String type = schema.getType();
        if (example instanceof String value) {
            try {
                if ("integer".equals(type)) {
                    return Long.parseLong(value);
                }
                if ("number".equals(type)) {
                    return new BigDecimal(value);
                }
                if ("boolean".equals(type)) {
                    return Boolean.parseBoolean(value);
                }
            } catch (NumberFormatException ignored) {
                return value;
            }
        }
        return example;
    }
}
