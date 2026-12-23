package org.tubalabs.canai.board;

/** Shared palette for board cards and category defaults. */
public enum CardColor implements CardTint {
  BLUE("#4285e0"), TEAL("#00aaa2"), GREEN("#66b33e"), YELLOW("#edc21c"),
  ORANGE("#f58630"), PINK("#e76399"), PURPLE("#9c6be3");

  private final String rgb;

  CardColor(String rgb) {
    this.rgb = rgb;
  }

  @Override
  public String rgb() {
    return rgb;
  }
}
