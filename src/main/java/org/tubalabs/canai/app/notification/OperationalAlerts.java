package org.tubalabs.canai.app.notification;

import java.io.IOException;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;
import lombok.RequiredArgsConstructor;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.notification.delivery.NotificationProblems;
import org.tubalabs.canai.app.notification.delivery.NotificationQueue;
import org.tubalabs.canai.app.notification.settings.NotificationSettings;
import org.tubalabs.canai.app.notification.settings.NotificationSettings.View;
import org.tubalabs.canai.app.settings.HookFailed;
import org.tubalabs.canai.board.hooks.TicketHook;
import org.tubalabs.canai.board.investigation.TurnDbo;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketWorkflowChange;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;
import org.tubalabs.canai.integration.notification.Notification.Event;

/** Observe new workflow changes and command launches without replaying history. */
@Component
@RequiredArgsConstructor
public final class OperationalAlerts {
  private final NotificationSettings settings;
  private final NotificationQueue queue;
  private final NotificationProblems problems;

  public void ticket(BoardBaseDbo board, TicketGitRepoStorage store, TicketWorkflowChange change) {
    publish(board.id(), board.name(), Optional.of(change.ticket()),
        () -> store.readSnapshot(change.ticket(), () -> new TicketAlerts(store, change).read()));
  }

  public void answer(BoardBaseDbo board, TurnDbo turn) {
    publish(board.id(), board.name(), Optional.empty(), () -> Optional.of(new OperationalAlert(
        Event.INVESTIGATION_ANSWER, "answer/" + turn.investigationId() + "/" + turn.id(),
        "Investigation " + turn.investigationId(), "Answer available · turn " + turn.sequence(),
        "investigations/" + turn.investigationId())));
  }

  public void hookStarted(BoardBaseDbo board, TicketId ticket, TicketHook hook) {
    publish(board.id(), board.name(), Optional.of(ticket), () -> Optional.of(new OperationalAlert(
        Event.valueOf(hook.name()), "start/" + UUID.randomUUID(), ticket.value(),
        "Stage hook started · " + hook.getLabel(), "tickets/" + ticket)));
  }

  public void deploymentStarted(BoardBaseDbo board) {
    publish(board.id(), board.name(), Optional.empty(), () -> Optional.of(new OperationalAlert(
        Event.DEPLOYMENT_STARTED, "start/" + UUID.randomUUID(), "Application",
        "Deployment command started", "")));
  }

  @EventListener
  public void failed(HookFailed event) {
    final String source = event.ticket() + "/" + event.hook() + "/" + event.version();
    publish(event.board(), event.boardName(), Optional.of(event.ticket()),
        () -> Optional.of(new OperationalAlert(Event.HOOK_FAILURE, source, event.ticket().value(),
            "Stage hook failed · " + event.hook().getLabel(), "problems#hook-issues")));
  }

  private void publish(String board, String name, Optional<TicketId> ticket,
      Supplier<Optional<OperationalAlert>> read) {
    try {
      final List<View> views = settings.list(board);
      if (views.stream().noneMatch(view -> view.destination().enabled())) {
        return;
      }
      final Optional<OperationalAlert> event = read.get();
      if (event.isEmpty()) {
        return;
      }
      final OperationalAlert alert = event.orElseThrow();
      for (final View view : views) {
        try {
          queue.standalone(board, view, alert.source(), ticket,
              alert.message(board, name, view.destination()));
        } catch (final IOException | RuntimeException failure) {
          problems.storage(board, true);
        }
      }
    } catch (final IOException | RuntimeException failure) {
      problems.storage(board, true);
    }
  }
}
