package org.tubalabs.canai.app.ticket.execution;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.runtime.CanaiRuntimeDirectory;
import org.tubalabs.canai.app.ticket.execution.TicketStepAttempts.Result;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptRequestDbo;
import org.tubalabs.canai.board.ticket.report.ImplementationReport;
import org.tubalabs.canai.board.ticket.report.ReportScreenshot;
import org.tubalabs.canai.integration.ai.AgentException;
import org.tubalabs.canai.integration.ai.HarnessProgress;
import org.tubalabs.canai.integration.ai.HarnessRequest;
import org.tubalabs.canai.tools.RepositoryFiles;

/** Derive paths from local run identity, including when recovering a saved reply. */
@Component
@Slf4j
record TicketRunFiles(CanaiRuntimeDirectory runtime) {
  HarnessRequest prepare(BoardBaseDbo board, TicketPromptRequestDbo request, Path workspace,
      HarnessRequest.Access access, Consumer<HarnessProgress> updates) {
    final Path directory = request.type().yolo()
        ? workspace.resolveSibling(request.id().toString()) : directory(board, request);
    final HarnessRequest invocation = new HarnessRequest(request.requestedEngine(),
        request.message(), workspace, directory, access, updates)
        .toBuilder().operation(request.type().operation()).build();
    if (invocation.reportDirectory().isEmpty()) {
      return invocation;
    }
    try {
      final RepositoryFiles run = new RepositoryFiles(runtime.path());
      run.createDirectories(directory);
      final Path output = invocation.reportDirectory().orElseThrow();
      Files.createDirectory(output);
      run.requireDirectory(output);
      return invocation;
    } catch (final IOException e) {
      throw new AgentException("Cannot prepare the report directory.", e);
    }
  }

  HarnessRequest textOnly(TicketPromptRequestDbo request) {
    final Path run = runtime.runs().resolve(request.correctionOf().isPresent()
        ? "correction" : "classification").resolve(request.id().toString());
    final Path empty = run.resolve("empty");
    try {
      new RepositoryFiles(runtime.path()).createDirectories(run);
      Files.createDirectory(empty);
      return new HarnessRequest(request.requestedEngine(), request.message(), empty, run)
          .toBuilder().operation(HarnessRequest.Operation.TEXT_ONLY).build();
    } catch (final IOException e) {
      throw new AgentException("Cannot prepare the isolated text workspace.", e);
    }
  }

  Optional<List<ReportScreenshot>> screenshots(TicketExecution execution, Result result,
      List<ImplementationReport.Image> references) {
    final List<ReportScreenshot> images = new ArrayList<>();
    final Path directory = report(execution.board(), result.request());
    try {
      for (final ImplementationReport.Image reference : references) {
        images.add(ReportScreenshot.read(directory, reference));
      }
      return Optional.of(List.copyOf(images));
    } catch (final IOException e) {
      log.warn("Cannot import report images for {}", execution.id(), e);
      TicketStepAttempts.invalid(execution, result.diagnostics().reportImage(),
          "A screenshot is missing, unsafe or invalid. Check the report directory and retry.");
      return Optional.empty();
    }
  }

  Path report(BoardBaseDbo board, TicketPromptRequestDbo request) {
    final Path run = directory(board, request);
    return HarnessRequest.reportDirectory(request.correctionOf()
        .map(original -> run.resolveSibling(original.toString())).orElse(run));
  }

  Path directory(BoardBaseDbo board, TicketPromptRequestDbo request) {
    return runtime.runs().resolve(board.id()).resolve(request.ticketId().value())
        .resolve(request.id().toString());
  }
}
