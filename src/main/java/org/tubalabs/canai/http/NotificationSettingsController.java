package org.tubalabs.canai.http;

import jakarta.servlet.http.HttpSession;
import java.io.IOException;
import java.util.EnumSet;
import java.util.LinkedHashMap;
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
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.ModelAndView;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.app.notification.delivery.NotificationProblems;
import org.tubalabs.canai.app.notification.delivery.NotificationQueue;
import org.tubalabs.canai.app.notification.settings.BotConnections;
import org.tubalabs.canai.app.notification.settings.Destination;
import org.tubalabs.canai.app.notification.settings.Destination.Subscriptions;
import org.tubalabs.canai.app.notification.settings.MatrixDeviceSettings;
import org.tubalabs.canai.app.notification.settings.NotificationSettings;
import org.tubalabs.canai.app.notification.settings.NotificationSettings.View;
import org.tubalabs.canai.app.report.BlogPublishing;
import org.tubalabs.canai.app.settings.BoardHookSettings;
import org.tubalabs.canai.app.settings.BoardSettingsManager;
import org.tubalabs.canai.app.settings.HomepageLink;
import org.tubalabs.canai.board.InvalidSetting;
import org.tubalabs.canai.board.ticket.report.Excitement;
import org.tubalabs.canai.integration.github.GitHubAppException;
import org.tubalabs.canai.integration.notification.DeliveryFeedback;
import org.tubalabs.canai.integration.notification.Notification.Event;
import org.tubalabs.canai.integration.notification.NotificationProvider.Access;
import org.tubalabs.canai.integration.notification.matrix.MatrixAddress;
import org.tubalabs.canai.integration.notification.matrix.session.MatrixReview;
import org.tubalabs.canai.integration.notification.matrix.session.MatrixSessions;

@Controller
@RequiredArgsConstructor
class NotificationSettingsController {
  private static final String APP = "/settings/notifications";
  private static final String BOARD = "/r/{id}" + APP;

  private final BoardBaseService boards;
  private final BoardHookSettings hooks;
  private final BoardSettingsManager boardSettings;
  private final BlogPublishing publishing;
  private final NotificationSettings settings;
  private final BotConnections bots;
  private final NotificationQueue queue;
  private final NotificationProblems problems;
  private final MatrixSessions sessions;
  private final MatrixDeviceSettings devices;
  private final MatrixDestinationForm matrix;

