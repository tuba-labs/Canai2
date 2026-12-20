package org.tubalabs.canai.http;

import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.ModelAndView;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.app.notification.delivery.NotificationProblems;
import org.tubalabs.canai.app.notification.delivery.NotificationQueue;
import org.tubalabs.canai.app.notification.matrix.MatrixSdkInstallation;
import org.tubalabs.canai.app.notification.settings.BotConnections;
import org.tubalabs.canai.app.notification.settings.Destination;
import org.tubalabs.canai.app.notification.settings.Destination.Subscriptions;
import org.tubalabs.canai.app.notification.settings.MatrixDeviceSettings;
import org.tubalabs.canai.app.notification.settings.NotificationSettings;
import org.tubalabs.canai.app.notification.settings.NotificationSettings.View;
import org.tubalabs.canai.app.report.BlogPublishing;
import org.tubalabs.canai.app.report.site.Homepage;
import org.tubalabs.canai.app.settings.BoardSettingsManager;
import org.tubalabs.canai.integration.git.GitCheckoutException;
import org.tubalabs.canai.integration.github.GitHubAppException;
import org.tubalabs.canai.integration.notification.DeliveryFeedback;
import org.tubalabs.canai.integration.notification.NotificationProvider.Access;
import org.tubalabs.canai.integration.notification.matrix.MatrixAddress;
import org.tubalabs.canai.integration.notification.matrix.MatrixSdkUnavailableException;
import org.tubalabs.canai.integration.notification.matrix.session.MatrixReview;
import org.tubalabs.canai.integration.notification.matrix.session.MatrixSessions;

@Controller
@RequiredArgsConstructor
class NotificationSettingsController {
  private static final String APP = "/settings/notifications";
  private static final String BOARD = "/r/{id}" + APP;

  private final BoardBaseService boards;
  private final BoardSettingsManager boardSettings;
  private final BlogPublishing publishing;
  private final Homepage homepage;
  private final NotificationSettings settings;
  private final BotConnections bots;
  private final NotificationQueue queue;
  private final NotificationProblems problems;
  private final MatrixSessions sessions;
  private final MatrixDeviceSettings devices;
  private final MatrixDestinationForm matrix;
  private final MatrixSdkInstallation installation;

  @GetMapping({APP, BOARD})
  ModelAndView open(@PathVariable(required = false) String id,
      @RequestParam Optional<UUID> edit, HttpSession session) throws IOException {
    final Scope scope = scope(id);
    final ModelAndView page = new ModelAndView("notification-settings")
        .addObject("title", id == null ? "Notifications" : "Publishing & notifications")
        .addObject("board", scope.board()).addObject("settingsPath", scope.path())
        .addObject("settingsToken", FormToken.forSession(session))
        .addObject("providers", settings.providers());
    if (scope.board() != null) {
      try {
        page.addObject("blog", boardSettings.blog(scope.board()));
        page.addObject("blogStatus", publishing.status(scope.board()));
        page.addObject("publishing", boardSettings.boardOverrides(scope.board()));
      } catch (final IOException failure) {
        page.addObject("publishingError", "Could not load publishing preferences. "
            + "Check Board settings and the local checkout.");
      }
      try {
        page.addObject("matrixSessions", sessions.list(id));
      } catch (final IOException failure) {
        page.addObject("matrixSessions", List.of())
            .addObject("matrixError", DeliveryFeedback.MATRIX_STORAGE.getMessage());
      }
    }
    try {
      page.addObject("bots", id == null ? List.of() : bots.list(id));
      final List<View> destinations = settings.list(scope.id());
      final Map<UUID, String> tests = new LinkedHashMap<>();
      for (final View view : destinations) {
        final UUID key = view.destination().id();
        tests.put(key, problems.testStatus(scope.id(), view));
      }
      final Optional<View> selected = destinations.stream()
          .filter(view -> edit.filter(view.destination().id()::equals).isPresent()).findFirst();
      if (edit.isPresent() && selected.isEmpty()) {
        throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Unknown destination");
      }
      if (selected.isPresent() && selected.get().matrixSession().isPresent()) {
        try {
          final MatrixReview review = devices.review(id, selected.get());
          page.addObject("matrixReview", review);
        } catch (final IOException | IllegalArgumentException missing) {
          page.addObject("matrixError", DeliveryFeedback.MATRIX_STORAGE.getMessage());
        }
      }
      return page.addObject("destinations", destinations).addObject("tests", tests)
          .addObject("hasAnnouncements", destinations.stream()
              .anyMatch(view -> view.destination().events().blogAnnouncements()))
          .addObject("savedSession", selected.flatMap(View::matrixSession).orElse(null))
          .addObject("savedBot", selected.flatMap(View::botConnection).orElse(null))
          .addObject("selected", selected.orElse(null))
          .addObject("item", selected.map(View::destination).orElseGet(() ->
              new Destination(UUID.randomUUID(), "", "", false,
                  Subscriptions.builder().build())));
    } catch (final IOException failure) {
      return page.addObject("readFailed", true).addObject("notificationError",
          "Check local notification settings and storage.");
    }
  }

