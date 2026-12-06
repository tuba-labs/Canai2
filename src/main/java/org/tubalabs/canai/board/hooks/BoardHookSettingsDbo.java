package org.tubalabs.canai.board.hooks;

import java.util.Map;
import java.util.Objects;

public record BoardHookSettingsDbo(Map<TicketHook, Hook> commands) {
  public BoardHookSettingsDbo {
    commands = commands == null ? Map.of() : Map.copyOf(commands);
  }

  public record Hook(boolean enabled, String command) {
    public Hook {
      command = Objects.requireNonNullElse(command, "").strip();
    }
  }
}
