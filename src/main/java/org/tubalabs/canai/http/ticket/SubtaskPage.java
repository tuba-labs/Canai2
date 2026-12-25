package org.tubalabs.canai.http.ticket;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.subtask.SubtaskAttemptDbo;
import org.tubalabs.canai.board.ticket.subtask.SubtaskImageDbo;
import org.tubalabs.canai.board.ticket.subtask.SubtaskProgressDbo;
import org.tubalabs.canai.board.ticket.subtask.SubtaskService;
import org.tubalabs.canai.board.ticket.subtask.SubtaskSummary;

record SubtaskPage(SubtaskProgressDbo state, List<Row> rows, int first, int last) {
  private static final int SIZE = 50;

  public SubtaskSummary summary() {
    return new SubtaskSummary(state);
  }

  static SubtaskPage read(SubtaskService service, TicketId ticket, int requested) {
    final SubtaskProgressDbo state = service.progress(ticket);
    final int item = Math.min(state.total(), requested > 0 ? requested : state.item());
    final int first = (item - 1) / SIZE * SIZE + 1;
    final int last = Math.min(first + SIZE - 1, state.total());
    final List<String> names = service.names(ticket).lines().skip(first - 1).limit(SIZE).toList();
    final List<Row> rows = IntStream.rangeClosed(first, last).mapToObj(index -> {
      final List<SubtaskAttemptDbo> events = index < state.item() || index == state.item()
          && state.attempts() > 0
          ? service.history(ticket, index) : List.of();
      final String status = status(state, index, events);
      return new Row(index, names.get(index - first), status, events, events.stream()
          .collect(Collectors.toMap(SubtaskAttemptDbo::id,
              event -> service.images().list(ticket, event.id()))));
    }).toList();
    return new SubtaskPage(state, rows, first, last);
  }

  private static String status(SubtaskProgressDbo state, int index,
      List<SubtaskAttemptDbo> events) {
    if (index < state.item()) {
      return events.stream().anyMatch(SubtaskAttemptDbo::completed)
          ? "Completed" : "Skipped";
    }
    if (index == state.item() && !events.isEmpty()) {
      return state.failure().isPresent() || state.stopped() ? "Failed" : "Retrying";
    }
    return index == state.item() && !state.finished() ? "Current" : "Unattempted";
  }

  record Row(int number, String name, String status, List<SubtaskAttemptDbo> attempts,
             Map<UUID, List<SubtaskImageDbo>> images) {
  }
}
