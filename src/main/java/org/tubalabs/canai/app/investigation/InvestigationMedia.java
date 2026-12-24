package org.tubalabs.canai.app.investigation;

import java.io.IOException;
import java.io.InputStream;
import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.MemoryCacheImageInputStream;
import lombok.extern.slf4j.Slf4j;
import org.tubalabs.canai.app.report.video.webm.WebmRecording;
import org.tubalabs.canai.integration.ai.HarnessMedia;
import org.tubalabs.canai.integration.ai.export.AttemptExports;

/** Verify the bounded snapshot, so collection never has to reopen the producer's file. */
@Slf4j
record InvestigationMedia(AttemptExports outputs, int maxBytes) implements HarnessMedia {
  @Override
  public void accept(String mimeType, InputStream content) {
    try {
      switch (mimeType) {
        case "image/png", "image/jpeg", "image/gif" -> {
          final String format = mimeType.substring("image/".length());
          outputs.register(format, mimeType, content, input -> verifyImage(input, format));
        }
        case "video/webm" -> outputs.register("webm", mimeType, content,
            input -> new WebmRecording().sanitize(input.readAllBytes()));
        default -> { }
      }
    } catch (final IOException | RuntimeException invalid) {
      log.debug("Skipped invalid or unavailable investigation media", invalid);
    }
  }

  private static void verifyImage(InputStream content, String format) throws IOException {
    final ImageReader reader = ImageIO.getImageReadersByFormatName(format).next();
    try (final MemoryCacheImageInputStream input = new MemoryCacheImageInputStream(content)) {
      reader.setInput(input, true, true);
      reader.addIIOReadWarningListener((source, warning) -> {
        throw new IllegalArgumentException("Malformed image.");
      });
      final int width = reader.getWidth(0);
      final int height = reader.getHeight(0);
      if (width < 1 || height < 1 || width > 8192 || height > 8192
          || (long) width * height > 12_000_000) {
        throw new IOException("Invalid image dimensions.");
      }
      reader.read(0);
    } finally {
      reader.dispose();
    }
  }
}
