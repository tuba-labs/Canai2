package org.tubalabs.canai.app.jobs;

import lombok.Getter;
import lombok.RequiredArgsConstructor;
import lombok.experimental.Accessors;

@Getter
@Accessors(fluent = true)
@RequiredArgsConstructor
public enum BoardJob {
  COMPATIBILITY("Repository instruction compatibility", "problems#compatibility", true),
  BRANCHES("Git branch access", "problems#branches", false),
  MCP("MCP configuration", "settings#codex-mcp", false),
  INTEGRITY("Ticket and knowledge integrity", "problems#board-issues", false),
  COVERAGE("Manual test hook coverage", "", false),
  DREAMING("Dreaming", "knowledge/proposals", true);

  private final String label;
  private final String link;
  private final boolean ai;
}
