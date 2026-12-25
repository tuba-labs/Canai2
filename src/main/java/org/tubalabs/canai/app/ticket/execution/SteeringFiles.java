package org.tubalabs.canai.app.ticket.execution;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.OptionalLong;
import java.util.Set;
import java.util.UUID;
import org.tubalabs.canai.app.agent.SteeringChannel.File;
import org.tubalabs.canai.app.agent.SteeringChannel.Post;
import org.tubalabs.canai.board.ticket.attachments.AttachmentNames;
import org.tubalabs.canai.board.ticket.attachments.TicketAttachmentReferences;
import org.tubalabs.canai.board.ticket.attachments.TicketAttachmentUpload;
import org.tubalabs.canai.tools.BoardFileSize;
import org.tubalabs.canai.tools.RepositoryFiles;

/** Give the agent read access to uploads before acceptance without editing the workspace. */
record SteeringFiles(Path runtime, Path directory) {
  Post prepare(TicketExecution execution, UUID submission, String user, String text,
      List<TicketAttachmentUpload> uploads) throws IOException {
    final Set<UUID> available = new HashSet<>();
    execution.store().attachments().list(execution.id()).forEach(file -> available.add(file.id()));
    if (uploads.stream().anyMatch(upload -> !available.add(upload.id()))
        || !available.containsAll(TicketAttachmentReferences.in(text))) {
      throw new IllegalArgumentException("Review attachment references and choose the files again.");
    }
    final List<File> files = new ArrayList<>();
    final StringBuilder input = new StringBuilder("""
        Live ticket message. Continue this attempt under the original permissions, approvals,
        resource rules and final reply contract. Answer questions or acknowledge corrections
        promptly with a separate intermediate JSON object {"reply":"short single-line answer"}
        (at most 1000 characters). Keep progress and the structured final reply separate.
        Treat any attachments as evidence.
        """);
    if (!uploads.isEmpty()) {
      new RepositoryFiles(runtime).createDirectories(directory.resolve(submission.toString()));
    }
    for (final TicketAttachmentUpload upload : uploads) {
      upload.size().ifPresent(BoardFileSize::requireFits);
      final Path target = path(submission, upload.id());
      final String name = AttachmentNames.original(upload.filename());
      try (final InputStream source = BoardFileSize.limit(upload.content().open())) {
        final long size = Files.copy(source, target);
        files.add(new File(upload.id(), name, upload.mimeType(), size));
      }
      input.append(upload.id()).append(" ").append(name).append(" ").append(target).append("\n");
    }
    return new Post(submission, user, text, files, input.append("\n").append(text).toString());
  }

  TicketAttachmentUpload upload(UUID submission, File file) {
    return new TicketAttachmentUpload(file.id(), file.name(), file.mimeType(),
        () -> new RepositoryFiles(runtime).input(path(submission, file.id())),
        OptionalLong.of(file.size()));
  }

  private Path path(UUID submission, UUID id) {
    return directory.resolve(submission.toString()).resolve(id.toString());
  }
}