  @PostMapping(BOARD + "/publishing")
  ModelAndView savePublishing(@PathVariable String id, HttpSession session,
      @RequestParam(defaultValue = "") String settingsToken,
      @RequestParam(defaultValue = "false") boolean publishBlog,
      @RequestParam(defaultValue = "false") boolean includeBlogDetails,
      @RequestParam(defaultValue = "false") boolean integrate,
      @RequestParam Optional<String> publicUrl) throws IOException {
    FormToken.require(session, settingsToken, "Reopen Publishing & notifications.");
    final Scope scope = scope(id);
    try {
      publishing.save(scope.board(), publishBlog, includeBlogDetails, integrate, publicUrl);
    } catch (final IllegalArgumentException invalid) {
      return publishingError(id, session, HttpStatus.BAD_REQUEST, invalid.getMessage());
    } catch (final IOException failure) {
      return publishingError(id, session, HttpStatus.INTERNAL_SERVER_ERROR,
          "Could not save publishing preferences. Check the board’s local settings.");
    }
    return new ModelAndView("redirect:" + BOARD);
  }

  @PostMapping(BOARD + "/homepage")
  ModelAndView homepage(@PathVariable String id, HttpSession session,
      @RequestParam(defaultValue = "") String settingsToken, RedirectAttributes redirect)
      throws IOException {
    FormToken.require(session, settingsToken, "Reopen Publishing & notifications.");
    try {
      final boolean created = homepage.create(scope(id).board());
      redirect.addFlashAttribute("homepageNotice", created
          ? "Website published to gh-pages. Check the Pages deployment on GitHub."
          : "Website on gh-pages is up to date.");
      return new ModelAndView("redirect:" + BOARD + "#homepage");
    } catch (final GitCheckoutException | GitHubAppException | IllegalArgumentException failure) {
      return publishingError(id, session, HttpStatus.BAD_REQUEST, failure.getMessage());
    } catch (final IOException failure) {
      return publishingError(id, session, HttpStatus.INTERNAL_SERVER_ERROR,
          "Could not read setup files. Check local storage and try again.");
    }
  }

