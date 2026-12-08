package org.tubalabs.canai.http;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.tubalabs.canai.app.startup.StartupChecks;

@Controller
@RequiredArgsConstructor
class StartupController {
  private final StartupChecks startup;

  @GetMapping("/setup")
  String setup(Model model) {
    model.addAttribute("checks", startup.status());
    return "setup";
  }
}
