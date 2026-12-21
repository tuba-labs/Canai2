package org.tubalabs.canai.app.report;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.List;
import javax.imageio.ImageIO;

/** One captioned Matrix image can show the whole set without extra timeline events. */
final class ScreenshotGrid {
  private static final int WIDTH = 800;
  private static final int HEIGHT = 600;
  private static final int GAP = 8;

  private ScreenshotGrid() {
  }

  static byte[] png(List<byte[]> images) throws IOException {
    if (images.size() == 1) {
      return images.getFirst();
    }
    final int rows = (images.size() + 1) / 2;
    final BufferedImage grid = new BufferedImage(WIDTH * 2 + GAP, HEIGHT * rows + GAP * (rows - 1),
        BufferedImage.TYPE_INT_RGB);
    final Graphics2D graphics = grid.createGraphics();
    try {
      graphics.setColor(Color.WHITE);
      graphics.fillRect(0, 0, grid.getWidth(), grid.getHeight());
      graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION,
          RenderingHints.VALUE_INTERPOLATION_BICUBIC);
      for (int index = 0; index < images.size(); index++) {
        final BufferedImage image = ImageIO.read(new ByteArrayInputStream(images.get(index)));
        final double scale = Math.min((double) WIDTH / image.getWidth(),
            (double) HEIGHT / image.getHeight());
        final int width = (int) Math.round(image.getWidth() * scale);
        final int height = (int) Math.round(image.getHeight() * scale);
        final int x = index % 2 * (WIDTH + GAP) + (WIDTH - width) / 2;
        final int y = index / 2 * (HEIGHT + GAP) + (HEIGHT - height) / 2;
        graphics.drawImage(image, x, y, width, height, null);
      }
    } finally {
      graphics.dispose();
    }
    final ByteArrayOutputStream output = new ByteArrayOutputStream();
    ImageIO.write(grid, "png", output);
    return output.toByteArray();
  }
}
