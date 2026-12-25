package org.tubalabs.canai.board.hooks;

import java.util.Map;
import java.util.Objects;
import lombok.Builder;

@Builder(toBuilder = true)
public record BoardHookSettingsDbo(Map<TicketHook, Hook> commands,
                                   DeploymentSettingsDbo deployment, boolean hideDeployNow) {
  public BoardHookSettingsDbo(Map<TicketHook, Hook> commands) {
    this(commands, DeploymentSettingsDbo.OFF);
  }

  public BoardHookSettingsDbo(Map<TicketHook, Hook> commands, DeploymentSettingsDbo deployment) {
    this(commands, deployment, false);
  }

  public BoardHookSettingsDbo {
    deployment = Objects.requireNonNullElse(deployment, DeploymentSettingsDbo.OFF);
    commands = commands == null ? Map.of() : Map.copyOf(commands);
  }

  public record Hook(boolean enabled, String command) {
    public Hook {
      command = Objects.requireNonNullElse(command, "").strip();
    }
  }
}
