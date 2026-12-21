package org.tubalabs.canai.app.settings.appearance;

import lombok.Builder;

@Builder(toBuilder = true)
public record BoardAppearanceDbo(String background, String iconBase64) {
  public static final BoardAppearanceDbo DEFAULT = new BoardAppearanceDbo("", "");

  public BoardAppearanceDbo {
    if (!background.isEmpty() && !background.matches("#[0-9a-fA-F]{6}")) {
      throw new IllegalArgumentException("Choose a valid board background color.");
    }
    if (iconBase64.length() > 8192 || !iconBase64.matches("[A-Za-z0-9+/]*={0,2}")) {
      throw new IllegalArgumentException("Invalid tab image.");
    }
  }
}
