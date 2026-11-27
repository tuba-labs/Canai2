package org.tubalabs.canai.integration.ai.codex;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.integration.path.PathTool;

@Component
@RequiredArgsConstructor
class CodexPathTool implements PathTool {
  private final CodexCli cli;

  @Override
  public String name() {
    return "codex";
  }

  @Override
  public boolean isAvailable() {
    return cli.available();
  }

  @Override
  public boolean isCritical() {
    return false;
  }
}
