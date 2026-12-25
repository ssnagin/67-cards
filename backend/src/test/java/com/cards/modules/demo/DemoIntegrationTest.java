package com.cards.modules.demo;

import static org.assertj.core.api.Assertions.assertThat;

import com.cards.modules.games.engine.GameService;
import com.cards.support.AuthenticatedApiTest;
import java.net.URI;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.DeleteObjectRequest;

@EnabledIfEnvironmentVariable(named = "CARDS_TEST_GARAGE", matches = "true")
/**
 * Условный интеграционный тест демо-данных: при CARDS_TEST_GARAGE=true и включённом
 * демо-режиме проверяет создание опубликованной игры шести механик с изображениями.
 */
class DemoIntegrationTest extends AuthenticatedApiTest {
    @Autowired GameService games;

    /** Включает демо-режим и передаёт учётные данные Garage в тестовый Spring-контекст. */
    @DynamicPropertySource
    static void demoProperties(DynamicPropertyRegistry registry) {
        registry.add("app.demo.enabled", () -> "true");
        registry.add("app.demo.password", () -> "demo-test-password");
        registry.add("app.storage.access-key", () -> System.getenv("GARAGE_ACCESS_KEY"));
        registry.add("app.storage.secret-key", () -> System.getenv("GARAGE_SECRET_KEY"));
    }

    /** Проверяет состав этапов демо-игры, выбранный режим Jeopardy и наличие изображений, затем удаляет созданные объекты. */
    @Test void initializesPublishedGameWithImages() {
        var user = users.findByEmail("demo@example.invalid").orElseThrow();
        var ownerDecks = decks.findByOwnerId(user.getId());
        var events = games.list(user.getId());
        try {
            assertThat(ownerDecks).hasSize(1);
            assertThat(events).hasSize(1);
            assertThat(events.getFirst().publishedVersionId()).isNotNull();
            assertThat(events.getFirst().stages()).extracting(stage -> stage.type())
                .containsExactly("QUIZ", "MARKET", "JEOPARDY", "AUCTION", "ROULETTE", "CASE");
            assertThat(events.getFirst().stages().get(2).jeopardy().selectionMode()).isEqualTo("VOTE");
            assertThat(cards.findByDeckId(ownerDecks.getFirst().getId())).allMatch(card -> card.getImageId() != null).hasSize(2);
            assertThat(events.getFirst().stages().get(1).market().imageId()).isNotNull();
        } finally {
            try (var s3 = S3Client.builder().endpointOverride(URI.create("http://127.0.0.1:3900")).region(Region.of("garage"))
                .credentialsProvider(StaticCredentialsProvider.create(AwsBasicCredentials.create(System.getenv("GARAGE_ACCESS_KEY"), System.getenv("GARAGE_SECRET_KEY"))))
                .forcePathStyle(true).build()) {
                for (var deck : ownerDecks) for (var card : cards.findByDeckId(deck.getId())) if (card.getImageId() != null)
                    s3.deleteObject(DeleteObjectRequest.builder().bucket("cards-images").key("decks/" + deck.getId() + "/" + card.getImageId() + ".webp").build());
                for (var event : events) for (var stage : event.stages()) if (stage.market() != null && stage.market().imageId() != null)
                    s3.deleteObject(DeleteObjectRequest.builder().bucket("cards-images").key("events/" + event.id() + "/" + stage.market().imageId() + ".webp").build());
            }
        }
    }
}
