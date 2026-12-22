package org.tubalabs.canai.http;

import jakarta.servlet.http.HttpSession;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.tubalabs.canai.app.deployment.AgentUpgrade;
import org.tubalabs.canai.app.deployment.AgentUpgrade.Status;

@RestController
@RequiredArgsConstructor
class AgentUpgradeController {
  private final AgentUpgrade upgrade;

  @GetMapping("/settings/agent")
  Status status() {
    return upgrade.status();
  }

  @PostMapping("/settings/agent")
  Status upgrade(@RequestParam(defaultValue = "") String settingsToken, @RequestParam UUID owner,
      HttpSession session) {
    FormToken.require(session, settingsToken, "Reload App settings before upgrading.");
    return upgrade.request(owner);
  }
}
