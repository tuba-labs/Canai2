package org.tubalabs.canai.http;

import jakarta.servlet.http.HttpSession;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.tubalabs.canai.app.deployment.TestDeployment;
import org.tubalabs.canai.app.deployment.TestDeployment.Status;

@RestController
@RequiredArgsConstructor
class TestDeploymentController {
  private final TestDeployment deployments;

  @PostMapping("/r/{id}/deploy")
  Status deploy(@PathVariable String id, @RequestParam(defaultValue = "") String ticketToken,
      HttpSession session) {
    FormToken.require(session, ticketToken, "Reload the board before deploying.");
    return deployments.request(id);
  }
}
