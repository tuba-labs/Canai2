package org.tubalabs.canai.app.notification.delivery;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.app.notification.delivery.DeliveryDbo.State;
import org.tubalabs.canai.app.notification.settings.NotificationSettings;
import org.tubalabs.canai.app.notification.settings.NotificationSettings.View;
import org.tubalabs.canai.app.restart.OwnershipAcquired;
import org.tubalabs.canai.integration.notification.DeliveryFeedback;
import org.tubalabs.canai.problems.Problem;
import org.tubalabs.canai.problems.ProblemLevel;
import org.tubalabs.canai.problems.ProblemProvider;

@Component
@RequiredArgsConstructor
public final class NotificationProblems implements ProblemProvider {
  private final DeliveryRepository deliveries;
  private final NotificationSettings settings;
  private final Set<String> unavailable = ConcurrentHashMap.newKeySet();
  private final Set<String> monitoring = ConcurrentHashMap.newKeySet();

  @EventListener(OwnershipAcquired.class)
  void reset() {
    unavailable.clear();
    monitoring.clear();
  }

  public void monitor(String board, boolean failed) {
    if (failed) {
      monitoring.add(board);
    } else {
      monitoring.remove(board);
    }
  }

  public void storage(String scope, boolean failed) {
    if (failed) {
      unavailable.add(scope);
    } else {
      unavailable.remove(scope);
    }
  }

  public String testStatus(String board, UUID destination) throws IOException {
    return testStatus(board, destination, settings.target(board, destination)
        .orElseThrow().revision());
  }

  public String testStatus(String board, View view) throws IOException {
    return testStatus(board, view.destination().id(), view.revision());
  }

  public String testStatus(String board, UUID destination, UUID revision) throws IOException {
    return deliveries.test(board, destination)
        .filter(row -> revision.equals(row.configuration()))
        .filter(row -> row.state() != State.CANCELLED)
        .map(row -> detail(row, test(row)))
        .orElse("");
  }

  private static String detail(DeliveryDbo row, String fallback) {
    return row.feedback().map(DeliveryFeedback::getMessage).or(row::advice).orElse(fallback);
  }

  private static String test(DeliveryDbo row) {
    return switch (row.state()) {
      case DELIVERED -> "Test delivered";
      case CANCELLED -> "Test cancelled";
      case UNAVAILABLE -> unavailableReason(row);
      case UNKNOWN -> "Test delivery uncertain. Check the destination before resending.";
      case RETRY -> "Retrying test";
      default -> "Test queued";
    };
  }

  private static String unavailableReason(DeliveryDbo row) {
    return row.issue().map(issue -> switch (issue) {
      case CREDENTIAL -> "Credential rejected. Update the saved token.";
      case PERMISSION -> "Permission denied. Check the app’s posting permissions.";
      case CHANNEL -> "Channel unavailable. Check its ID and the app’s membership.";
    }).orElse("Destination unavailable. Check provider and credentials.");
  }

  @Override
  public List<Problem> problems() {
    return list(null);
  }

  /** Only the board's private Problems page can link to the corresponding device details. */
  public List<View> blockedMatrixRooms(String board) throws IOException {
    final Map<UUID, View> rooms = settings.list(board).stream()
        .filter(view -> !view.inherited() && view.matrixSession().isPresent())
        .collect(Collectors.toMap(view -> view.destination().id(), view -> view));
    return deliveries.pending().stream()
        .filter(row -> row.board().equals(board) && row.state() == State.UNAVAILABLE
            && rooms.containsKey(row.destination())
            && rooms.get(row.destination()).route().equals(row.route()))
        .map(row -> rooms.get(row.destination())).distinct().toList();
  }

  public List<Problem> list(String board) {
    final List<Problem> results = new ArrayList<>();
    try {
      final Map<UUID, String> names = board == null ? Map.of() : settings.list(board).stream()
          .collect(Collectors.toMap(v -> v.destination().id(), v -> v.destination().name()));
      for (final DeliveryDbo row : deliveries.pending()) {
        if ((board == null || row.board().equals(board) || row.board().isEmpty())
            && (row.state() == State.UNKNOWN || row.state() == State.UNAVAILABLE
            || row.attempts() >= 3)) {
          final String reason = switch (row.state()) {
            case UNKNOWN, SENDING -> "Outcome uncertain. Check the destination before resending.";
            case UNAVAILABLE -> unavailableReason(row);
            case PAGES -> "Waiting for the published revision on GitHub Pages.";
            default -> "Delivery keeps failing. Canai will retry automatically.";
          };
          final String name = names.getOrDefault(row.destination(), row.destination().toString());
          results.add(new Problem("notification/" + row.id(), name + " · " + detail(row, reason),
              ProblemLevel.WARN));
        }
      }
    } catch (final IOException | RuntimeException failure) {
      return List.of(storageProblem());
    }
    if (unavailable.contains("") || unavailable.contains("/replay")
        || (board == null ? !unavailable.isEmpty()
        : unavailable.contains(board))) {
      results.add(storageProblem());
    }
    if (monitoring.contains("") || (board == null ? !monitoring.isEmpty()
        : monitoring.contains(board))) {
      results.add(new Problem("notifications/monitor", "Could not check for new board problems.",
          ProblemLevel.WARN));
    }
    return List.copyOf(results);
  }

  private static Problem storageProblem() {
    return new Problem("notifications/storage", "Check local notification storage and settings.",
        ProblemLevel.WARN);
  }
}
