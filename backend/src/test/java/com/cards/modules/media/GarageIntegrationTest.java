package com.cards.modules.media;

import static org.assertj.core.api.Assertions.assertThat;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.DeleteObjectRequest;

@EnabledIfEnvironmentVariable(named = "CARDS_TEST_GARAGE", matches = "true")
/**
 * Условный интеграционный тест Garage: включается только при CARDS_TEST_GARAGE=true
 * и проверяет загрузку PNG→WebP и чтение объекта из реального S3-совместимого хранилища.
 */
class GarageIntegrationTest {
    /** Загружает тестовое изображение, проверяет сигнатуру WebP и удаляет объект из Garage. */
    @Test void writesAndReadsWebpFromGarage() throws Exception {
        String access = System.getenv("GARAGE_ACCESS_KEY"), secret = System.getenv("GARAGE_SECRET_KEY");
        String endpoint = "http://127.0.0.1:3900", bucket = "cards-images", scope = "integration-test";
        var storage = new ImageStorage(endpoint, bucket, access, secret);
        var output = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(4, 4, BufferedImage.TYPE_INT_RGB), "png", output);
        var id = storage.upload(scope, output.toByteArray());
        try {
            byte[] result = storage.read(scope, id);
            assertThat(new String(result, 0, 4, StandardCharsets.US_ASCII)).isEqualTo("RIFF");
            assertThat(new String(result, 8, 4, StandardCharsets.US_ASCII)).isEqualTo("WEBP");
        } finally {
            try (var s3 = S3Client.builder().endpointOverride(URI.create(endpoint)).region(Region.of("garage"))
                .credentialsProvider(StaticCredentialsProvider.create(AwsBasicCredentials.create(access, secret))).forcePathStyle(true).build()) {
                s3.deleteObject(DeleteObjectRequest.builder().bucket(bucket).key(scope + "/" + id + ".webp").build());
            }
        }
    }
}
