package org.tubalabs.canai.app.ticket.execution;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Supplier;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.app.agent.AgentObservation;
import org.tubalabs.canai.app.ai.HarnessRunManager;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.app.context.RepositoryContexts;
import org.tubalabs.canai.app.prompts.BoardPromptManager;
import org.tubalabs.canai.app.report.video.VideoCapture;
import org.tubalabs.canai.app.ticket.conversation.TicketSessionStore;
import org.tubalabs.canai.app.usage.Attempt;
import org.tubalabs.canai.board.ticket.evidence.EvidenceText;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptRequestDbo;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptResponseDbo;
import org.tubalabs.canai.board.ticket.report.ImplementationReport;
import org.tubalabs.canai.board.ticket.work.TicketLeaseDbo.AgentRun;
import org.tubalabs.canai.integration.ai.AgentException;
import org.tubalabs.canai.integration.ai.Harness;
import org.tubalabs.canai.integration.ai.HarnessProgress;
import org.tubalabs.canai.integration.ai.HarnessRegistry;
import org.tubalabs.canai.integration.ai.HarnessRequest;
import org.tubalabs.canai.integration.ai.HarnessRequest.Access;
import org.tubalabs.canai.integration.ai.HarnessResult;
import org.tubalabs.canai.integration.ai.HarnessRun;
import org.tubalabs.canai.integration.ai.activity.ActivityInterval;
import org.tubalabs.canai.integration.ai.activity.RunMeasurement;
import org.tubalabs.canai.integration.ai.preparation.Preparation.Phase;
import org.tubalabs.canai.integration.ai.preparation.PreparationTimer.Span;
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
  private final TicketPauses pauses;
  private final HarnessRunManager runs;
  private final TicketSessionStore sessions;
  private final TestingOperations testing;
  private final TicketKnowledgeUsage knowledge;
  private final RepositoryContexts contexts;
  private final TicketSteering steering;
  private final BoardPromptManager prompts;

  boolean testingUnavailable(BoardBaseDbo board, TicketPromptRequestDbo request) {
    return harnesses.find(request.requestedEngine().harness())
        .filter(harness -> harness.testingUnavailable(files.directory(board, request)))
        .isPresent();
  }

  public PromptReply run(BoardBaseDbo board, RenderedPrompt prompt, TicketPromptRequestDbo request,
      Access access, Consumer<TicketPromptResponseDbo> record, Consumer<HarnessProgress> updates)
      throws IOException {
    return run(board, prompt, request, access, record, updates, Attempt.ticket(board.id(), request));
  }

  public PromptReply run(BoardBaseDbo board, RenderedPrompt prompt, TicketPromptRequestDbo request,
      Access access, Consumer<TicketPromptResponseDbo> record, Consumer<HarnessProgress> updates,
      Attempt usage) throws IOException {
    if (request.type().yolo() || access == Access.YOLO) {
      throw new AgentException("YOLO requires a ticket worker.");
    }
    return run(board, prompt, request, access, boards.checkoutDirectory(board),
        (response, failure, intervals) -> record.accept(response), (process, timeout) -> {},
        updates, Optional.empty(), Optional.empty(), usage);
  }

  PromptReply run(TicketExecution execution, RenderedPrompt prompt, TicketPromptRequestDbo request,
      Access access, Path workspace, AttemptDiagnostics attempt) {
    final boolean implementation = request.type() == PromptType.IMPLEMENTATION
        || request.type() == PromptType.IMPLEMENTATION_RESUME;
    final int iteration = implementation ? execution.ticket().responseVersion() + 1 : 0;
    final Optional<TicketAgentTurn> managed = TicketAgentTurn.managed(execution, request, attempt);
    Optional<String> video = Optional.empty();
    try (final TestingOperations.Binding ignored =
        testing.bind(execution, request, prompt.contract(), attempt)) {
      final PromptReply reply = run(execution.board(), prompt, request, access, workspace,
          (response, failure, intervals) -> {
            if (failure.isEmpty() || failure.get() != HarnessFailure.UNAVAILABLE
                && failure.get() != HarnessFailure.START) {
              knowledge.record(execution, request, Optional.of(response));
            }
            execution.record(response, failure.map(reason -> reason.diagnostic(attempt)), intervals);
            managed.ifPresent(TicketAgentTurn::recorded);
          }, execution::track, update -> {}, managed, Optional.of(execution),
          Attempt.ticket(execution.board().id(), request));
      if (reply instanceof PromptReply.Implementation work) {
        video = work.report().flatMap(ImplementationReport::video);
      }
      return reply;
    } finally {
      if (implementation && (managed.isEmpty()
          || execution.store().promptResponses().find(request.ticketId(), request.id()).isPresent())) {
        new VideoCapture(execution.board(), execution.store().checkout()).stage(
            files.runtime().path(), files.report(execution.board(), request), execution.id(),
            request.id(), iteration, video);
      }
    }
  }

  @FunctionalInterface
  private interface Recorder {
    void accept(TicketPromptResponseDbo response, Optional<HarnessFailure> failure,
        List<ActivityInterval> intervals);
  }

  boolean supportsCorrection(TicketPromptRequestDbo request) {
    return harnesses.find(request.requestedEngine().harness())
        .filter(Harness::enabled).filter(Harness::supportsTextOnly).isPresent();
  }

  String correct(TicketExecution execution, TicketPromptRequestDbo request,
      AttemptDiagnostics attempt) {
    request.correctionOf().orElseThrow();
    final Completion completion = invoke(execution.board(), request, Access.READ_ONLY,
        (response, failure, intervals) -> execution.record(response,
            failure.map(reason -> reason.diagnostic(attempt)), intervals),
        execution::track, () -> files.textOnly(request), Optional.empty(), Optional.empty(),
        Attempt.ticket(execution.board().id(), request));
    final HarnessResult result = completion.result();
    execution.record(new TicketPromptResponseDbo(request.ticketId(), request.id(), true,
        result.response(), completion.finished(), result.usedEngine(), result.usage(),
        Optional.empty(), completion.measurement().map(RunMeasurement::timing)),
        Optional.empty(), completion.measurement().map(RunMeasurement::intervals)
            .orElseGet(List::of));
    return result.response();
  }

  TicketPromptResponseDbo classify(TicketExecution execution, TicketPromptRequestDbo request) {
    final Completion completion = invoke(execution.board(), request, Access.READ_ONLY,
        (response, failure, intervals) -> execution.record(response), execution::track,
        () -> files.textOnly(request), Optional.empty(), Optional.of(execution),
        Attempt.ticket(execution.board().id(), request));
    final HarnessResult result = completion.result();
    return new TicketPromptResponseDbo(request.ticketId(), request.id(), true,
        result.response(), OffsetDateTime.now(ZoneOffset.UTC), result.usedEngine(), result.usage(),
        Optional.empty(), completion.measurement().map(RunMeasurement::timing));
  }

  private record Completion(HarnessResult result, Optional<RunMeasurement> measurement,
                            OffsetDateTime finished) {
  }

  private PromptReply run(BoardBaseDbo board, RenderedPrompt prompt, TicketPromptRequestDbo request,
      Access access, Path workspace, Recorder record,
      BiConsumer<ProcessHandle, Duration> track, Consumer<HarnessProgress> updates,
      Optional<TicketAgentTurn> managed, Optional<TicketExecution> worker, Attempt usage) {
    if ((access == Access.YOLO) != (request.type() == PromptType.YOLO_EXECUTE)) {
      throw new AgentException("Unrestricted access requires a YOLO execution request.");
    }
    if ((request.type() == PromptType.DREAMING || request.type() == PromptType.CODE_HEALTH
        || request.type() == PromptType.YOLO_PLAN || request.type() == PromptType.REPAIR
        || request.type().maintenance())
        && access != Access.READ_ONLY) {
      throw new AgentException("This step requires a read-only harness.");
    }
    final Completion completion = invoke(board, request, access, record, track,
        () -> files.prepare(board, request, workspace, access, updates), managed, worker,
        usage);
    final HarnessResult result = completion.result();
    final Optional<RunMeasurement> measurement = completion.measurement();
    final String message = prompt.type() == PromptType.REPAIR
        ? repairResponse(prompt, result.response())
        : prompt.type().maintenance() || prompt.type().yolo()
            || prompt.type() == PromptType.CODE_HEALTH ? privateResponse(prompt, result.response())
        : result.response();
    if (!prompt.type().yolo()) {
      sessions.record(board.id(), request, result);
    }
    record.accept(new TicketPromptResponseDbo(request.ticketId(), request.id(), true,
        message, completion.finished(), result.usedEngine(), result.usage(),
        result.threadId().map(UUID::toString), measurement.map(RunMeasurement::timing)),
        Optional.empty(), measurement.map(RunMeasurement::intervals).orElseGet(List::of));
    return prompt.validateReply(message);
  }

  private Completion invoke(BoardBaseDbo board, TicketPromptRequestDbo request, Access access,
      Recorder record, BiConsumer<ProcessHandle, Duration> track, Supplier<HarnessRequest> prepare,
      Optional<TicketAgentTurn> managed, Optional<TicketExecution> worker, Attempt usage) {
    final HarnessResult result;
    Optional<RunMeasurement> measurement = Optional.empty();
    HarnessFailure phase = HarnessFailure.UNAVAILABLE;
    Duration timeout = Duration.ZERO;
    final TicketWorkCandidate.Key key = new TicketWorkCandidate.Key(board.id(), request.ticketId());
    final Optional<TicketConversation> conversation = worker
        .filter(value -> request.type().supportsSteering() && request.type().access() == access)
        .map(value -> new TicketConversation(value, request, files, prompts));
    AgentObservation remote = null;
    boolean paused = false;
    try {
      final HarnessRun run;
      final Optional<AgentRun> pending = managed.flatMap(TicketAgentTurn::pending);
      if (pending.isPresent()) {
        timeout = Duration.ofMillis(pending.orElseThrow().timeoutMs());
        run = runs.attach(board, request, () -> managed.orElseThrow().client().attach(request.id()));
      } else {
        final Harness harness = harnesses.find(request.requestedEngine().harness())
            .filter(Harness::enabled)
            .filter(candidate -> request.correctionOf().isPresent()
                || request.type() != PromptType.DREAMING
                && request.type() != PromptType.CODE_HEALTH || candidate.supportsBoardMcp())
            .filter(candidate -> access != Access.REPOSITORY_CLEANUP
                || candidate.supportsRepositoryCleanup())
            .orElseThrow(() -> new AgentException("The requested harness is unavailable."));
        phase = HarnessFailure.START;
        final Duration limit = harness.runTimeout();
        timeout = request.type() == PromptType.TICKET_CLASSIFICATION && limit.toSeconds() >= 30
            ? Duration.ofSeconds(30) : limit;
        final HarnessRequest invocation;
        try (final Span ignored = worker.map(value -> value.timer().measure(Phase.PROMPT))
            .orElse(() -> {})) {
          final HarnessRequest ordinary = prepare.get();
          invocation = ordinary.toBuilder().timer(worker.map(TicketExecution::timer))
              .leaveWorkOpen(access == Access.YOLO && worker.filter(TicketExecution::leaveWorkOpen)
                  .isPresent())
              .responseText(conversation.filter(value -> managed.isEmpty())
                  .map(TicketConversation::channel))
              .repositoryFork(ordinary.operation() == HarnessRequest.Operation.IMPLEMENTATION
                  ? contexts.fork(board, ordinary, Optional.empty(), request.type()) : Optional.empty()).build();
        }
        final Duration budget = timeout;
        run = runs.start(harness, invocation, board, request, timeout,
            managed.map(turn -> turn.start(harness, invocation, budget)), usage);
      }
      phase = HarnessFailure.RUN;
      try {
        if (pending.isEmpty() && (!(run instanceof AgentObservation agent)
            || !agent.launchFailed())) {
          worker.ifPresent(value -> knowledge.record(value, request, Optional.empty()));
        }
        progress.start(board.id(), request, run, conversation.flatMap(TicketConversation::subtasks));
        conversation.ifPresent(value -> {
          value.started(run);
          steering.open(key, value);
        });
        final Optional<ProcessHandle> process = run.process();
        if (process.isPresent()) {
          track.accept(process.orElseThrow(), timeout);
        }
        worker.ifPresent(value -> value.preparation().record(value, request, Optional.of(run)));
        worker.ifPresent(value -> pauses.register(key, request, run, managed));
        if (managed.isPresent() && run instanceof AgentObservation observation) {
          remote = observation;
          result = observation.collect(message ->
              conversation.ifPresent(value -> value.save(message)));
        } else {
          result = HarnessRun.await(run, timeout);
        }
      } catch (final RuntimeException e) {
        if (remote == null) {
          runs.cancel(run);
        }
        throw e;
      } finally {
        paused = pauses.finished(key, request.id());
        conversation.ifPresent(value -> steering.close(key, value));
        progress.stop(board.id(), request, run);
        measurement = RunMeasurement.read(run);
        worker.ifPresent(value -> value.preparation().record(value, request, Optional.of(run)));
      }
    } catch (final AgentException e) {
      if (phase != HarnessFailure.RUN) {
        worker.ifPresent(value -> value.preparation().record(value, request, Optional.empty()));
      }
      if (!Thread.currentThread().isInterrupted()) {
        if (remote != null && remote.launchFailed()) {
          phase = HarnessFailure.START;
        }
        if (remote != null) {
          paused = paused && remote.cancelled();
        }
        final Optional<HarnessFailure> failure = paused ? Optional.empty()
            : Optional.of(phase.details(e, timeout));
        final TicketPromptResponseDbo response = failed(request,
            failure.map(HarnessFailure::observed).orElse("Paused by user."))
            .toBuilder().paused(paused).timestamp(finished(remote))
            .timing(measurement.map(RunMeasurement::timing)).build();
        record.accept(response, failure,
            measurement.map(RunMeasurement::intervals).orElseGet(List::of));
      }
      throw e;
    }
    return new Completion(result, measurement, finished(remote));
  }

  private static OffsetDateTime finished(AgentObservation run) {
    return run == null ? OffsetDateTime.now(ZoneOffset.UTC) : run.finished().atOffset(ZoneOffset.UTC);
  }

  private static String privateResponse(RenderedPrompt prompt, String message) {
    try {
      final PromptReply reply = prompt.validateReply(message);
      final String filtered = prompt.type() == PromptType.CODE_HEALTH
          ? EvidenceText.safe(reply.toString()) : RepairEvidence.safe(reply.toString());
      if (reply.toString().equals(filtered)) {
        return message;
      }
      return "Sensitive response withheld.";
    } catch (final InvalidPromptReplyException invalid) {
      return "Invalid response withheld.";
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
