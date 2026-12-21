package org.tubalabs.canai.app.settings.appearance;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

@Getter
@RequiredArgsConstructor
public enum BoardTheme {
  HOME_BASE("Home Base"),
  HAPPY("Happy"),
  MYSTERIOUS("Mysterious"),
  DOUBLE_HORSE("Double Horse"),
  MONKEYWRENCH("Monkeywrench"),
  INCOGNITO("Incognito"),
  HIGH_TIDE("High Tide"),
  BUBBLEGUM("Bubblegum"),
  PAPER_PLANE("Paper Plane"),
  FIREFLY("Firefly");

  private final String label;

  public static BoardTheme parse(String value) {
    try {
      return valueOf(value);
    } catch (final IllegalArgumentException e) {
      throw new IllegalArgumentException("Choose a listed board theme.", e);
    }
  }
}
