package org.tubalabs.canai.integration.ai.codex;

public record CodexCliSettingsDbo(String codexExecutable, Integer runTimeoutSeconds) {
  public static final int DEFAULT_RUN_TIMEOUT_SECONDS = 3600;

  public CodexCliSettingsDbo {
    if (runTimeoutSeconds != null && runTimeoutSeconds < 1) {
      throw new IllegalArgumentException("Codex run timeout must be at least one second.");
    }
  }

  public CodexCliSettingsDbo(String codexExecutable) {
    this(codexExecutable, null);
  }
}