  @GetMapping(BOARD + "/homepage.zip")
  ResponseEntity<byte[]> download(@PathVariable String id) throws IOException {
    try {
      return ResponseEntity.ok().header("Content-Disposition", "attachment; filename=homepage.zip")
          .header("Content-Type", "application/zip").body(homepage.download(scope(id).board()));
    } catch (final IllegalArgumentException failure) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, failure.getMessage());
    }
  }

  private ModelAndView publishingError(String id, HttpSession session, HttpStatus status,
      String message) throws IOException {
    final ModelAndView page = open(id, Optional.empty(), session);
    page.setStatus(status);
    return page.addObject("publishingError", message);
  }

  @PostMapping({APP, BOARD})
  ModelAndView apply(@PathVariable(required = false) String id,
      @RequestParam(defaultValue = "") String settingsToken, @RequestParam UUID destination,
      @RequestParam Optional<UUID> revision, @RequestParam Action choice,
      @RequestParam Map<String, String> fields, HttpSession session,
      @RequestHeader(name = "X-Canai-Form", defaultValue = "") String guarded,
      RedirectAttributes redirect, HttpServletResponse response) throws IOException {
    FormToken.require(session, settingsToken, "Reopen notification settings.");
    final Scope scope = scope(id);
    final MatrixSdkInstallation.Status beforeConnection = installation.status();
    try {
      final String notice = switch (choice) {
        case SAVE, CONNECT -> {
          final Destination item = input(destination, fields);
          final String bot = fields.getOrDefault("botConnection", "");
          if (choice == Action.CONNECT || item.provider().equals(MatrixAddress.PROVIDER)) {
            if (!bot.isEmpty()) {
              throw new IllegalArgumentException("Choose a Matrix sender.");
            }
            yield matrix.save(scope.id(), item, revision, fields, choice == Action.CONNECT);
          }
          final Access access = new Access(fields.getOrDefault("address", ""),
              fields.getOrDefault("credential", ""));
          settings.save(scope.id(), item, revision, access, fields.containsKey("clear"),
              bot.isEmpty() ? Optional.empty() : Optional.of(botId(bot)));
          yield "Destination saved.";
        }
        case REMOVE -> {
          settings.remove(scope.id(), destination, revision.orElseThrow(
              () -> new IllegalArgumentException("Select a saved destination.")));
          yield "Destination settings removed.";
        }
        case TEST -> {
          queue.test(scope.id(), destination, revision.orElseThrow(
              () -> new IllegalArgumentException("Select a saved destination.")));
          yield "Test queued. Refresh to check delivery.";
        }
      };
      redirect.addFlashAttribute("notificationNotice", notice);
      if (choice != Action.REMOVE) {
        redirect.addAttribute("edit", destination);
      }
    } catch (final IllegalArgumentException invalid) {
      if (invalid instanceof MatrixSdkUnavailableException) {
        installation.required(beforeConnection);
        response.setHeader("X-Canai-Error", "matrix-sdk");
      }
      // The restart-aware form handler keeps the editor open on validation errors.
      if ("1".equals(guarded)) {
        return new ModelAndView("notification-settings :: error",
            Map.of("notificationError", invalid.getMessage()), HttpStatus.BAD_REQUEST);
      }
      if ("Discord".equals(fields.get("provider"))) {
        final ModelAndView page = open(id, Optional.empty(), session);
        page.setStatus(HttpStatus.BAD_REQUEST);
        return page.addObject("notificationError", invalid.getMessage());
      }
      redirect.addFlashAttribute("notificationError", invalid.getMessage());
    } catch (final IOException failure) {
      redirect.addFlashAttribute("notificationError", MatrixAddress.PROVIDER.equals(
          fields.get("provider")) && !fields.getOrDefault("matrixSession", "").isEmpty()
          ? DeliveryFeedback.MATRIX_STORAGE.getMessage() : "Could not update notification storage.");
    }
    return new ModelAndView("redirect:" + scope.path() + "/notifications");
  }

  private static UUID botId(String value) {
    try {
      return UUID.fromString(value);
    } catch (final IllegalArgumentException invalid) {
      throw new IllegalArgumentException("Choose a saved bot on this board.");
    }
  }

  private static Destination input(UUID id, Map<String, String> fields) {
    return new Destination(id, fields.getOrDefault("name", "").strip(),
        fields.getOrDefault("provider", ""), fields.containsKey("enabled"),
        Subscriptions.builder()
            .publication(fields.containsKey("publication"))
            .approval(fields.containsKey("approval"))
            .rejection(fields.containsKey("rejection"))
            .resubmission(fields.containsKey("resubmission"))
            .withdrawal(fields.containsKey("withdrawal"))
            .hookFailure(fields.containsKey("hookFailure"))
            .needsInput(fields.containsKey("needsInput"))
            .manualTest(fields.containsKey("manualTest"))
            .executionFailure(fields.containsKey("executionFailure"))
            .ticketClosed(fields.containsKey("ticketClosed"))
            .investigationAnswer(fields.containsKey("investigationAnswer"))
            .boardProblem(fields.containsKey("boardProblem")).build(),
        fields.getOrDefault("canaiUrl", ""));
  }

  private Scope scope(String id) throws IOException {
    if (id == null) {
      return new Scope("", null, "/settings");
    }
    final BoardBaseDbo board = boards.find(id).orElseThrow(
        () -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Unknown board"));
    return new Scope(id, board, "/r/" + id + "/settings");
  }

  private enum Action {
    SAVE, CONNECT, REMOVE, TEST
  }

  private record Scope(String id, BoardBaseDbo board, String path) {
  }
}
