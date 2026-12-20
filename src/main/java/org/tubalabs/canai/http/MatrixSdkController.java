package org.tubalabs.canai.http;

import jakarta.servlet.http.HttpSession;
import java.io.IOException;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.app.notification.matrix.MatrixSdkInstallation;
import org.tubalabs.canai.app.notification.matrix.MatrixSdkInstallation.Status;

@RestController
@RequestMapping("/r/{id}/settings/notifications/matrix/sdk")
@RequiredArgsConstructor
final class MatrixSdkController {
  private final BoardBaseService boards;
  private final MatrixSdkInstallation installation;

  @GetMapping
  Status status(@PathVariable String id) throws IOException {
    requireBoard(id);
    return installation.status();
  }

  @PostMapping
  Status install(@PathVariable String id, @RequestParam(defaultValue = "") String settingsToken,
      @RequestParam UUID revision, HttpSession session) throws IOException {
    FormToken.require(session, settingsToken, "Reopen Publishing & notifications.");
    requireBoard(id);
    return installation.start(revision);
  }

  private void requireBoard(String id) throws IOException {
    if (boards.find(id).isEmpty()) {
      throw new ResponseStatusException(HttpStatus.NOT_FOUND);
    }
  }
}
