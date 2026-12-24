package org.tubalabs.canai.http;

import jakarta.servlet.http.HttpSession;
import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.ModelAndView;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.app.notification.settings.NotificationSettings;
import org.tubalabs.canai.integration.notification.DeliveryFeedback;
import org.tubalabs.canai.integration.notification.matrix.session.MatrixConnections;
import org.tubalabs.canai.integration.notification.matrix.session.MatrixSessionInput;
import org.tubalabs.canai.integration.notification.matrix.session.MatrixSessions;
import org.tubalabs.canai.integration.notification.matrix.session.MatrixSessions.View;

@Controller
@RequestMapping("/r/{id}/settings/notifications/matrix")
@RequiredArgsConstructor
final class MatrixSessionController {
  private final BoardBaseService boards;
  private final MatrixSessions sessions;
  private final MatrixConnections connections;
  private final NotificationSettings settings;

  @GetMapping
  ModelAndView open(@PathVariable String id, @RequestParam Optional<UUID> edit,
      HttpSession session) throws IOException {
    final ModelAndView page = new ModelAndView("matrix-sessions")
        .addObject("board", board(id)).addObject("path", path(id))
        .addObject("settingsToken", FormToken.forSession(session));
    try {
      final List<View> devices = sessions.list(id);
      final Optional<View> selected = devices.stream()
          .filter(view -> edit.filter(view.id()::equals).isPresent()).findFirst();
      if (edit.isPresent() && selected.isEmpty()) {
        throw new ResponseStatusException(HttpStatus.NOT_FOUND);
      }
      if (selected.isPresent()) {
        page.addObject("destinations", settings.list(id).stream()
            .filter(view -> view.matrixSession().equals(edit))
            .map(view -> view.destination()).toList());
      }
      return page.addObject("devices", devices).addObject("selected", selected.orElse(null));
    } catch (final IOException failure) {
      return page.addObject("readFailed", true)
          .addObject("matrixError", DeliveryFeedback.MATRIX_STORAGE.getMessage());
    }
  }

  @PostMapping
  ModelAndView apply(@PathVariable String id, @RequestParam(defaultValue = "") String settingsToken,
      @RequestParam Action choice, @RequestParam Optional<UUID> deviceSession,
      @RequestParam Optional<UUID> revision, @RequestParam Map<String, String> fields,
      @RequestHeader(name = "X-Canai-Form", defaultValue = "") String guarded,
      HttpSession session, RedirectAttributes redirect) throws IOException {
    FormToken.require(session, settingsToken, "Reopen Matrix sessions.");
    board(id);
    try {
      if (choice == Action.CREATE && deviceSession.isEmpty() && revision.isEmpty()) {
        final MatrixSessionInput input = input(fields);
        connections.verifyToken(id, input);
        sessions.create(id, input);
        redirect.addFlashAttribute("matrixNotice",
            "Session saved. Select it in Publishing & notifications.");
      } else if (choice == Action.UPDATE && deviceSession.isPresent() && revision.isPresent()) {
        final MatrixSessionInput input = input(fields);
        connections.verifyReplacement(id, deviceSession.get(), input);
        sessions.update(id, deviceSession.get(), revision.get(), input);
        redirect.addFlashAttribute("matrixNotice", "Session updated for all linked rooms.");
      } else if (choice == Action.REMOVE && deviceSession.isPresent() && revision.isPresent()
          && fields.containsKey("confirm")) {
        settings.removeMatrixSession(id, deviceSession.get(), revision.get());
        redirect.addFlashAttribute("matrixNotice", "Local session and encryption state removed.");
      } else {
        throw new IllegalArgumentException("Select a saved session and confirm removal.");
      }
    } catch (final IllegalArgumentException invalid) {
      if ("1".equals(guarded)) {
        return IntegrationError.invalid(invalid);
      }
      redirect.addFlashAttribute("matrixError", invalid.getMessage());
    } catch (final IOException failure) {
      if ("1".equals(guarded)) {
        return IntegrationError.storage(DeliveryFeedback.MATRIX_STORAGE.getMessage());
      }
      redirect.addFlashAttribute("matrixError", DeliveryFeedback.MATRIX_STORAGE.getMessage());
    }
    return new ModelAndView("redirect:" + path(id));
  }

  private static MatrixSessionInput input(Map<String, String> fields) {
    return new MatrixSessionInput(fields.getOrDefault("name", ""),
        fields.getOrDefault("homeserver", ""), fields.getOrDefault("sender", ""),
        fields.getOrDefault("device", ""), fields.getOrDefault("accessToken", ""),
        fields.getOrDefault("fingerprints", ""), fields.containsKey("clearTrust"),
        fields.getOrDefault("plainRooms", ""), fields.containsKey("clearRooms"));
  }

  private BoardBaseDbo board(String id) throws IOException {
    return boards.find(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
  }

  private static String path(String id) {
    return "/r/" + id + "/settings/notifications/matrix";
  }

  private enum Action {
    CREATE, UPDATE, REMOVE
  }
}
