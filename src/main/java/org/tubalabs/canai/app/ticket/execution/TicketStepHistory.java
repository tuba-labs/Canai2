package org.tubalabs.canai.app.ticket.execution;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Stream;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.app.prompts.BoardPromptManager;
import org.tubalabs.canai.board.ticket.TicketDbo;
import org.tubalabs.canai.board.ticket.TicketType;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
import org.tubalabs.canai.board.ticket.boardstate.TicketSubState;
import org.tubalabs.canai.board.ticket.history.TicketTransitionDbo;
import org.tubalabs.canai.board.ticket.persistence.prompts.FilePromptRequests;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptExchange;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptRequestDbo;
import org.tubalabs.canai.board.ticket.work.TicketMergeDbo;
import org.tubalabs.canai.integration.ai.prompts.PromptType;
import org.tubalabs.canai.integration.ai.prompts.contract.InvalidPromptReplyException;
import org.tubalabs.canai.integration.ai.prompts.contract.PromptReply;

@Component
@RequiredArgsConstructor
class TicketStepHistory {
  private final BoardPromptManager prompts;

  static boolean hasAttempts(TicketExecution execution, TicketDbo ticket) {
    return attempts(execution, ticket, false).findFirst().isPresent();
  }

  static Optional<TicketPromptExchange> latest(TicketExecution execution, TicketDbo ticket) {
    return attempts(execution, ticket, true).findFirst();
  }

  static Optional<SavedReply> reusableReply(TicketExecution execution, TicketDbo ticket) {
    if (ticket.ticketSubState().filter(TicketStatus.RUNNING.substate().IMPLEMENTING::equals)
        .isPresent()) {
      final Optional<TicketMergeDbo> staged = TestingSession.active(execution)
          .filter(merge -> merge.implementation().isPresent());
      if (staged.isPresent()) {
        final TicketMergeDbo merge = staged.orElseThrow();
        if (merge.verified().isPresent()) {
          final UUID exchange = merge.implementation().orElseThrow().exchange();
          return Optional.of(new SavedReply(execution.store().prompts().find(ticket.id(), exchange)
              .orElseThrow(), execution.store().promptResponses().find(ticket.id(), exchange)
              .filter(response -> response.successfullyCalled()).orElseThrow().message()));
        }
        if (ticket.ready()) {
          return Optional.empty();
        }
      }
    }
    if (ticket.ready() && ticket.type() == TicketType.SEQUENTIAL) {
      return Optional.empty();
    }
    if (ticket.ready() && ticket.ticketSubState()
        .filter(TicketStatus.RUNNING.substate().CODE_HEALTH::equals).isPresent()) {
      return Optional.empty();
    }
    final Optional<TicketPromptExchange> latest = latest(execution, ticket);
    if (execution.store().currentRetry(ticket.id()).isPresent() || latest
        .flatMap(TicketPromptExchange::response)
        .filter(TicketPromptExchange.Response::successfullyCalled).isEmpty()) {
      return Optional.empty();
    }
    final TicketPromptRequestDbo request = execution.store().prompts()
        .find(ticket.id(), latest.orElseThrow().request().id()).orElseThrow();
    final String response = execution.store().promptResponses().find(ticket.id(), request.id())
        .orElseThrow().message();
    return Optional.of(new SavedReply(request, response));
  }

  private static Stream<TicketPromptExchange> attempts(TicketExecution execution, TicketDbo ticket,
      boolean afterAnswers) {
    final TicketSubState step = ticket.ticketSubState().orElseThrow();
    final TicketTransitionDbo transition = transition(execution);
    // startWork consumes readiness with the first exchange. A newly queued step has none,
    // even if the previous implementation or merge shares its timestamp.
    if (ticket.ready() && ticket.version() == transition.ticketVersion()) {
      return Stream.empty();
    }
    final OffsetDateTime entered = transition.entered();
    final OffsetDateTime cutoff = afterAnswers ? execution.store().input().history(ticket.id())
        .stream().filter(round -> round.step().equals(ticket.ticketSubState()))
        .flatMap(round -> round.resumedAt().stream()).max(OffsetDateTime::compareTo)
        .filter(instant -> instant.isAfter(entered)).orElse(entered) : entered;
    return FilePromptRequests.stepHistory(execution.store().prompts().history(ticket.id()), step)
        .filter(exchange -> !exchange.request().timestamp().isBefore(cutoff));
  }

