package com.cards.modules.media;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.Semaphore;
import com.cards.commons.web.NotFoundException;
import javax.imageio.ImageIO;
import javax.imageio.IIOException;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.multipart.MultipartFile;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.core.checksums.RequestChecksumCalculation;
import software.amazon.awssdk.core.checksums.ResponseChecksumValidation;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.S3Configuration;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.s3.model.S3Exception;

/**
 * Валидация изображений и частное объектное хранилище: ключи объекта
 * ограничивает областью вызывающей стороны ({@code scope}). Входной поток
 * проверяется по формату (только JPEG и PNG), размеру (до 10 МБ) и числу
 * пикселей (до 20 млн); затем изображение конвертируется во WebP внешним
 * процессом {@code cwebp} и сохраняется в S3-совместимое хранилище (Garage)
 * под случайным UUID. Одновременная обработка ограничена семафором на два
 * потока: при перегрузке запрос отклоняется с HTTP 429. Клиент S3 создаётся
 * лениво и переиспользуется до остановки приложения.
 *
 * <p>Image validation and private object storage. Keys are scoped by the caller.
 */
@Service
public class ImageStorage {
    private static final long MAX_BYTES = 10L * 1024 * 1024;
    private static final long MAX_PIXELS = 20_000_000L;
    private static final Semaphore ENCODERS = new Semaphore(2);
    private final String endpoint, bucket, accessKey, secretKey;
    private volatile S3Client sharedClient;

    /**
     * Сохраняет параметры подключения к объектному хранилищу. Проверка
     * учётных данных откладывается до первого фактического обращения.
     *
     * @param endpoint  адрес S3-совместимого хранилища
     * @param bucket    имя целевого бакета
     * @param accessKey ключ доступа; пустое значение приводит к ошибке конфигурации при первом обращении
     * @param secretKey секретный ключ доступа; пустое значение приводит к ошибке конфигурации при первом обращении
     */
    public ImageStorage(@Value("${app.storage.endpoint}") String endpoint,
                        @Value("${app.storage.bucket}") String bucket,
                        @Value("${app.storage.access-key}") String accessKey,
                        @Value("${app.storage.secret-key}") String secretKey) {
        this.endpoint = endpoint;
        this.bucket = bucket;
        this.accessKey = accessKey;
        this.secretKey = secretKey;
    }

    /**
     * Загружает изображение из multipart-файла: проверяет пустоту и размер,
     * занимает слот обработки и конвертирует файл в WebP перед записью.
     *
     * @param scope область ключей хранилища (ограничивает пространство имён вызывающей стороны)
     * @param file  загружаемый файл изображения
     * @return UUID сохранённого объекта в хранилище
     * @throws IllegalArgumentException если файл пуст или превышает 10 МБ
     * @throws ResponseStatusException  если все слоты обработки заняты (HTTP 429)
     * @throws IOException              при ошибке чтения файла, конвертации или записи в хранилище
     * @throws InterruptedException     если ожидание конвертера прервано
     */
    public UUID upload(String scope, MultipartFile file) throws IOException, InterruptedException {
        if (file.isEmpty() || file.getSize() > MAX_BYTES) throw new IllegalArgumentException("Размер изображения должен быть не больше 10 МБ");
        acquire();
        try {
            return process(scope, file.getBytes());
        }
        finally {
            ENCODERS.release();
        }
    }

    /**
     * Загружает изображение из байтового массива: занимает слот обработки
     * и конвертирует данные в WebP перед записью в хранилище.
     *
     * @param scope  область ключей хранилища
     * @param source байты исходного изображения
     * @return UUID сохранённого объекта в хранилище
     * @throws IllegalArgumentException если размер данных недопустим или формат не поддерживается
     * @throws ResponseStatusException  если все слоты обработки заняты (HTTP 429)
     * @throws IOException              при ошибке чтения, конвертации или записи в хранилище
     * @throws InterruptedException     если ожидание конвертера прервано
     */
    public UUID upload(String scope, byte[] source) throws IOException, InterruptedException {
        acquire();
        try { return process(scope, source); }
        finally { ENCODERS.release(); }
    }

