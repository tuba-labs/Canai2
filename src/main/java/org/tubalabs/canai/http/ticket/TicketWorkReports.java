package org.tubalabs.canai.http.ticket;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.app.prompts.BoardPromptManager;
import org.tubalabs.canai.board.ticket.TicketDbo;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptExchange;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptRequestDbo;
import org.tubalabs.canai.integration.ai.prompts.contract.InvalidPromptReplyException;
import org.tubalabs.canai.integration.ai.prompts.contract.PromptReply;

/** Read the published iteration's reports from saved exchanges, separately from human verdicts. */
@Component
@RequiredArgsConstructor
class TicketWorkReports {
  private final BoardPromptManager prompts;

  List<Report> read(TicketGitRepoStorage store, TicketDbo ticket,
      List<TicketPromptExchange> history) {
    if (ticket.responseVersion() == 0
        || (ticket.status() != TicketStatus.TEST && ticket.status() != TicketStatus.DONE)) {
      return List.of();
    }
    final List<Report> reports = new ArrayList<>();
    for (final TicketPromptExchange exchange : history.reversed()) {
      final TicketPromptExchange.Request request = exchange.request();
      switch (request.type()) {
        case TEST_FEATURE -> {
          return report(store, request, "Test feature").stream().toList();
        }
        case YOLO_EXECUTE -> {
          return report(store, request, "YOLO execution").stream().toList();
        }
        case REVERT, REVERT_RESUME -> {
          return report(store, request, "Revert").stream().toList();
        }
        case MERGE, MERGE_RESUME -> {
          if (reports.isEmpty()) {
            report(store, request, "Merge").ifPresent(reports::add);
          }
        }
        case MICRO_IMPLEMENTATION -> {
          report(store, request, "Micro implementation").ifPresent(reports::addFirst);
          return List.copyOf(reports);
        }
        case IMPLEMENTATION, IMPLEMENTATION_RESUME -> {
          report(store, request, "Implementation").ifPresent(reports::addFirst);
          return List.copyOf(reports);
        }
        default -> { }
      }
    }
    return List.copyOf(reports);
  }

  private Optional<Report> report(TicketGitRepoStorage store, TicketPromptExchange.Request header,
      String label) {
    final TicketId id = header.ticketId();
    final TicketPromptRequestDbo request = store.prompts().find(id, header.id()).orElseThrow();
    return store.promptResponses().find(id, header.id()).flatMap(response -> {
      if (!response.successfullyCalled()) {
        return Optional.empty();
      }
      try {
        return switch (prompts.validateSaved(request, response.message())) {
          case PromptReply.FeatureReport work -> Optional.of(new Report(label,
              work.checks().stream().map(check -> check.verdict().replace('_', ' ') + " · "
                  + check.request() + "\n" + check.observed())
                  .collect(Collectors.joining("\n\n"))));
          case PromptReply.YoloResult work -> Optional.of(new Report(label,
              work.summary() + "\n\nVerification\n" + work.verification()));
          case PromptReply.MicroImplementation work ->
              Optional.of(new Report(label, work.evidence()));
          case PromptReply.Implementation work -> Optional.of(new Report(label, work.summary()));
          case PromptReply.GitChange git -> Optional.of(new Report(label, git.summary()));
          default -> Optional.empty();
        };
      } catch (final InvalidPromptReplyException ignored) {
        return Optional.empty();
      }
    });
  }

  record Report(String step, String summary) {
  }
}
