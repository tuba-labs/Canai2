package org.tubalabs.canai.app.settings;

/** Defaults preserve the three incremental jobs on existing boards. */
public record DreamJobsDbo(boolean discover, boolean cleanUp, boolean organize,
                           boolean changesOnly) {
  public static final DreamJobsDbo DEFAULT = new DreamJobsDbo(true, true, true, true);

  public boolean empty() {
    return !discover && !cleanUp && !organize;
  }
}
