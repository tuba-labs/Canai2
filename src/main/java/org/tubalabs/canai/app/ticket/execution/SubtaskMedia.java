package org.tubalabs.canai.app.ticket.execution;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.board.ticket.report.ImplementationReport;
import org.tubalabs.canai.board.ticket.report.ImplementationReport.Image;
import org.tubalabs.canai.board.ticket.report.ReportScreenshot;
import org.tubalabs.canai.board.ticket.subtask.SubtaskImage;
import org.tubalabs.canai.board.ticket.subtask.SubtaskImages.Verified;
import org.tubalabs.canai.integration.ai.export.AttemptExports;
import org.tubalabs.canai.integration.ai.export.AttemptExports.Metadata;
import org.tubalabs.canai.integration.ai.export.ExportStorage;
import org.tubalabs.canai.tools.RepositoryFiles;

/** Keep verified snapshots outside the writable report directory for saved replies and handover. */
@Component
record SubtaskMedia(TicketRunFiles files, ExportStorage storage) {
  private static final ObjectMapper JSON = new ObjectMapper();

  private Path report(TicketExecution run, UUID exchange) {
    return files.report(run.board(), run.store().prompts().find(run.id(), exchange).orElseThrow());
  }

  private static String scope(SubtaskCommand command) {
    return command.sequence() + "-" + command.item();
  }

  private static Path snapshots(Path report, SubtaskCommand command) {
    return report.resolveSibling("verified").resolve(scope(command));
  }

  List<Verified> collect(TicketExecution run, UUID exchange, List<Image> screenshots)
      throws IOException {
    final List<Verified> images = new ArrayList<>();
    final Path directory = report(run, exchange);
    new RepositoryFiles(files.runtime().path()).requireDirectory(directory);
    for (final Image image : screenshots) {
      final String name = "media-" + (images.size() + 1) + ".png";
      final SubtaskImage reference = new SubtaskImage(name, UUID.randomUUID(), image.alt());
      images.add(new Verified(reference, ReportScreenshot.read(directory, image)));
    }
    return List.copyOf(images);
  }

  String register(TicketExecution run, UUID exchange, SubtaskCommand command) throws IOException {
    final Path report = report(run, exchange);
    final Path source = report.resolve(scope(command));
    final Path directory = snapshots(report, command);
    final RepositoryFiles local = new RepositoryFiles(files.runtime().path());
    local.requireDirectory(source);
    final List<Image> images = ImplementationReport.validatedImages(command.files().stream()
        .map(name -> new Image(name, "Verification")).toList());
    if (images.isEmpty()) {
      throw new IllegalArgumentException("Supply screenshot names.");
    }
    try (final AttemptExports outputs = storage.open()) {
      final List<Path> previous = local.entries(directory);
      long total = 0;
      for (final Path path : previous) {
        total += local.fileAttributes(path).size();
      }
      final int count = previous.size() + images.size();
      for (final Image image : images) {
        final long size = local.fileAttributes(source.resolve(image.file())).size();
        outputs.checkSelection(count, size, total + size);
        try (final InputStream png = ReportScreenshot.read(source, image).content()) {
          outputs.register("png", "image/png", png, ReportScreenshot::readPng);
        }
        total += outputs.media().getLast().size();
        outputs.checkSelection(count, size, total);
      }
      local.createDirectories(directory);
      for (final Metadata media : outputs.media()) {
        try (final InputStream input = outputs.collect(media.fileId(), media.name())) {
          Files.copy(input, directory.resolve(media.fileId() + "-" + media.name()));
        }
      }
      return JSON.writeValueAsString(outputs.media());
    }
  }

  List<Verified> select(TicketExecution run, UUID exchange, SubtaskCommand command)
      throws IOException {
    if (command.images().isEmpty()) {
      return List.of();
    }
    final Path directory = snapshots(report(run, exchange), command);
    final RepositoryFiles local = new RepositoryFiles(files.runtime().path());
    local.requireDirectory(directory);
    final List<Verified> selected = new ArrayList<>();
    try (final AttemptExports limits = storage.open()) {
      long total = 0;
      for (final SubtaskImage ref : command.images()) {
        final Image image = new Image(ref.fileId() + "-" + ref.name(), ref.alt());
        final long size = local.fileAttributes(directory.resolve(image.file())).size();
        total += size;
        limits.checkSelection(command.images().size(), size, total);
        selected.add(new Verified(ref, ReportScreenshot.read(directory, image)));
      }
    }
    return List.copyOf(selected);
  }
}
