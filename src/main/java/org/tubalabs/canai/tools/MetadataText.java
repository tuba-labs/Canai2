package org.tubalabs.canai.tools;

/** Character validation for human-readable, single-line metadata. */
public final class MetadataText {
  private MetadataText() {
  }

  public static boolean singleLine(String value) {
    return value.codePoints().noneMatch(c -> Character.isISOControl(c)
        || c == 0x2028 || c == 0x2029 || Character.getType(c) == Character.SURROGATE);
  }
}
