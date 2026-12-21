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

/**
 * Приём и хранение видео для рынков прогнозов в частном S3-совместимом
 * хранилище (Garage). Содержимое проверяется до записи: лимит 50 МБ,
 * контейнер MP4 и кодек H.264 подтверждаются {@code ffprobe}, длительность
 * ограничена диапазоном от 1 секунды до 5 минут; метаданные (длительность,
 * размер) фиксируются в {@code market_video_assets}. Одновременная загрузка
 * ограничена семафором на два потока: при перегрузке возвращается HTTP 429.
 *
 * <p>Private, bounded videos; content is read by ffprobe before it enters object storage.
 */
@Service
public class MarketVideoStorage {
    private static final long MAX_BYTES = 50L * 1024 * 1024;
    private static final Semaphore UPLOADS = new Semaphore(2);
    private final JdbcTemplate db;
    private final String endpoint, bucket, accessKey, secretKey;
    private S3Client client;

    /**
     * Сохраняет зависимости хранилища: шаблон для фиксации метаданных видео
     * и параметры подключения к S3-совместимому хранилищу. Проверка учётных
     * данных откладывается до первого фактического обращения.
     *
     * @param db        шаблон JdbcTemplate для записи метаданных в {@code market_video_assets}
     * @param endpoint  адрес S3-совместимого хранилища
     * @param bucket    имя целевого бакета
     * @param accessKey ключ доступа; пустое значение приводит к ошибке конфигурации при первом обращении
     * @param secretKey секретный ключ доступа; пустое значение приводит к ошибке конфигурации при первом обращении
     */
    public MarketVideoStorage(JdbcTemplate db, @Value("${app.storage.endpoint}") String endpoint,
            @Value("${app.storage.bucket}") String bucket, @Value("${app.storage.access-key}") String accessKey,
            @Value("${app.storage.secret-key}") String secretKey) {
        this.db = db; this.endpoint = endpoint; this.bucket = bucket; this.accessKey = accessKey; this.secretKey = secretKey;
    }

    /**
     * Загружает видео мероприятия: проверяет размер и лимит одновременных
     * загрузок, сохраняет файл во временный, проверяет его через
     * {@link #probe}, кладёт объект в хранилище и фиксирует метаданные
     * (длительность, размер) в {@code market_video_assets}. Временный файл
     * удаляется при любой ветке выполнения.
     *
     * @param event идентификатор мероприятия-владельца видео
     * @param file  загружаемый файл видео
     * @return UUID созданного видео-актива
     * @throws IllegalArgumentException если файл пуст, превышает 50 МБ или не проходит проверку формата
     * @throws ResponseStatusException  если все слоты загрузки заняты (HTTP 429)
     * @throws IOException              при ошибке записи файла, проверки или загрузки в хранилище
     * @throws InterruptedException     если ожидание {@code ffprobe} прервано
     */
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

    /**
     * Проверяет файл видео и определяет его длительность: сначала по заголовку
     * (контейнер MP4), затем через {@code ffprobe} с таймаутом 15 секунд
     * (кодек H.264, длительность от 1 секунды до 5 минут).
     *
     * @param path путь к временному файлу видео
     * @return длительность видео в миллисекундах, округлённая вверх
     * @throws IllegalArgumentException если контейнер, кодек или длительность не соответствуют требованиям
     * @throws IOException              если {@code ffprobe} не завершился в отведённое время
     * @throws InterruptedException     если ожидание {@code ffprobe} прервано
     */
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

    /**
     * Открывает поток чтения видео из хранилища.
     *
     * @param event идентификатор мероприятия-владельца видео
     * @param id    UUID видео
     * @return входной поток объекта S3 для последующей отдачи клиенту
     * @throws NotFoundException если объект с таким ключом отсутствует
     */
    public ResponseInputStream<GetObjectResponse> read(UUID event, UUID id) {
        try { return client().getObject(GetObjectRequest.builder().bucket(bucket).key(key(event, id)).build()); }
        catch (software.amazon.awssdk.services.s3.model.NoSuchKeyException ex) { throw new NotFoundException("Видео не найдено"); }
    }
    /**
     * Строит ключ объекта в хранилище: {@code events/<event>/videos/<id>.mp4}.
     *
     * @param event идентификатор события
     * @param id идентификатор игровой сессии
     * @return результат выполнения операции
     */
    private String key(UUID event, UUID id) { return "events/" + event + "/videos/" + id + ".mp4"; }
    /**
     * Лениво создаёт и кэширует клиент S3 с path-style-доступом и отключённым
     * чанк-кодированием (требование совместимости с Garage).
     *
     * @return готовый к работе {@link S3Client}
     * @throws IllegalStateException если учётные данные хранилища не настроены
     */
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
    /** Закрывает клиент S3 при остановке приложения; повторный вызов безопасен. */
    @jakarta.annotation.PreDestroy public void close() { if (client != null) client.close(); }
}
