package org.tubalabs.canai.http;

import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import java.io.IOException;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.ModelAndView;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.app.notification.delivery.NotificationProblems;
import org.tubalabs.canai.app.notification.settings.MatrixDeviceSettings;
import org.tubalabs.canai.app.notification.settings.NotificationSettings;
import org.tubalabs.canai.app.notification.settings.NotificationSettings.View;
import org.tubalabs.canai.integration.notification.DeliveryFeedback;
import org.tubalabs.canai.integration.notification.matrix.session.MatrixTrust;

@Controller
@RequestMapping("/r/{id}/settings/notifications/matrix/devices/{destination}")
@RequiredArgsConstructor
final class MatrixDeviceController {
  private final BoardBaseService boards;
  private final NotificationSettings settings;
  private final MatrixDeviceSettings devices;
  private final NotificationProblems problems;

  @GetMapping
  ModelAndView open(@PathVariable String id, @PathVariable UUID destination, HttpSession session,
      HttpServletResponse response) throws IOException {
    response.setHeader("Cache-Control", "no-store");
    final ModelAndView page = new ModelAndView("matrix-devices")
        .addObject("board", board(id)).addObject("path", path(id, destination))
        .addObject("destination", destination)
        .addObject("settingsToken", FormToken.forSession(session));
    try {
      final View view = settings.list(id).stream().filter(row -> !row.inherited()
          && row.destination().id().equals(destination) && row.matrixSession().isPresent())
          .findFirst().orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
      return page.addObject("view", view)
          .addObject("lastTest", problems.testStatus(id, view))
          .addObject("review", devices.review(id, view));
    } catch (final IOException failure) {
      return page.addObject("matrixError", DeliveryFeedback.MATRIX_STORAGE.getMessage());
    } catch (final IllegalArgumentException stale) {
      return page.addObject("matrixError", stale.getMessage());
    }
  }

  @PostMapping
  ModelAndView apply(@PathVariable String id, @PathVariable UUID destination,
      @RequestParam(defaultValue = "") String settingsToken, @RequestParam UUID revision,
      @RequestParam Action choice, @RequestParam Optional<UUID> sessionRevision,
      @RequestParam Map<String, String> fields, HttpSession session, RedirectAttributes redirect)
      throws IOException {
    FormToken.require(session, settingsToken, "Reopen Review devices.");
    board(id);
    try {
      if (choice == Action.REFRESH) {
        if (devices.refresh(id, destination, revision) == DeliveryFeedback.PLAIN) {
          redirect.addFlashAttribute("matrixNotice", "Unencrypted room. Device trust does "
              + "not grant permission for plaintext delivery.");
        }
      } else {
        final boolean verify = choice == Action.VERIFY;
        if (sessionRevision.isEmpty() || verify && !"on".equals(fields.get("compared"))) {
          throw new IllegalArgumentException("Compare the full fingerprint before verifying.");
        }
        final MatrixTrust decision = new MatrixTrust(sessionRevision.get(),
            fields.getOrDefault("account", ""), fields.getOrDefault("device", ""),
            fields.getOrDefault("fingerprint", ""), verify);
        devices.decide(id, destination, revision, decision);
        redirect.addFlashAttribute("matrixNotice", verify
            ? "Fingerprint verified for this sender." : "Trust removed for this sender.");
      }
    } catch (final IllegalArgumentException invalid) {
      redirect.addFlashAttribute("matrixError", invalid.getMessage());
    } catch (final IOException failure) {
      redirect.addFlashAttribute("matrixError", DeliveryFeedback.MATRIX_STORAGE.getMessage());
    }
    return new ModelAndView("redirect:" + path(id, destination));
  }

  private BoardBaseDbo board(String id) throws IOException {
    return boards.find(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
  }

  private static String path(String id, UUID destination) {
    return "/r/" + id + "/settings/notifications/matrix/devices/" + destination;
  }

  private enum Action {
    REFRESH, VERIFY, REMOVE
  }
}
