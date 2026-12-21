package org.tubalabs.canai.app.ticket.execution;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.runtime.CanaiRuntimeDirectory;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptRequestDbo;
import org.tubalabs.canai.board.ticket.report.ImplementationReport;
import org.tubalabs.canai.board.ticket.report.ReportScreenshot;
import org.tubalabs.canai.integration.ai.AgentException;
import org.tubalabs.canai.integration.ai.HarnessProgress;
import org.tubalabs.canai.integration.ai.HarnessRequest;
import org.tubalabs.canai.integration.ai.prompts.PromptType;
import org.tubalabs.canai.tools.RepositoryFiles;

/** Derive paths from local run identity, including when recovering a saved reply. */
@Component
record TicketRunFiles(CanaiRuntimeDirectory runtime) {
  HarnessRequest prepare(BoardBaseDbo board, TicketPromptRequestDbo request, Path workspace,
      HarnessRequest.Access access, Consumer<HarnessProgress> updates) {
    final Path directory = request.type().yolo()
        ? workspace.resolveSibling(request.id().toString()) : directory(board, request);
    final HarnessRequest invocation = new HarnessRequest(request.requestedEngine(),
        request.message(), workspace, directory, access, updates);
    if (request.type() == PromptType.YOLO_PLAN) {
      return invocation.toBuilder().operation(HarnessRequest.Operation.YOLO_PLAN).build();
    }
    if (request.type() != PromptType.IMPLEMENTATION
        && request.type() != PromptType.IMPLEMENTATION_RESUME) {
      return invocation;
    }
    final HarnessRequest implementation = invocation.toBuilder()
        .operation(HarnessRequest.Operation.IMPLEMENTATION).build();
    try {
      final RepositoryFiles run = new RepositoryFiles(runtime.path());
      run.createDirectories(directory);
      final Path output = implementation.reportDirectory().orElseThrow();
      Files.createDirectory(output);
      run.requireDirectory(output);
      return implementation;
    } catch (final IOException e) {
      throw new AgentException("Cannot prepare the report directory.", e);
    }
  }

  HarnessRequest classification(TicketPromptRequestDbo request) {
    final Path run = runtime.runs().resolve("classification").resolve(request.id().toString());
    final Path empty = run.resolve("empty");
    try {
      new RepositoryFiles(runtime.path()).createDirectories(run);
      Files.createDirectory(empty);
      return new HarnessRequest(request.requestedEngine(), request.message(), empty, run)
          .toBuilder().operation(HarnessRequest.Operation.TEXT_ONLY).build();
    } catch (final IOException e) {
      throw new AgentException("Cannot prepare the classification workspace.", e);
    }
  }

  List<ReportScreenshot> screenshots(BoardBaseDbo board, TicketPromptRequestDbo request,
      List<ImplementationReport.Image> references) throws IOException {
    final List<ReportScreenshot> images = new ArrayList<>();
    final Path directory = report(board, request);
    for (final ImplementationReport.Image reference : references) {
      images.add(ReportScreenshot.read(directory, reference));
    }
    return List.copyOf(images);
  }

  Path report(BoardBaseDbo board, TicketPromptRequestDbo request) {
    return HarnessRequest.reportDirectory(directory(board, request));
  }

  private Path directory(BoardBaseDbo board, TicketPromptRequestDbo request) {
    return runtime.runs().resolve(board.id()).resolve(request.ticketId().value())
        .resolve(request.id().toString());
  }
}
