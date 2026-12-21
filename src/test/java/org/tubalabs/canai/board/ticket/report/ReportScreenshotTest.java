package org.tubalabs.canai.board.ticket.report;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ReportScreenshotTest {
  private final ImplementationReport.Image image =
      new ImplementationReport.Image("example.png", "Example");
  @TempDir
  Path root;

  @Test
  void rejectsMissingMalformedAndMislabeledFilesAndStripsTrailingBytes() throws IOException {
    final Path file = root.resolve(image.file());
    assertThatThrownBy(() -> ReportScreenshot.read(root, image)).isInstanceOf(IOException.class);
    Files.writeString(file, "private text");
    assertThatThrownBy(() -> ReportScreenshot.read(root, image)).isInstanceOf(IOException.class);
    final BufferedImage pixels = new BufferedImage(20, 10, BufferedImage.TYPE_INT_RGB);
    ImageIO.write(pixels, "jpeg", file.toFile());
    assertThatThrownBy(() -> ReportScreenshot.read(root, image)).isInstanceOf(IOException.class);
    ImageIO.write(pixels, "png", file.toFile());
    Files.writeString(file, "private suffix", StandardOpenOption.APPEND);
    final ReportScreenshot screenshot = ReportScreenshot.read(root, image);
    assertThat(new String(screenshot.content().readAllBytes(), StandardCharsets.ISO_8859_1))
        .doesNotContain("private suffix");
    assertThat(ImageIO.read(screenshot.content()).getWidth()).isEqualTo(20);
  }

  @Test
  void rejectsLinkedFilesAndDirectories() throws IOException {
    final Path output = Files.createDirectory(root.resolve("report"));
    final Path original = root.resolve(image.file());
    ImageIO.write(new BufferedImage(1, 1, BufferedImage.TYPE_INT_RGB), "png", original.toFile());
    final Path redirected = root.resolve("link");
    try {
      Files.createSymbolicLink(output.resolve(image.file()), original);
      Files.createSymbolicLink(redirected, root);
    } catch (final IOException | UnsupportedOperationException e) {
      assumeTrue(false, "Symlinks unavailable on this filesystem");
    }
    assertThatThrownBy(() -> ReportScreenshot.read(output, image)).isInstanceOf(IOException.class);
    assertThatThrownBy(() -> ReportScreenshot.read(redirected, image))
        .isInstanceOf(IOException.class);
  }
}
