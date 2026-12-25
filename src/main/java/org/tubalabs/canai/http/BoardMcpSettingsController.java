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
import org.tubalabs.canai.app.board.activity.BoardActivity;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.app.settings.BoardMcpInstallation.Status;
import org.tubalabs.canai.app.settings.BoardMcpStatus;
import org.tubalabs.canai.http.mcp.BoardTools;
import org.tubalabs.canai.integration.git.GitMcpInstallation.State;

@RestController
@RequestMapping("/r/{id}/settings/mcp")
@RequiredArgsConstructor
class BoardMcpSettingsController {
  private final BoardBaseService boards;
  private final BoardMcpStatus installation;
  private final BoardTools tools;
  private final BoardActivity activity;

  @GetMapping
  Status inspect(@PathVariable String id, @RequestParam(defaultValue = "false") boolean cached)
      throws IOException {
    final BoardBaseDbo board = board(id);
    return cached ? installation.cached(board) : installation.inspect(board);
  }

  @GetMapping("/tools")
  BoardTools.Catalog catalog(@PathVariable String id) throws IOException {
    return tools.catalog(board(id));
  }

  @PostMapping("/install")
  Status install(@PathVariable String id,
      @RequestParam(defaultValue = "") String settingsToken,
      @RequestParam(defaultValue = "") String testing,
      @RequestParam(defaultValue = "") String revision,
      HttpSession session) throws IOException {
    FormToken.require(session, settingsToken, "Reopen Board settings.");
    final Status result = installation.install(board(id), testing, revision);
    if (result.result().state() == State.CURRENT) {
      activity.written(id);
    }
    return result;
  }

  private BoardBaseDbo board(String id) throws IOException {
    return boards.find(id).orElseThrow(
        () -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Unknown board"));
  }
}
