package org.tubalabs.canai.app.report;

import static org.assertj.core.api.Assertions.assertThat;

import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.List;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;

class ScreenshotGridTest {
  @Test
  void showsAllFourImagesInPublicationOrder() throws IOException {
    final byte[] grid = ScreenshotGrid.png(List.of(pixel(Color.RED), pixel(Color.BLUE),
        pixel(Color.GREEN), pixel(Color.BLACK)));
    final BufferedImage result = ImageIO.read(new ByteArrayInputStream(grid));
    final int x = result.getWidth() / 4;
    final int y = result.getHeight() / 4;
    assertThat(result.getRGB(x, y)).isEqualTo(Color.RED.getRGB());
    assertThat(result.getRGB(3 * x, y)).isEqualTo(Color.BLUE.getRGB());
    assertThat(result.getRGB(x, 3 * y)).isEqualTo(Color.GREEN.getRGB());
    assertThat(result.getRGB(3 * x, 3 * y)).isEqualTo(Color.BLACK.getRGB());
  }

  private byte[] pixel(Color color) throws IOException {
    final BufferedImage input = new BufferedImage(1, 1, BufferedImage.TYPE_INT_RGB);
    input.setRGB(0, 0, color.getRGB());
    final ByteArrayOutputStream output = new ByteArrayOutputStream();
    ImageIO.write(input, "png", output);
    return output.toByteArray();
  }
}
