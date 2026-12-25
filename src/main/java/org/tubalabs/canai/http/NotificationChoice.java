package org.tubalabs.canai.http;

import java.util.ArrayList;
import java.util.List;
import org.tubalabs.canai.board.hooks.TicketHook;
import org.tubalabs.canai.integration.notification.Notification.Event;

record NotificationChoice(Event event, String name, String label) {
  static final List<NotificationChoice> BLOG = List.of(
      new NotificationChoice(Event.PUBLICATION, "publication", "First publication"),
      new NotificationChoice(Event.APPROVAL, "approval", "Approval"),
      new NotificationChoice(Event.REJECTION, "rejection", "Rejection"),
      new NotificationChoice(Event.RESUBMISSION, "resubmission", "Resubmission"),
      new NotificationChoice(Event.WITHDRAWAL, "withdrawal", "Confirmed withdrawal"),
      new NotificationChoice(Event.DREAM_FINDING, "dreamFinding", "Accepted dream findings"));
  static final List<NotificationChoice> PRIVATE = List.of(
      new NotificationChoice(Event.NEEDS_INPUT, "needsInput", "Needs human input"),
      new NotificationChoice(Event.MANUAL_TEST, "manualTest", "Ready for RC"),
      new NotificationChoice(Event.EXECUTION_FAILURE, "executionFailure",
          "Execution failure or invalid reply"),
      new NotificationChoice(Event.TICKET_CLOSED, "ticketClosed", "Ticket closed"),
      new NotificationChoice(Event.INVESTIGATION_ANSWER, "investigationAnswer",
          "Investigation answer"),
      new NotificationChoice(Event.BOARD_PROBLEM, "boardProblem", "New board problem"),
      new NotificationChoice(Event.HOOK_FAILURE, "hookFailure", "Stage hook failure"));

  static List<NotificationChoice> starts() {
    final List<NotificationChoice> choices = new ArrayList<>();
    for (final TicketHook hook : TicketHook.values()) {
      choices.add(new NotificationChoice(Event.valueOf(hook.name()), "start-" + hook.name(),
          hook.getLabel()));
    }
    choices.add(new NotificationChoice(Event.DEPLOYMENT_STARTED, "start-DEPLOYMENT_STARTED",
        "Deployment command started"));
    return choices;
  }
}
