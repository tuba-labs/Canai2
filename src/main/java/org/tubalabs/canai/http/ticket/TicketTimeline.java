package org.tubalabs.canai.http.ticket;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import org.tubalabs.canai.board.ticket.TicketDbo;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
import org.tubalabs.canai.board.ticket.boardstate.TicketSubState;
import org.tubalabs.canai.board.ticket.history.TicketTransitionDbo;
import org.tubalabs.canai.board.ticket.input.TicketInputDbo;
import org.tubalabs.canai.board.ticket.work.TicketMergeDbo;
import org.tubalabs.canai.board.ticket.work.TicketRefreshDbo;

final class TicketTimeline {
  private static final DateTimeFormatter TIME = DateTimeFormatter
      .ofPattern("uuuu-MM-dd HH:mm:ss 'UTC'", Locale.ROOT).withZone(ZoneOffset.UTC);

  private TicketTimeline() {
  }

  static List<Entry> build(TicketDbo ticket, List<TicketTransitionDbo> changes,
      List<TicketInputDbo> rounds, boolean canceled, List<TicketRefreshDbo> refreshes,
      Map<Long, TicketMergeDbo> tests) {
    final List<Entry> entries = new ArrayList<>();
    if (changes.isEmpty() || changes.getFirst().ticketVersion() > 1) {
      entries.add(new Entry(1, ticket.created(), stage(TicketStatus.TODO, Optional.empty())));
    }
    for (final TicketTransitionDbo change : changes) {
      final String label = change.failedRun()
          .map(failure -> "Moved to history from " + step(failure.step()))
          .orElseGet(() -> canceled && change.ticketVersion() == ticket.version()
              ? "Canceled" : stage(change.status(), change.step()));
      entries.add(new Entry(change.ticketVersion(), change.entered(), label,
          tests.get(change.ticketVersion()), null));
    }
    if (changes.isEmpty() || changes.getLast().status() != TicketStatus.DONE) {
      ticket.completed().ifPresent(time -> entries.add(new Entry(ticket.version(), time, "Done")));
    }
    for (final TicketInputDbo round : rounds) {
      final String running = stage(TicketStatus.RUNNING, round.step());
      round.requestedAt().ifPresent(time -> entries.add(new Entry(round.ticketVersion(), time,
          running + " · Needs input (round " + round.sequence() + ")")));
      round.resumedAt().ifPresent(time -> entries.add(new Entry(round.ticketVersion(), time,
          running + " · Resumed (round " + round.sequence() + ")")));
    }
    for (final TicketRefreshDbo attempt : refreshes) {
      final String label = (attempt.automatic() ? "Automatic" : "Manual")
          + " checkout refresh to";
      entries.add(new Entry(attempt.ticketVersion(), attempt.started(), label, null,
          new Refresh(attempt.testing(), "started")));
      attempt.finished().ifPresent(time -> entries.add(new Entry(attempt.ticketVersion(), time,
          label, null, Refresh.finished(attempt))));
    }
    return entries.stream().sorted(Comparator.comparingLong(Entry::version)
        .thenComparing(entry -> entry.time().toInstant())).toList();
  }

  static String stage(TicketStatus status, Optional<TicketSubState> step) {
    return switch (status.name()) {
      case "TODO" -> "To do";
      case "RUNNING" -> "Running" + step.map(value -> " · " + step(value)).orElse("");
      case "TEST" -> "Ready for RC";
      case "DONE" -> "Done";
      default -> throw new IllegalArgumentException("Unknown ticket stage.");
    };
  }

  static String step(TicketSubState step) {
    return switch (step.name()) {
      case "CODE_HEALTH" -> "Reviewing Code health";
      case "DREAMING" -> "Reviewing board knowledge";
      case "YOLO_PLAN" -> "Planning YOLO task";
      case "YOLO_EXECUTE" -> "Running YOLO task";
      case "MAINTENANCE_PLAN" -> "Planning maintenance";
      case "MAINTENANCE_EXECUTE" -> "Performing maintenance";
      case "MAINTENANCE_VERIFY" -> "Verifying maintenance";
      case "DESIGNING" -> "Designing";
      case "IMPLEMENTING" -> "Implementing";
      case "MERGING" -> "Merging";
      case "REVERTING" -> "Reverting";
      case "ARCHIVING" -> "Archiving released tickets";
      case "PREPARING_RELEASE" -> "Preparing release";
      case "PREPARATION_FAILED" -> "Release preparation failed";
      case "AWAITING_ACCEPTANCE" -> "Awaiting acceptance";
      case "RELEASING" -> "Releasing";
      case "CANCELING" -> "Canceling";
      case "DONE" -> "Done";
      default -> throw new IllegalArgumentException("Unknown ticket step.");
    };
  }

  static String format(OffsetDateTime time) {
    return TIME.format(time);
  }

  record Refresh(String commit, String outcome) {
    static Refresh finished(TicketRefreshDbo attempt) {
      return new Refresh(attempt.testing(),
          switch (attempt.outcome()) {
            case RESTARTED -> "succeeded, work requeued";
            case CONFLICT -> "failed with conflicting changes";
            case FAILED -> "failed, check the preserved workspace and Git refs";
            case INTERRUPTED -> "interrupted";
            case STARTED -> throw new IllegalStateException("Unfinished checkout refresh.");
          });
    }
  }

  record Entry(long version, OffsetDateTime time, String label, TicketMergeDbo merge,
               Refresh refresh) {
    Entry(long version, OffsetDateTime time, String label) {
      this(version, time, label, null, null);
    }

    public String formattedTime() {
      return format(time);
    }
  }
}
