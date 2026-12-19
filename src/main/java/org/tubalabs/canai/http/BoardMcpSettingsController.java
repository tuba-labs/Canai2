package org.tubalabs.canai.http;

import jakarta.servlet.http.HttpSession;
import java.io.IOException;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.app.settings.BoardMcpInstallation;
import org.tubalabs.canai.app.settings.BoardMcpInstallation.Status;

@RestController
@RequestMapping("/r/{id}/settings/mcp")
@RequiredArgsConstructor
class BoardMcpSettingsController {
  private final BoardBaseService boards;
  private final BoardMcpInstallation installation;

  @GetMapping
  Status inspect(@PathVariable String id) throws IOException {
    return installation.inspect(board(id));
  }

  @PostMapping("/install")
  Status install(@PathVariable String id,
      @RequestParam(defaultValue = "") String settingsToken,
      @RequestParam(defaultValue = "") String testing,
      @RequestParam(defaultValue = "") String deployment,
      @RequestParam(defaultValue = "") String revision,
      HttpSession session) throws IOException {
    FormToken.require(session, settingsToken, "Reopen Board settings.");
    return installation.install(board(id), testing, deployment, revision);
  }

  private BoardBaseDbo board(String id) throws IOException {
    return boards.find(id).orElseThrow(
        () -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Unknown board"));
  }
}
