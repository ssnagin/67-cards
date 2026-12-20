package com.cards.modules.demo;

import java.awt.Color;
import java.io.ByteArrayInputStream;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class DemoIllustrationsTest {
    @Test
    void createsBothOriginalPngIllustrations() throws Exception {
        var space = ImageIO.read(new ByteArrayInputStream(DemoIllustrations.illustration(false)));
        var ocean = ImageIO.read(new ByteArrayInputStream(DemoIllustrations.illustration(true)));

        assertThat(space.getWidth()).isEqualTo(800);
        assertThat(space.getHeight()).isEqualTo(450);
        assertThat(ocean.getWidth()).isEqualTo(800);
        assertThat(ocean.getHeight()).isEqualTo(450);
        assertThat(space.getRGB(0, 0)).isEqualTo(new Color(24, 22, 65).getRGB());
        assertThat(ocean.getRGB(0, 0)).isEqualTo(new Color(18, 87, 130).getRGB());
    }
}
