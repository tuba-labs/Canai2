package org.tubalabs.canai.http;

import jakarta.servlet.http.HttpSession;
import java.io.IOException;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.util.WebUtils;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.app.report.site.Homepage;
import org.tubalabs.canai.integration.github.GitHubAppException;
import org.tubalabs.canai.integration.github.HomepageResult;
import org.tubalabs.canai.integration.github.HomepageReview;

@RestController
@RequestMapping("/r/{id}/settings/notifications")
@RequiredArgsConstructor
class HomepageController {
  private final BoardBaseService boards;
  private final Homepage homepage;

  record Confirmation(UUID key, HomepageReview review) {
  }

  @PostMapping("/homepage/review")
  Confirmation review(@PathVariable String id, HttpSession session,
      @RequestParam(defaultValue = "") String settingsToken) throws IOException {
    FormToken.require(session, settingsToken, "Reopen Publishing & notifications.");
    final HomepageReview review = homepage.review(board(id));
    final Confirmation confirmation = new Confirmation(UUID.randomUUID(), review);
    synchronized (WebUtils.getSessionMutex(session)) {
      session.setAttribute("homepage." + id, confirmation);
    }
    return confirmation;
  }

  @PostMapping("/homepage")
  HomepageResult create(@PathVariable String id, HttpSession session,
      @RequestParam(defaultValue = "") String settingsToken) throws IOException {
    FormToken.require(session, settingsToken, "Reopen Publishing & notifications.");
    return homepage.install(board(id), Optional.empty());
  }

  @PostMapping("/homepage/replace")
  HomepageResult replace(@PathVariable String id, HttpSession session,
      @RequestParam(defaultValue = "") String settingsToken,
      @RequestParam(defaultValue = "") String confirmation) throws IOException {
    FormToken.require(session, settingsToken, "Reopen Publishing & notifications.");
    final HomepageReview approved;
    synchronized (WebUtils.getSessionMutex(session)) {
      if (!(session.getAttribute("homepage." + id) instanceof Confirmation pending)
          || !pending.key().toString().equals(confirmation)) {
        throw new IllegalArgumentException("Confirmation expired. Review replacement again.");
      }
      session.removeAttribute("homepage." + id);
      approved = pending.review();
    }
    return homepage.install(board(id), Optional.of(approved));
  }

  @GetMapping("/homepage.zip")
  ResponseEntity<byte[]> download(@PathVariable String id) throws IOException {
    return ResponseEntity.ok().header("Content-Disposition", "attachment; filename=homepage.zip")
        .header("Content-Type", "application/zip").body(homepage.download(board(id)));
  }

  private BoardBaseDbo board(String id) throws IOException {
    return boards.find(id).orElseThrow(
        () -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Unknown board"));
  }

  @ExceptionHandler({GitHubAppException.class, IllegalArgumentException.class})
  ResponseEntity<Map<String, String>> rejected(RuntimeException failure) {
    return ResponseEntity.badRequest().body(Map.of("message", failure.getMessage()));
  }

  @ExceptionHandler(IOException.class)
  ResponseEntity<Map<String, String>> unavailable() {
    return ResponseEntity.internalServerError().body(Map.of("message",
        "Could not read setup files or settings. Check local storage and retry."));
  }
}
