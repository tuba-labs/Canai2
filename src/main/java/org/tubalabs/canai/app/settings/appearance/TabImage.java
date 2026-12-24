package org.tubalabs.canai.app.settings.appearance;

import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Base64;
import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.MemoryCacheImageInputStream;
import org.tubalabs.canai.board.InvalidSetting;

final class TabImage {
  static final int MAX_BYTES = 2 * 1024 * 1024;
  private static final int SIZE = 32;

  private TabImage() {
  }

  static String encode(byte[] bytes) {
    if (bytes.length > MAX_BYTES) {
      throw new InvalidSetting("tabImage", "Choose a tab image up to 2 MiB.");
    }
    try (final MemoryCacheImageInputStream input =
        new MemoryCacheImageInputStream(new ByteArrayInputStream(bytes))) {
      final int signature = input.readUnsignedShort();
      input.seek(0);
      final String format = switch (signature) {
        case 0x8950 -> "png";
        case 0xffd8 -> "jpeg";
        default -> throw new IOException("Unsupported image format.");
      };
      final ImageReader reader = ImageIO.getImageReadersByFormatName(format).next();
      try {
        reader.setInput(input, true, true);
        reader.addIIOReadWarningListener((decoder, warning) -> {
          throw new IllegalArgumentException("Malformed image.");
        });
        final int width = reader.getWidth(0);
        final int height = reader.getHeight(0);
        if (width < 1 || height < 1 || width > 2048 || height > 2048) {
          throw new IOException("Invalid image dimensions.");
        }
        return thumbnail(reader.read(0));
      } finally {
        reader.dispose();
      }
    } catch (final IOException | RuntimeException e) {
      throw new InvalidSetting("tabImage",
          "Choose a valid PNG or JPEG up to 2048 × 2048 pixels.", e);
    }
  }

  private static String thumbnail(BufferedImage source) throws IOException {
    final BufferedImage icon = new BufferedImage(SIZE, SIZE, BufferedImage.TYPE_INT_ARGB);
    final double scale = (double) SIZE / Math.max(source.getWidth(), source.getHeight());
    final int width = Math.max(1, (int) Math.round(source.getWidth() * scale));
    final int height = Math.max(1, (int) Math.round(source.getHeight() * scale));
    final Graphics2D graphics = icon.createGraphics();
    try {
      graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION,
          RenderingHints.VALUE_INTERPOLATION_BICUBIC);
      graphics.drawImage(source, (SIZE - width) / 2, (SIZE - height) / 2, width, height, null);
    } finally {
      graphics.dispose();
    }
    final ByteArrayOutputStream output = new ByteArrayOutputStream();
    ImageIO.write(icon, "png", output);
    return Base64.getEncoder().encodeToString(output.toByteArray());
  }
}