  @GetMapping({APP, BOARD})
  ModelAndView open(@PathVariable(required = false) String id,
      @RequestParam Optional<UUID> edit, HttpSession session) throws IOException {
    final Scope scope = scope(id);
    final ModelAndView page = new ModelAndView("notification-settings")
        .addObject("title", id == null ? "Notifications" : "Publishing & notifications")
        .addObject("board", scope.board()).addObject("settingsPath", scope.path())
        .addObject("settingsToken", FormToken.forSession(session))
        .addObject("blogChoices", NotificationChoice.BLOG)
        .addObject("privateChoices", NotificationChoice.PRIVATE)
        .addObject("startChoices", NotificationChoice.starts())
        .addObject("hasTestUrl", id != null && hooks.testUrl(id).isPresent())
        .addObject("connectionTest", Event.TEST)
        .addObject("levels", Excitement.values())
        .addObject("providers", settings.providers());
    if (scope.board() != null) {
      try {
        page.addObject("blog", boardSettings.blog(scope.board()));
        page.addObject("homepageLinks", HomepageLink.values());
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
      @RequestParam Optional<String> publicUrl,
      @RequestParam(defaultValue = "SOURCE") String blogDestination,
      @RequestParam(defaultValue = "") String repositoryUrl,
      @RequestParam(defaultValue = "SOURCE") HomepageLink homepageLink,
      @RequestParam(defaultValue = "") String otherUrl) throws IOException {
    FormToken.require(session, settingsToken, "Reopen Publishing & notifications.");
    final Scope scope = scope(id);
    try {
      final Optional<String> separate = switch (blogDestination) {
        case "SOURCE" -> Optional.empty();
        case "SEPARATE" -> Optional.of(repositoryUrl);
        default -> throw new InvalidSetting("blogDestination", "Choose a publishing destination.");
      };
      publishing.save(scope.board(), publishBlog, includeBlogDetails, integrate, publicUrl,
          separate, homepageLink, otherUrl);
    } catch (final IllegalArgumentException | GitHubAppException invalid) {
      return publishingError(id, session, HttpStatus.BAD_REQUEST, invalid.getMessage())
          .addObject("publishingField", InvalidSetting.fieldOf(invalid).orElse(null));
    } catch (final IOException failure) {
      return publishingError(id, session, HttpStatus.INTERNAL_SERVER_ERROR,
          "Could not save publishing preferences. Check the board’s local settings.");
    }
    return new ModelAndView("redirect:" + BOARD);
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
      RedirectAttributes redirect) throws IOException {
    FormToken.require(session, settingsToken, "Reopen notification settings.");
    final Scope scope = scope(id);
    try {
      final String notice = switch (choice) {
        case SAVE, CONNECT -> {
          final Destination item = input(destination, fields);
          final String bot = fields.getOrDefault("botConnection", "");
          if (choice == Action.CONNECT || item.provider().equals(MatrixAddress.PROVIDER)) {
            if (!bot.isEmpty()) {
              throw new InvalidSetting("matrixSession", "Choose a Matrix sender.");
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
      // The restart-aware form handler keeps the editor open on validation errors.
      if ("1".equals(guarded)) {
        return FormError.invalid(invalid);
      }
      if ("Discord".equals(fields.get("provider"))) {
        final ModelAndView page = open(id, Optional.empty(), session);
        page.setStatus(HttpStatus.BAD_REQUEST);
        return page.addObject("notificationError", invalid.getMessage());
      }
      redirect.addFlashAttribute("notificationError", invalid.getMessage());
    } catch (final IOException failure) {
      final String message = MatrixAddress.PROVIDER.equals(
          fields.get("provider")) && !fields.getOrDefault("matrixSession", "").isEmpty()
          ? DeliveryFeedback.MATRIX_STORAGE.getMessage() : "Could not update notification storage.";
      if ("1".equals(guarded)) {
        return FormError.storage(message);
      }
      redirect.addFlashAttribute("notificationError", message);
    }
    return new ModelAndView("redirect:" + scope.path() + "/notifications");
  }

  private static UUID botId(String value) {
    try {
      return UUID.fromString(value);
    } catch (final IllegalArgumentException invalid) {
      throw new InvalidSetting("botConnection", "Choose a saved bot on this board.");
    }
  }

  private static Destination input(UUID id, Map<String, String> fields) {
    final EnumSet<Excitement> levels = EnumSet.allOf(Excitement.class);
    if (fields.containsKey("filterExcitement")) {
      levels.removeIf(level -> !fields.containsKey("level-" + level.name()));
    }
    final EnumSet<Event> starts = EnumSet.noneOf(Event.class);
    for (final NotificationChoice choice : NotificationChoice.starts()) {
      if (fields.containsKey(choice.name())) {
        starts.add(choice.event());
      }
    }
    final EnumSet<Event> links = EnumSet.allOf(Event.class);
    links.removeIf(event -> !fields.containsKey("includeTestUrl-" + event.name()));
    return new Destination(id, fields.getOrDefault("name", "").strip(),
        fields.getOrDefault("provider", ""), fields.containsKey("enabled"),
        Subscriptions.builder()
            .publication(fields.containsKey("publication"))
            .approval(fields.containsKey("approval"))
            .rejection(fields.containsKey("rejection"))
            .resubmission(fields.containsKey("resubmission"))
            .dreamFinding(fields.containsKey("dreamFinding"))
            .withdrawal(fields.containsKey("withdrawal"))
            .hookFailure(fields.containsKey("hookFailure"))
            .needsInput(fields.containsKey("needsInput"))
            .manualTest(fields.containsKey("manualTest"))
            .executionFailure(fields.containsKey("executionFailure"))
            .ticketClosed(fields.containsKey("ticketClosed"))
            .investigationAnswer(fields.containsKey("investigationAnswer"))
            .boardProblem(fields.containsKey("boardProblem"))
            .starts(starts).includeTestUrl(links).levels(levels).build(),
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
