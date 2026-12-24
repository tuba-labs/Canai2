package org.tubalabs.canai.app.settings;

import java.util.Objects;

public record ContextSettingsDbo(String repository, Detail detail, int tokens) {
  public enum Detail {
    OFF, FILES, MAXIMUM
  }

  public ContextSettingsDbo {
    Objects.requireNonNull(detail);
    if (tokens < 1) {
      throw new IllegalArgumentException("Enter a positive token limit.");
    }
  }

  public static ContextSettingsDbo defaults(String repository) {
    return new ContextSettingsDbo(repository, Detail.MAXIMUM, 64000);
  }
}
