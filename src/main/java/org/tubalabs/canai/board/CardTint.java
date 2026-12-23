package org.tubalabs.canai.board;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;
import java.util.Arrays;
import java.util.Locale;
import java.util.Optional;

/** Category defaults also accept the palette names stored by earlier releases. */
public sealed interface CardTint permits CardColor, CardTint.Rgb {
  String rgb();

  @JsonCreator
  static CardTint parse(String value) {
    return value.startsWith("#") ? new Rgb(value) : CardColor.valueOf(value);
  }

  static Optional<CardTint> fromRgb(String value) {
    if (value.isEmpty()) {
      return Optional.empty();
    }
    final Rgb color = new Rgb(value);
    return Arrays.stream(CardColor.values()).filter(item -> item.rgb().equals(color.rgb()))
        .<CardTint>map(item -> item).findFirst().or(() -> Optional.of(color));
  }

  record Rgb(@JsonValue String rgb) implements CardTint {
    public Rgb {
      if (!rgb.matches("#[0-9a-fA-F]{6}")) {
        throw new IllegalArgumentException("Select an RGB color or No color.");
      }
      rgb = rgb.toLowerCase(Locale.ROOT);
    }

    @Override
    public String toString() {
      return rgb;
    }
  }
}
