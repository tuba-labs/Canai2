package org.tubalabs.canai.app.ticket.execution;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.app.ai.HarnessRunManager;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.app.report.video.VideoCapture;
import org.tubalabs.canai.app.ticket.conversation.TicketSessionStore;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptRequestDbo;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptResponseDbo;
import org.tubalabs.canai.board.ticket.report.ImplementationReport;
import org.tubalabs.canai.integration.ai.AgentException;
import org.tubalabs.canai.integration.ai.Harness;
import org.tubalabs.canai.integration.ai.HarnessProgress;
import org.tubalabs.canai.integration.ai.HarnessRegistry;
import org.tubalabs.canai.integration.ai.HarnessRequest;
import org.tubalabs.canai.integration.ai.HarnessRequest.Access;
import org.tubalabs.canai.integration.ai.HarnessResult;
import org.tubalabs.canai.integration.ai.HarnessRun;
import org.tubalabs.canai.integration.ai.RunTiming;
import org.tubalabs.canai.integration.ai.prompts.PromptType;
import org.tubalabs.canai.integration.ai.prompts.RenderedPrompt;
import org.tubalabs.canai.integration.ai.prompts.contract.InvalidPromptReplyException;
import org.tubalabs.canai.integration.ai.prompts.contract.PromptReply;

@Component
@RequiredArgsConstructor(access = AccessLevel.PACKAGE)
public class TicketHarnessRunner {
  private final HarnessRegistry harnesses;
  private final TicketRunFiles files;
  private final BoardBaseService boards;
  private final TicketProgress progress;
  private final HarnessRunManager runs;
  private final TicketSessionStore sessions;

  public PromptReply run(BoardBaseDbo board, RenderedPrompt prompt, TicketPromptRequestDbo request,
      Access access, Consumer<TicketPromptResponseDbo> record, Consumer<HarnessProgress> updates)
      throws IOException {
    return run(board, prompt, request, access, boards.checkoutDirectory(board),
        (response, failure) -> record.accept(response), (process, timeout) -> {}, updates);
  }

  PromptReply run(TicketExecution execution, RenderedPrompt prompt, TicketPromptRequestDbo request,
      Access access, Path workspace, AttemptDiagnostics attempt) {
    final boolean implementation = request.type() == PromptType.IMPLEMENTATION
        || request.type() == PromptType.IMPLEMENTATION_RESUME;
    final int iteration = implementation ? execution.ticket().responseVersion() + 1 : 0;
    Optional<String> video = Optional.empty();
    try {
      final PromptReply reply = run(execution.board(), prompt, request, access, workspace,
          (response, failure) -> execution.record(response,
              failure.map(reason -> reason.diagnostic(attempt))), execution::track, update -> {});
      if (reply instanceof PromptReply.Implementation work) {
        video = work.report().flatMap(ImplementationReport::video);
      }
      return reply;
    } finally {
      if (implementation) {
        new VideoCapture(execution.board(), execution.store().checkout()).stage(
            files.runtime().path(), files.report(execution.board(), request), execution.id(),
            request.id(), iteration, video);
      }
    }
  }

  private PromptReply run(BoardBaseDbo board, RenderedPrompt prompt, TicketPromptRequestDbo request,
      Access access, Path workspace,
      BiConsumer<TicketPromptResponseDbo, Optional<HarnessFailure>> record,
      BiConsumer<ProcessHandle, Duration> track, Consumer<HarnessProgress> updates) {
    if ((request.type() == PromptType.REPAIR || request.type().maintenance())
        && access != Access.READ_ONLY) {
      throw new AgentException("Repairs and maintenance require a read-only harness.");
    }
    final HarnessResult result;
    Optional<RunTiming> timing = Optional.empty();
    HarnessFailure phase = HarnessFailure.UNAVAILABLE;
    Duration timeout = Duration.ZERO;
    try {
      final Harness harness = harnesses.find(request.requestedEngine().harness())
          .filter(Harness::enabled)
          .filter(candidate -> access != Access.REPOSITORY_CLEANUP
              || candidate.supportsRepositoryCleanup())
          .orElseThrow(() -> new AgentException("The requested harness is unavailable."));
      phase = HarnessFailure.START;
      timeout = harness.runTimeout();
      final HarnessRequest invocation = files.prepare(board, request, workspace, access, updates);
      final HarnessRun run = runs.start(harness, invocation, board, request, timeout);
      phase = HarnessFailure.RUN;
      try {
        progress.start(board.id(), request, run);
        final Optional<ProcessHandle> process = run.process();
        if (process.isPresent()) {
          track.accept(process.orElseThrow(), timeout);
        }
        result = HarnessRun.await(run, timeout);
      } catch (final RuntimeException e) {
        runs.cancel(run);
        throw e;
      } finally {
        progress.stop(board.id(), request, run);
        timing = run.timing();
      }
    } catch (final AgentException e) {
      if (!Thread.currentThread().isInterrupted()) {
        final HarnessFailure failure = phase.details(e, timeout);
        final TicketPromptResponseDbo response = failed(request, failure.observed())
            .toBuilder().timing(timing).build();
        record.accept(response, Optional.of(failure));
      }
      throw e;
    }
    final String message = prompt.type() == PromptType.REPAIR
        ? repairResponse(prompt, result.response())
        : prompt.type().maintenance() ? maintenanceResponse(prompt, result.response())
        : result.response();
    sessions.record(board.id(), request, result);
    record.accept(new TicketPromptResponseDbo(request.ticketId(), request.id(), true,
        message, OffsetDateTime.now(ZoneOffset.UTC), result.usedEngine(), result.usage(),
        result.threadId().map(UUID::toString), timing), Optional.empty());
    return prompt.validateReply(message);
  }

  private static String maintenanceResponse(RenderedPrompt prompt, String message) {
    try {
      final PromptReply reply = prompt.validateReply(message);
      if (reply.toString().equals(RepairEvidence.safe(reply.toString()))) {
        return message;
      }
      return "Sensitive maintenance response withheld.";
    } catch (final InvalidPromptReplyException invalid) {
      return "Invalid maintenance response withheld.";
    }
  }

  private static String repairResponse(RenderedPrompt prompt, String message) {
    try {
      final PromptReply.Repair plan = (PromptReply.Repair) prompt.validateReply(message);
      if (plan.summary().equals(RepairEvidence.safe(plan.summary()))
          && plan.replacements().stream().allMatch(edit ->
              edit.before().equals(RepairEvidence.safe(edit.before()))
                  && edit.after().equals(RepairEvidence.safe(edit.after()))
                  && edit.path().equals(RepairEvidence.safe(edit.path())))) {
        return message;
      }
      return "Sensitive repair response withheld.";
    } catch (final InvalidPromptReplyException invalid) {
      return "Invalid repair response withheld.";
    }
  }

  static TicketPromptResponseDbo failed(TicketPromptRequestDbo request, String message) {
    return new TicketPromptResponseDbo(request.ticketId(), request.id(), false, message,
        OffsetDateTime.now(ZoneOffset.UTC), Optional.empty(), Optional.empty(), Optional.empty());
  }
}
