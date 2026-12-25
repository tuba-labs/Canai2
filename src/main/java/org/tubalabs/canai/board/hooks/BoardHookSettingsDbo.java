package org.tubalabs.canai.board.hooks;

import java.net.URI;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import lombok.Builder;

@Builder(toBuilder = true)
public record BoardHookSettingsDbo(Map<TicketHook, Hook> commands,
                                   DeploymentSettingsDbo deployment, boolean hideDeployNow,
                                   String testUrl, boolean showOpenTest) {
  public BoardHookSettingsDbo(Map<TicketHook, Hook> commands, DeploymentSettingsDbo deployment,
      boolean hideDeployNow) {
    this(commands, deployment, hideDeployNow, "", false);
  }

  public BoardHookSettingsDbo(Map<TicketHook, Hook> commands) {
    this(commands, DeploymentSettingsDbo.OFF);
  }

  public BoardHookSettingsDbo(Map<TicketHook, Hook> commands, DeploymentSettingsDbo deployment) {
    this(commands, deployment, false);
  }

  public BoardHookSettingsDbo {
    testUrl = Objects.requireNonNullElse(testUrl, "").strip();
    deployment = Objects.requireNonNullElse(deployment, DeploymentSettingsDbo.OFF);
    commands = commands == null ? Map.of() : Map.copyOf(commands);
  }

  public Optional<URI> validTestUrl() {
    if (testUrl.isEmpty() || testUrl.length() > 512) {
      return Optional.empty();
    }
    try {
      final URI url = URI.create(testUrl);
      if (("http".equalsIgnoreCase(url.getScheme()) || "https".equalsIgnoreCase(url.getScheme()))
          && url.getHost() != null && url.getRawUserInfo() == null
          && url.getPort() != 0 && url.getPort() <= 65535) {
        return Optional.of(url);
      }
    } catch (final IllegalArgumentException invalid) {
      return Optional.empty();
    }
    return Optional.empty();
  }

  public record Hook(boolean enabled, String command) {
    public Hook {
      command = Objects.requireNonNullElse(command, "").strip();
    }
  }
}
