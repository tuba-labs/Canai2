package org.tubalabs.canai.http.ticket;

import java.util.ArrayList;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.function.Consumer;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import org.tubalabs.canai.board.ticket.TicketFields;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketOptimisticLockingException;
import org.tubalabs.canai.board.ticket.persistence.TicketStorageException;
import org.tubalabs.canai.board.ticket.testablegoal.TicketTestResponseService;
import org.tubalabs.canai.board.ticket.testablegoal.TicketTestResponseService.Confirmation;
import org.tubalabs.canai.integration.ai.HarnessProgress;

@Slf4j
final class ManualTestApprovalBatch {
  private final String board;
  private final TicketTestResponseService responses;
  private final String tester;
  private final List<Selection> checks;

  ManualTestApprovalBatch(String board, TicketTestResponseService responses, String tester,
      List<String> selected, boolean approveAllGoals) {
    this.board = board;
    this.responses = responses;
    this.tester = tester;
    checks = selected.stream().map(value -> Selection.parse(value, approveAllGoals))
        .distinct().toList();
  }

  List<TicketId> tickets() {
    return checks.stream().map(Selection::ticket).toList();
  }

  Result run(Consumer<HarnessProgress> updates) {
    final List<String> issues = new ArrayList<>();
    final int total = checks.size();
    for (int done = 0; done < total; done++) {
      final Selection check = checks.get(done);
      updates.accept(new HarnessProgress(OptionalInt.of(100 * done / total),
          done + " of " + total + " processed. Checking " + check.ticket() + "…"));
      try {
        if (!responses.approve(check.ticket(), check.iteration(), tester, check.confirmed())) {
          issues.add(check.ticket() + " needs individual review of its goals.");
        }
      } catch (final TicketOptimisticLockingException | NoSuchElementException e) {
        issues.add(check.ticket() + " changed and was skipped.");
      } catch (final TicketStorageException e) {
        log.error("Could not approve tests for {} on board {}", check.ticket(), board, e);
        issues.add("Could not save results for " + check.ticket() + ". See Problems.");
      }
    }
    return new Result(total, issues);
  }

  record Result(int total, List<String> issues) {
  }

  private record Selection(TicketId ticket, int iteration, Optional<Confirmation> confirmed) {
    static Selection parse(String value, boolean approveAllGoals) {
      final String[] parts = value.split(":", -1);
      try {
        final int iteration = parts.length > 1 ? Integer.parseInt(parts[1]) : 0;
        if (iteration < 1 || parts.length > 3 || approveAllGoals && parts.length != 3) {
          throw new IllegalArgumentException("Expected a ticket and positive testing iteration.");
        }
        final Optional<Confirmation> confirmed = parts.length == 3
            ? Optional.of(new Confirmation(TicketFields.uuid(parts[2]), approveAllGoals))
            : Optional.empty();
        return new Selection(new TicketId(parts[0]), iteration, confirmed);
      } catch (final IllegalArgumentException e) {
        throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid test selection", e);
      }
    }
  }
}
