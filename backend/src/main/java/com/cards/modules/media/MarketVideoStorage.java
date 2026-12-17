package com.cards.modules.media;

import com.cards.commons.web.NotFoundException;
import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.core.ResponseInputStream;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.core.checksums.RequestChecksumCalculation;
import software.amazon.awssdk.core.checksums.ResponseChecksumValidation;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.S3Configuration;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.GetObjectResponse;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;

/** Private, bounded videos; content is read by ffprobe before it enters object storage. */
@Service
public class MarketVideoStorage {
    private static final long MAX_BYTES = 50L * 1024 * 1024;
    private static final Semaphore UPLOADS = new Semaphore(2);
    private final JdbcTemplate db;
    private final String endpoint, bucket, accessKey, secretKey;
    private S3Client client;

    public MarketVideoStorage(JdbcTemplate db, @Value("${app.storage.endpoint}") String endpoint,
            @Value("${app.storage.bucket}") String bucket, @Value("${app.storage.access-key}") String accessKey,
            @Value("${app.storage.secret-key}") String secretKey) {
        this.db = db; this.endpoint = endpoint; this.bucket = bucket; this.accessKey = accessKey; this.secretKey = secretKey;
    }

    public UUID upload(UUID event, MultipartFile file) throws IOException, InterruptedException {
        if (file.isEmpty() || file.getSize() > MAX_BYTES) throw new IllegalArgumentException("Размер видео должен быть не больше 50 МБ");
        if (!UPLOADS.tryAcquire()) throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, "Загрузка видео занята. Повторите попытку.");
        Path temp = null;
        try {
            temp = Files.createTempFile("cards-video-", ".mp4");
            file.transferTo(temp);
            int duration = probe(temp);
            UUID id = UUID.randomUUID();
            client().putObject(PutObjectRequest.builder().bucket(bucket).key(key(event, id)).contentType("video/mp4").build(), RequestBody.fromFile(temp));
            db.update("INSERT INTO market_video_assets(id,event_id,duration_ms,size_bytes) VALUES (?,?,?,?)", id, event, duration, file.getSize());
            return id;
        } finally {
            if (temp != null) Files.deleteIfExists(temp);
            UPLOADS.release();
        }
    }

    private int probe(Path path) throws IOException, InterruptedException {
        byte[] header = new byte[12];
        try (var input = Files.newInputStream(path)) {
            if (input.readNBytes(header, 0, header.length) != header.length || header[4] != 'f' || header[5] != 't' || header[6] != 'y' || header[7] != 'p')
                throw new IllegalArgumentException("Поддерживается видео MP4 с кодеком H.264");
        }
        Process probe = new ProcessBuilder("ffprobe", "-v", "error", "-protocol_whitelist", "file,pipe", "-select_streams", "v:0", "-show_entries", "stream=codec_name:format=duration", "-of", "default=noprint_wrappers=1", path.toString())
            .redirectError(ProcessBuilder.Redirect.DISCARD).start();
        if (!probe.waitFor(Duration.ofSeconds(15).toMillis(), TimeUnit.MILLISECONDS)) { probe.destroyForcibly(); throw new IOException("Проверка видео заняла слишком много времени"); }
        String metadata = new String(probe.getInputStream().readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
        if (probe.exitValue() != 0 || !metadata.lines().anyMatch("codec_name=h264"::equals)) throw new IllegalArgumentException("Поддерживается видео MP4 с кодеком H.264");
        try {
            double seconds = metadata.lines().filter(line -> line.startsWith("duration=")).map(line -> Double.parseDouble(line.substring(9))).findFirst().orElseThrow();
            if (!Double.isFinite(seconds) || seconds < 1 || seconds > 300) throw new IllegalArgumentException("Длительность видео должна быть от 1 секунды до 5 минут");
            return (int) Math.ceil(seconds * 1000);
        } catch (NumberFormatException | java.util.NoSuchElementException ex) { throw new IllegalArgumentException("Не удалось определить длительность видео", ex); }
    }

    public ResponseInputStream<GetObjectResponse> read(UUID event, UUID id) {
        try { return client().getObject(GetObjectRequest.builder().bucket(bucket).key(key(event, id)).build()); }
        catch (software.amazon.awssdk.services.s3.model.NoSuchKeyException ex) { throw new NotFoundException("Видео не найдено"); }
    }
    private String key(UUID event, UUID id) { return "events/" + event + "/videos/" + id + ".mp4"; }
    private synchronized S3Client client() {
        if (client == null) {
            if (accessKey.isBlank() || secretKey.isBlank()) throw new IllegalStateException("Garage credentials are not configured");
            client = S3Client.builder().endpointOverride(URI.create(endpoint)).region(Region.of("garage"))
                .credentialsProvider(StaticCredentialsProvider.create(AwsBasicCredentials.create(accessKey, secretKey)))
                .serviceConfiguration(S3Configuration.builder().pathStyleAccessEnabled(true).chunkedEncodingEnabled(false).build())
                .requestChecksumCalculation(RequestChecksumCalculation.WHEN_REQUIRED).responseChecksumValidation(ResponseChecksumValidation.WHEN_REQUIRED).build();
        }
        return client;
    }
    @jakarta.annotation.PreDestroy public void close() { if (client != null) client.close(); }
}
