package org.tubalabs.canai.board.ticket.release;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Predicate;
import org.tubalabs.canai.board.ticket.ReleaseCandidate;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketMetadata;
import org.tubalabs.canai.board.ticket.release.CandidateEventDbo.Kind;

public record CandidateBoard(TicketMetadata ticket, List<Card> cards,
                             List<CandidateEventDbo> events) {
  public enum Scope {
    ALL, AI, MANUAL
  }

  public enum Mode {
    UNTESTED, FAILED, ALL
  }

  public record Check(Optional<CandidateGoalDbo> goal, List<CandidateEventDbo> history) {
    public Optional<UUID> key() {
      return goal.map(CandidateGoalDbo::goal);
    }

    public String text() {
      return goal.map(CandidateGoalDbo::text).orElse("No test goals");
    }

    public Optional<Kind> latest() {
      return history.isEmpty() ? Optional.empty() : Optional.of(history.getLast().kind());
    }

    public boolean eligible() {
      return latest().filter(Kind.AI_PASS::equals).isPresent() && !protectedVerdict();
    }

    private boolean protectedVerdict() {
      return history.stream().filter(event -> !event.ai()).reduce((a, b) -> b)
          .filter(event -> event.kind() == Kind.FAIL || event.kind() == Kind.BLOCKED).isPresent();
    }

    public String result() {
      if (history.isEmpty()) {
        return "Untested";
      }
      final CandidateEventDbo last = history.getLast();
      if (last.ai() && protectedVerdict()) {
        return history.stream().filter(event -> !event.ai()).reduce((a, b) -> b)
            .orElseThrow().kind() == Kind.FAIL ? "Failed" : "Blocked";
      }
      return switch (last.kind()) {
        case PASS -> "Passed";
        case ACCEPT_AI -> "Approved AI pass";
        case FAIL, AI_FAIL -> "Failed";
        case BLOCKED -> "Blocked";
        case AI_PASS -> "Awaiting approval";
        case UNABLE_TO_TEST -> "Unable to test";
        default -> throw new IllegalStateException("Invalid test evidence.");
      };
    }

    public boolean passed() {
      return result().equals("Passed") || result().equals("Approved AI pass");
    }

    public boolean failed() {
      return result().equals("Failed") || latest().filter(Kind.AI_FAIL::equals).isPresent();
    }

    boolean selected(Mode mode) {
      return goal.isPresent() && switch (mode) {
        case ALL -> true;
        case FAILED -> failed();
        case UNTESTED -> history.isEmpty() || result().equals("Unable to test");
      };
    }
  }

  public record Card(CandidateTicketDbo snapshot, List<Check> checks) {
    public TicketId id() {
      return snapshot.member();
    }

    public String column() {
      return checks.stream().anyMatch(Check::failed) ? "Test failed"
          : checks.stream().allMatch(Check::passed) ? "Tested OK" : "To test";
    }

    public long count(Predicate<Check> match) {
      return checks.stream().filter(check -> check.goal().isPresent()).filter(match).count();
    }

    public long passed() {
      return count(Check::passed);
    }

    public long failed() {
      return count(Check::failed);
    }
  }

  public ReleaseCandidate release() {
    return ticket.releaseCandidate().orElseThrow();
  }

  public Optional<CandidateEventDbo> decision() {
    return events.stream().filter(CandidateEventDbo::decision).findFirst();
  }

  public List<String> columns() {
    return List.of("To test", "Tested OK", "Test failed");
  }

  public List<Card> column(String name) {
    return cards.stream().filter(card -> card.column().equals(name)).toList();
  }

  public List<CandidateGoalDbo> select(Optional<TicketId> ticketId, Mode mode, Scope scope) {
    return cards.stream().filter(card -> ticketId.isEmpty() || ticketId.get().equals(card.id()))
        .filter(card -> scope == Scope.ALL || (scope == Scope.AI) == card.snapshot().aiTests())
        .flatMap(card -> card.checks().stream()).filter(check -> check.selected(mode))
        .map(check -> check.goal().orElseThrow()).toList();
  }

  public long goals() {
    return cards.stream().mapToLong(card -> card.snapshot().goals()).sum();
  }

  public long noGoals() {
    return cards.stream().filter(card -> card.snapshot().goals() == 0).count();
  }

  public long passed() {
    return cards.stream().mapToLong(Card::passed).sum();
  }

  public long failed() {
    return cards.stream().mapToLong(Card::failed).sum();
  }

  public long eligible() {
    return cards.stream().mapToLong(card -> card.count(Check::eligible)).sum();
  }

  public long outstanding() {
    return goals() - passed() - failed();
  }

  public String warning() {
    final int failures = column("Test failed").size();
    final int pending = column("To test").size();
    return failures == 0 && pending == 0 ? ""
        : count(failures, "failed ticket") + ", " + count(failed(), "failed goal") + ". "
            + count(pending, "ticket") + " to test, " + count(outstanding(), "incomplete goal")
            + ". Approval keeps these results.";
  }

  private static String count(long value, String noun) {
    return value + " " + noun + (value == 1 ? "" : "s");
  }
}
