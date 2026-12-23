package org.tubalabs.canai.board.investigation;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.tubalabs.canai.board.ticket.attachments.AttachmentNames;
import org.tubalabs.canai.board.ticket.attachments.TicketAttachmentUpload;
import org.tubalabs.canai.integration.ai.prompts.PromptInput.Investigation.File;

@RequiredArgsConstructor
final class InvestigationAttachments {
  private final InvestigationFiles files;

  void stage(Path message, UUID turn, List<TicketAttachmentUpload> uploads) throws IOException {
    final Set<UUID> ids = new HashSet<>();
    for (final TicketAttachmentUpload upload : uploads) {
      if (!ids.add(upload.id())) {
        throw new IllegalArgumentException("Repeated attachment ID.");
      }
      final Path dir = message.resolve("attachments").resolve(upload.id().toString());
      files.createDirectories(dir);
      try (final InputStream content = upload.content().open()) {
        final long size = Files.copy(content, dir.resolve("content"));
        files.save(dir.resolve("metadata.yml"), new InvestigationFileDbo(turn, upload.id(),
            AttachmentNames.original(upload.filename()), upload.mimeType(), size));
      }
    }
  }

  List<InvestigationFileDbo> list(TurnDbo turn) throws IOException {
    return list(files.turn(turn), turn.id());
  }

  List<InvestigationFileDbo> list(Path parent, UUID owner) throws IOException {
    final List<InvestigationFileDbo> result = new ArrayList<>();
    for (final Path dir : files.children(parent.resolve("attachments"))) {
      final InvestigationFileDbo item = files.read(dir.resolve("metadata.yml"),
          InvestigationFileDbo.class);
      if (!item.turnId().equals(owner) || !item.id().toString().equals(
          dir.getFileName().toString())) {
        throw new IOException("Invalid message attachment identity.");
      }
      result.add(item);
    }
    return List.copyOf(result);
  }

  Path content(UUID investigation, InvestigationFileDbo file) {
    final Path turn = files.home(investigation).resolve("messages")
        .resolve(file.turnId().toString());
    return file.contribution().map(id -> turn.resolve("live").resolve(id.toString())).orElse(turn)
        .resolve("attachments").resolve(file.id().toString()).resolve("content");
  }

  File reference(UUID investigation, InvestigationFileDbo file) throws IOException {
    final Path path = content(investigation, file);
    files.requireFile(path);
    return new File(file.id().toString(), file.name(), path.toString());
  }
}
