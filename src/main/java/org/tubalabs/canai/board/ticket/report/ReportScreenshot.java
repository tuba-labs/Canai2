package org.tubalabs.canai.board.ticket.report;

import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.MemoryCacheImageInputStream;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import org.tubalabs.canai.tools.RepositoryFiles;

/** Retain only decoded pixels. Metadata and trailing bytes never reach the public asset. */
@RequiredArgsConstructor(access = AccessLevel.PRIVATE)
public final class ReportScreenshot {
  private static final int MAX_BYTES = 10 * 1024 * 1024;
  private static final int MAX_PIXELS = 12_000_000;
  private final String filename;
  private final byte[] png;

  public String filename() {
    return filename;
  }

  public InputStream content() {
    return new ByteArrayInputStream(png);
  }

  public InputStream thumbnail() throws IOException {
    final BufferedImage image = ImageIO.read(content());
    final double scale = Math.min(480.0 / image.getWidth(), 320.0 / image.getHeight());
    if (scale >= 1) {
      return content();
    }
    final int width = Math.max(1, (int) (image.getWidth() * scale));
    final int height = Math.max(1, (int) (image.getHeight() * scale));
    final BufferedImage small = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
    final Graphics2D graphics = small.createGraphics();
    try {
      graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION,
          RenderingHints.VALUE_INTERPOLATION_BILINEAR);
      graphics.drawImage(image, 0, 0, width, height, null);
    } finally {
      graphics.dispose();
    }
    final ByteArrayOutputStream output = new ByteArrayOutputStream();
    ImageIO.write(small, "png", output);
    return new ByteArrayInputStream(output.toByteArray());
  }

  public static ReportScreenshot read(Path directory, ImplementationReport.Image image)
      throws IOException {
    final RepositoryFiles files = new RepositoryFiles(directory);
    final Path file = directory.resolve(image.file());
    if (files.fileAttributes(file).size() > MAX_BYTES
        || file.getFileSystem().supportedFileAttributeViews().contains("unix")
        && !Files.getAttribute(file, "unix:nlink", LinkOption.NOFOLLOW_LINKS).equals(1)) {
      throw new IOException("Expected a single regular screenshot of at most 10 MiB.");
    }
    try (final InputStream input = files.input(file)) {
      return new ReportScreenshot(image.file(), encode(input, image.file().endsWith(".png")));
    }
  }

  /** Board storage may have changed since import. Validate again before using a saved image. */
  public static byte[] readPng(InputStream input) throws IOException {
    return encode(input, true);
  }

  private static byte[] encode(InputStream source, boolean png) throws IOException {
    final byte[] bytes = source.readNBytes(MAX_BYTES + 1);
    if (bytes.length > MAX_BYTES) {
      throw new IOException("Screenshot exceeds 10 MiB.");
    }
    final ImageReader reader = ImageIO.getImageReadersByFormatName(png ? "png" : "jpeg").next();
    try (final MemoryCacheImageInputStream input =
        new MemoryCacheImageInputStream(new ByteArrayInputStream(bytes))) {
      reader.setInput(input, true, true);
      reader.addIIOReadWarningListener((decoder, warning) -> {
        throw new IllegalArgumentException("Malformed screenshot.");
      });
      final int width = reader.getWidth(0);
      final int height = reader.getHeight(0);
      if (width < 1 || height < 1 || width > 8192 || height > 8192
          || (long) width * height > MAX_PIXELS) {
        throw new IOException("Invalid screenshot dimensions.");
      }
      final BufferedImage pixels = reader.read(0);
      final ByteArrayOutputStream output = new ByteArrayOutputStream();
      ImageIO.write(pixels, "png", output);
      if (output.size() > MAX_BYTES) {
        throw new IOException("Encoded screenshot exceeds 10 MiB.");
      }
      return output.toByteArray();
    } catch (final RuntimeException e) {
      throw new IOException("Cannot decode screenshot.", e);
    } finally {
      reader.dispose();
    }
  }
}
