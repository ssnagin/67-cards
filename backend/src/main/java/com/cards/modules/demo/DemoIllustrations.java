package com.cards.modules.demo;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import javax.imageio.ImageIO;

/** Generate small original illustrations without fetching remote assets. */
final class DemoIllustrations {
    private DemoIllustrations() {
    }

    // Generate small original illustrations without fetching remote assets.
    static byte[] illustration(boolean ocean) throws IOException {
        var image = new BufferedImage(800, 450, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = image.createGraphics();
        try {
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setColor(ocean ? new Color(18, 87, 130) : new Color(24, 22, 65));
            g.fillRect(0, 0, 800, 450);
            g.setColor(ocean ? new Color(63, 180, 191) : new Color(234, 178, 101));
            g.fillOval(260, 85, 280, 280);
            g.setColor(ocean ? new Color(177, 229, 205) : new Color(247, 221, 175));
            if (ocean) {
                g.fillOval(300, 130, 130, 70);
                g.fillOval(395, 230, 90, 60);
            } else {
                g.rotate(-0.2, 400, 225);
                g.drawOval(175, 175, 450, 100);
                g.drawOval(170, 170, 460, 110);
            }
        } finally { g.dispose(); }
        var output = new ByteArrayOutputStream();
        ImageIO.write(image, "png", output);
        return output.toByteArray();
    }
}
