package org.tubalabs.canai.app.settings;

import java.util.Objects;
import lombok.Builder;

/** The legacy tokens key has always limited UTF-8 bytes. */
@Builder(toBuilder = true)
public record ContextSettingsDbo(String repository, Detail detail, int tokens,
                                 Integer warningBytes) {
  public static final int DEFAULT_BYTES = 192000;
  public static final int DEFAULT_WARNING = 96000;

  public enum Detail {
    OFF, FOLDERS, FILES, MAXIMUM
  }

  public ContextSettingsDbo(String repository, Detail detail, int tokens) {
    this(repository, detail, tokens, DEFAULT_WARNING);
  }

  public ContextSettingsDbo {
    Objects.requireNonNull(detail);
    warningBytes = warningBytes == null ? DEFAULT_WARNING : warningBytes;
    if (tokens < 1 || warningBytes < 1) {
      throw new IllegalArgumentException("Enter a positive byte limit.");
    }
  }

  public static ContextSettingsDbo defaults(String repository) {
    return new ContextSettingsDbo(repository, Detail.MAXIMUM, DEFAULT_BYTES);
  }
}
