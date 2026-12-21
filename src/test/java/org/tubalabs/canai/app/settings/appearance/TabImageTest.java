package org.tubalabs.canai.app.settings.appearance;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.Base64;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class TabImageTest {
  @ParameterizedTest
  @ValueSource(strings = {"png", "jpeg"})
  void centersPixelsInASquarePng(String format) throws Exception {
    final BufferedImage source = new BufferedImage(120, 60, BufferedImage.TYPE_INT_RGB);
    final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
    ImageIO.write(source, format, bytes);
    final byte[] png = Base64.getDecoder().decode(TabImage.encode(bytes.toByteArray()));
    assertThat(png).startsWith((byte) 0x89, (byte) 'P', (byte) 'N', (byte) 'G');
    final BufferedImage result = ImageIO.read(new ByteArrayInputStream(png));
    assertThat(result.getWidth()).isEqualTo(32);
    assertThat(result.getHeight()).isEqualTo(32);
    assertThat(result.getRGB(16, 7)).isZero();
    assertThat(result.getRGB(16, 8)).isEqualTo(0xff000000);
  }

  @Test
  void refusesOversizedOrDamagedImages() throws Exception {
    final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
    ImageIO.write(new BufferedImage(2049, 1, BufferedImage.TYPE_INT_RGB), "png", bytes);
    assertThatThrownBy(() -> TabImage.encode(bytes.toByteArray()))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> TabImage.encode(new byte[] {(byte) 0x89, 'P'}))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> TabImage.encode(new byte[TabImage.MAX_BYTES + 1]))
        .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("2 MiB");
  }
}