    /**
     * Пытается немедленно занять слот обработки изображений; при отсутствии
     * свободного слота отклоняет запрос с HTTP 429, не блокируя вызывающий поток.
     */
    private void acquire() {
        if (!ENCODERS.tryAcquire()) throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, "Загрузка изображений занята. Повторите попытку.");
    }

    /**
     * Полный конвейер обработки изображения: валидация размера, проверка
     * формата (JPEG/PNG) и числа пикселей, чтение изображения, конвертация
     * во WebP процессом {@code cwebp} с таймаутом 30 секунд и загрузка в
     * хранилище. Временные файлы удаляются при любой ветке выполнения.
     *
     * @param scope  область ключей хранилища
     * @param source байты исходного изображения
     * @return UUID сохранённого объекта в хранилище
     * @throws IllegalArgumentException если данные не являются допустимым JPEG/PNG
     *                                  или превышают лимиты по размеру и пикселям
     * @throws IOException              при сбое чтения, конвертации или записи в хранилище
     * @throws InterruptedException     если ожидание завершения {@code cwebp} прервано
     */
    private UUID process(String scope, byte[] source) throws IOException, InterruptedException {
        if (source.length == 0 || source.length > MAX_BYTES) throw new IllegalArgumentException("Размер изображения должен быть не больше 10 МБ");
        BufferedImage image;
        try (ImageInputStream input = ImageIO.createImageInputStream(new ByteArrayInputStream(source))) {
            if (input == null) throw new IllegalArgumentException("Не удалось прочитать изображение");
            var readers = ImageIO.getImageReaders(input);
            if (!readers.hasNext()) throw new IllegalArgumentException("Поддерживаются изображения JPEG и PNG");
            ImageReader reader = readers.next();
            try {
                String format = reader.getFormatName();
                if (!format.equalsIgnoreCase("jpeg") && !format.equalsIgnoreCase("png")) throw new IllegalArgumentException("Поддерживаются изображения JPEG и PNG");
                reader.setInput(input, true, true);
                int width = reader.getWidth(0), height = reader.getHeight(0);
                if (width <= 0 || height <= 0 || (long) width * height > MAX_PIXELS) throw new IllegalArgumentException("Изображение слишком велико по размерам");
                try { image = reader.read(0); }
                catch (IIOException invalid) { throw new IllegalArgumentException("Изображение повреждено или не поддерживается", invalid); }
                if (image == null) throw new IllegalArgumentException("Не удалось прочитать изображение");
            } finally { reader.dispose(); }
        }
        Path png = Files.createTempFile("cards-image-", ".png");
        Path webp = Files.createTempFile("cards-image-", ".webp");
        try {
            ImageIO.write(image, "png", png.toFile());
            Process encoder = new ProcessBuilder("cwebp", "-quiet", "-q", "82", png.toString(), "-o", webp.toString())
                .redirectError(ProcessBuilder.Redirect.DISCARD).redirectOutput(ProcessBuilder.Redirect.DISCARD).start();
            if (!encoder.waitFor(Duration.ofSeconds(30).toMillis(), TimeUnit.MILLISECONDS)) {
                encoder.destroyForcibly();
                throw new IOException("Image conversion timed out");
            }
            if (encoder.exitValue() != 0) throw new IOException("Image conversion failed");
            UUID id = UUID.randomUUID();
            client().putObject(PutObjectRequest.builder().bucket(bucket).key(key(scope, id)).contentType("image/webp").build(), RequestBody.fromFile(webp));
            return id;
        } finally {
            Files.deleteIfExists(png);
            Files.deleteIfExists(webp);
        }
    }

    /**
     * Читает объект изображения из хранилища по области и идентификатору.
     *
     * @param scope область ключей хранилища
     * @param id    UUID изображения
     * @return байты WebP-изображения
     * @throws NotFoundException если объект с таким ключом отсутствует (404)
     */
    public byte[] read(String scope, UUID id) {
        try {
            return client().getObjectAsBytes(GetObjectRequest.builder().bucket(bucket).key(key(scope, id)).build()).asByteArray();
        } catch (S3Exception failure) {
            if (failure.statusCode() == 404) throw new NotFoundException("Изображение не найдено");
            throw failure;
        }
    }

    /**
     * Строит ключ объекта в хранилище: {@code <scope>/<id>.webp}.
     *
     * @param scope область ключей хранилища
     * @param id идентификатор игровой сессии
     * @return результат выполнения операции
     */
    private String key(String scope, UUID id) { return scope + "/" + id + ".webp"; }
    /**
     * Лениво создаёт и кэширует клиент S3 с path-style-доступом и отключённым
     * чанк-кодированием (требование совместимости с Garage).
     *
     * @return готовый к работе {@link S3Client}
     * @throws IllegalStateException если учётные данные хранилища не настроены
     */
    private synchronized S3Client client() {
        if (sharedClient != null) return sharedClient;
        if (accessKey.isBlank() || secretKey.isBlank()) throw new IllegalStateException("Garage credentials are not configured");
        sharedClient = S3Client.builder().endpointOverride(URI.create(endpoint)).region(Region.of("garage"))
            .credentialsProvider(StaticCredentialsProvider.create(AwsBasicCredentials.create(accessKey, secretKey)))
            .serviceConfiguration(S3Configuration.builder().pathStyleAccessEnabled(true).chunkedEncodingEnabled(false).build())
            .requestChecksumCalculation(RequestChecksumCalculation.WHEN_REQUIRED)
            .responseChecksumValidation(ResponseChecksumValidation.WHEN_REQUIRED).build();
        return sharedClient;
    }

    /** Закрывает клиент S3 при остановке приложения; повторный вызов безопасен. */
    @jakarta.annotation.PreDestroy
    public void close() { if (sharedClient != null) sharedClient.close(); }
}
