package org.tubalabs.canai.app.settings.appearance;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.Builder;

@Builder(toBuilder = true)
@JsonIgnoreProperties("background")
public record BoardAppearanceDbo(BoardTheme theme, String iconBase64, boolean autoHideNeedsInput,
                                 boolean autoHideRunning) {
  public static final BoardAppearanceDbo DEFAULT =
      new BoardAppearanceDbo(BoardTheme.HOME_BASE, "", false, false);

  public BoardAppearanceDbo {
    if (theme == null) {
      theme = BoardTheme.HOME_BASE;
    }
    if (iconBase64.length() > 8192 || !iconBase64.matches("[A-Za-z0-9+/]*={0,2}")) {
      throw new IllegalArgumentException("Invalid tab image.");
    }
  }
}
