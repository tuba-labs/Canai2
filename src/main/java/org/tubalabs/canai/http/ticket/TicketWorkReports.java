package org.tubalabs.canai.http.ticket;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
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
import org.tubalabs.canai.board.ticket.report.ImplementationReport;
import org.tubalabs.canai.board.ticket.report.ReportImageDbo;
import org.tubalabs.canai.board.ticket.work.TicketMergeDbo;
import org.tubalabs.canai.integration.ai.prompts.PromptType;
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
          return report(store, ticket, request, "Test feature").stream().toList();
        }
        case YOLO_EXECUTE -> {
          return report(store, ticket, request, "YOLO execution").stream().toList();
        }
        case REVERT, REVERT_RESUME -> {
          return report(store, ticket, request, "Revert").stream().toList();
        }
        case MERGE, MERGE_RESUME -> {
          if (reports.isEmpty()) {
            report(store, ticket, request, "Merge").ifPresent(reports::add);
          }
        }
        case MICRO_IMPLEMENTATION, IMPLEMENTATION, IMPLEMENTATION_RESUME -> {
          final String label = request.type() == PromptType.MICRO_IMPLEMENTATION
              ? "Micro implementation" : "Implementation";
          report(store, ticket, request, label).ifPresent(reports::addFirst);
          return List.copyOf(reports);
        }
        default -> { }
      }
    }
    return List.copyOf(reports);
  }

  byte[] image(TicketGitRepoStorage store, TicketId key, UUID imageId) {
    return store.readSnapshot(key, () -> {
      final TicketDbo ticket = store.tickets().find(key).orElseThrow();
      final Screenshot image = read(store, ticket, store.prompts().history(key)).stream()
          .flatMap(report -> report.images().stream())
          .filter(item -> item.id().equals(imageId)).findFirst().orElseThrow();
      return store.reportImages().png(key, image.exchange(), image.reference().file());
    });
  }

  private Optional<Report> report(TicketGitRepoStorage store, TicketDbo ticket,
      TicketPromptExchange.Request header, String label) {
    final TicketId id = ticket.id();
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
          case PromptReply.MicroImplementation work -> Optional.of(new Report(label,
              work.evidence(), screenshots(store, ticket, header.id(), work.images())));
          case PromptReply.Implementation work -> Optional.of(new Report(label, work.summary(),
              screenshots(store, ticket, header.id(),
                  work.report().map(ImplementationReport::images).orElse(List.of()))));
          case PromptReply.GitChange git -> Optional.of(new Report(label, git.summary()));
          default -> Optional.empty();
        };
      } catch (final InvalidPromptReplyException ignored) {
        return Optional.empty();
      }
    });
  }

  private static List<Screenshot> screenshots(TicketGitRepoStorage store, TicketDbo ticket,
      UUID exchange, List<ImplementationReport.Image> images) {
    final int iteration = ticket.responseVersion();
    if (images.isEmpty() || store.tested(ticket.id(), iteration)
        .filter(merge -> merge.publicationIteration().orElse(iteration) == iteration)
        .flatMap(TicketMergeDbo::screenshotExchange).filter(exchange::equals).isEmpty()) {
      return List.of();
    }
    return images.stream().map(image -> new Screenshot(exchange, image)).toList();
  }

  record Report(String step, String summary, List<Screenshot> images) {
    Report(String step, String summary) {
      this(step, summary, List.of());
    }
  }

  record Screenshot(UUID exchange, ImplementationReport.Image reference) {
    public UUID id() {
      return ReportImageDbo.key(exchange, reference.file());
    }
  }
}
