package com.cards.modules.media;

import static org.junit.jupiter.api.Assertions.assertThrows;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;

/**
 * Тесты входной валидации ImageStorage: пустые, слишком большие и неподдерживаемые
 * файлы отклоняются до обращения к внешнему хранилищу и кодировщику.
 */
class ImageStorageTest {
    private final ImageStorage storage = new ImageStorage("http://localhost:3900", "test", "", "");

    /** Проверяет отказ для пустого входа, превышения 10 МБ и не-изображения (SVG). */
    @Test void rejectsEmptyOversizedAndUnsupportedFilesBeforeStorage() {
        assertThrows(IllegalArgumentException.class, () -> storage.upload("test", new byte[0]));
        assertThrows(IllegalArgumentException.class, () -> storage.upload("test", new byte[10 * 1024 * 1024 + 1]));
        assertThrows(IllegalArgumentException.class, () -> storage.upload("test", "<svg/>".getBytes()));
    }

    /** Проверяет отказ для корректного GIF-изображения, формат которого не входит в JPEG/PNG. */
    @Test void rejectsUnsupportedImageFormatEvenWhenItIsAnImage() throws Exception {
        var image = new BufferedImage(1, 1, BufferedImage.TYPE_INT_RGB);
        var output = new ByteArrayOutputStream();
        ImageIO.write(image, "gif", output);
        assertThrows(IllegalArgumentException.class, () -> storage.upload("test", output.toByteArray()));
    }
}
