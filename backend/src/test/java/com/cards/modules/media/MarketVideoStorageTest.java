package com.cards.modules.media;

import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;

/**
 * Тесты входной валидации MarketVideoStorage: пустой и не-MP4 файлы
 * отклоняются без обращения к базе данных и S3.
 */
class MarketVideoStorageTest {
    /** Проверяет отказ для пустого файла и файла с некорректным MP4-содержимым. */
    @Test
    void rejectsEmptyAndNonMp4ContentBeforeStorage() {
        JdbcTemplate db = mock(JdbcTemplate.class);
        var storage = new MarketVideoStorage(db, "http://localhost:3900", "cards-images", "", "");
        UUID event = UUID.randomUUID();
        var empty = new MockMultipartFile("file", "video.mp4", "video/mp4", new byte[0]);
        var fake = new MockMultipartFile("file", "video.mp4", "video/mp4", "not an mp4 file".getBytes());
        assertThatIllegalArgumentException().isThrownBy(() -> storage.upload(event, empty));
        assertThatIllegalArgumentException().isThrownBy(() -> storage.upload(event, fake));
        verifyNoInteractions(db);
    }
}