  static TicketTransitionDbo transition(TicketExecution execution) {
    final List<TicketTransitionDbo> transitions =
        execution.store().history().transitions(execution.id());
    if (!transitions.isEmpty()) {
      return transitions.getLast();
    }
    final TicketDbo ticket = execution.ticket();
    return new TicketTransitionDbo(ticket.id(), execution.lease().token(), ticket.version(),
        ticket.created(), ticket.status(), ticket.ticketSubState(), Optional.empty());
  }

  Optional<String> implementationProgress(TicketExecution execution, TicketDbo ticket) {
    final Optional<String> previous = progress(execution, ticket);
    return TestingSession.active(execution).map(saved -> {
      if (saved.verified().isEmpty() && saved.implementation().isPresent()) {
        final UUID prior = saved.implementation().orElseThrow().exchange();
        return "Testing advanced. Refresh testing, review intervening changes and reassess "
            + "all goals. Recheck affected results. Previous source " + saved.source()
            + ". Prior evidence: "
            + execution.store().aiTests().history(ticket.id()).stream()
                .filter(item -> item.implementation().exchange().equals(prior))
                .map(item -> item.goalId() + " " + item.verdict() + " " + item.comment()).toList();
      }
      final String state = saved.verified().map(head -> "Publication attempted for " + head
          + ". Reconcile with refresh_testing before editing. If PUBLISHED, finish the report.")
          .orElse("Resume combined verification from the ticket checkout.");
      return state + " Saved source " + saved.source() + "."
          + previous.map(text -> "\n" + text).orElse("");
    }).or(() -> previous);
  }

  Optional<String> progress(TicketExecution execution, TicketDbo ticket) {
    return attempts(execution, ticket, false)
        .filter(exchange -> exchange.response().filter(
            TicketPromptExchange.Response::successfullyCalled).isPresent())
        .flatMap(exchange -> execution.store().promptResponses()
            .find(ticket.id(), exchange.request().id())
            .flatMap(response -> progress(exchange.request().type(), response.message()))
            .stream()).filter(value -> !value.isBlank()).findFirst();
  }

  Optional<String> escalation(TicketExecution execution, TicketDbo ticket) {
    if (ticket.type() != TicketType.MICRO_IMPLEMENTATION || ticket.responseVersion() > 0) {
      return Optional.empty();
    }
    return execution.store().prompts().history(ticket.id()).reversed().stream()
        .filter(item -> item.request().type() == PromptType.MICRO_IMPLEMENTATION)
        .findFirst().flatMap(item -> execution.store().promptResponses()
            .find(ticket.id(), item.request().id()))
        .flatMap(response -> progress(PromptType.MICRO_IMPLEMENTATION, response.message()))
        .map(reason -> "Escalated to standard implementation. " + reason);
  }

  Optional<String> previousExecution(TicketExecution execution) {
    return execution.store().prompts().history(execution.id()).reversed().stream()
        .filter(exchange -> exchange.request().type() == PromptType.YOLO_EXECUTE)
        .findFirst().map(exchange -> execution.store().promptResponses()
            .find(execution.id(), exchange.request().id())
            .filter(response -> response.successfullyCalled())
            .flatMap(response -> progress(PromptType.YOLO_EXECUTE, response.message()))
            .filter(value -> !value.isBlank())
            .orElse("Previous execution interrupted or unconfirmed. Check for partial effects."));
  }

  private Optional<String> progress(PromptType type, String text) {
    try {
      return switch (prompts.validateSaved(type, text)) {
        case PromptReply.YoloResult result ->
            Optional.of(result.summary() + "\n" + result.verification());
        case PromptReply.MicroImplementation micro -> Optional.of(
            "The published diff differs from the reviewed files. Inspect and verify all changes.");
        case PromptReply.Escalation escalation -> Optional.of(escalation.reason());
        case PromptReply.Questions questions -> Optional.of(questions.progress());
        case PromptReply.Failure failure -> Optional.of(failure.progress());
        default -> Optional.empty();
      };
    } catch (final InvalidPromptReplyException e) {
      return Optional.empty();
    }
  }

  record SavedReply(TicketPromptRequestDbo request, String message) {
  }
}
