package org.tubalabs.canai.board.investigation;

import java.io.BufferedInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URLConnection;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.tubalabs.canai.board.ticket.attachments.AttachmentNames;
import org.tubalabs.canai.board.ticket.attachments.TicketAttachmentUpload;
import org.tubalabs.canai.integration.ai.export.AttemptExports;
import org.tubalabs.canai.integration.ai.export.ExportException;
import org.tubalabs.canai.integration.ai.prompts.PromptInput.Investigation.File;
import org.tubalabs.canai.integration.ai.prompts.contract.AnswerFile;

@RequiredArgsConstructor
final class InvestigationAttachments {
  private final InvestigationFiles files;

  void stageAnswer(Conversation.Turn turn, List<AnswerFile> answer, AttemptExports outputs)
      throws IOException {
    final List<TicketAttachmentUpload> uploads = new ArrayList<>();
    long total = 0;
    try {
      for (final AnswerFile file : answer) {
        final int size = outputs.size(file.fileId(), file.name());
        total += size;
        outputs.checkSelection(answer.size(), size, total);
        uploads.add(new TicketAttachmentUpload(file.name(), "application/octet-stream",
            () -> outputs.collect(file.fileId(), file.name())));
      }
    } catch (final ExportException e) {
      throw new InvestigationConflict(e.getMessage(), e);
    }
    stage(files.attempt(turn.message(), turn.attempt()), turn.message().id(), uploads, true);
  }

  List<InvestigationFileDbo> answer(TurnDbo turn, ExchangeDbo exchange, List<AnswerFile> answer)
      throws IOException {
    final List<String> names = answer.stream().map(AnswerFile::name).toList();
    return list(files.attempt(turn, exchange), turn.id()).stream()
        .filter(file -> names.contains(file.name()))
        .sorted(Comparator.comparingInt(file -> names.indexOf(file.name())))
        .map(file -> file.toBuilder().answerAttempt(Optional.of(exchange.id())).build()).toList();
  }

  void stage(Path message, UUID turn, List<TicketAttachmentUpload> uploads) throws IOException {
    stage(message, turn, uploads, false);
  }

  private void stage(Path message, UUID turn, List<TicketAttachmentUpload> uploads,
      boolean generated) throws IOException {
    final Set<UUID> ids = new HashSet<>();
    for (final TicketAttachmentUpload upload : uploads) {
      if (!ids.add(upload.id())) {
        throw new IllegalArgumentException("Repeated attachment ID.");
      }
      final Path dir = message.resolve("attachments").resolve(upload.id().toString());
      files.createDirectories(dir);
      try (final InputStream content = new BufferedInputStream(upload.content().open())) {
        final String type = generated ? URLConnection.guessContentTypeFromStream(content) : null;
        final long size = Files.copy(content, dir.resolve("content"));
        files.save(dir.resolve("metadata.yml"), new InvestigationFileDbo(turn, upload.id(),
            AttachmentNames.original(upload.filename()), type == null ? upload.mimeType() : type,
            size));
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
    final Path owner = file.contribution().map(id -> turn.resolve("live").resolve(id.toString()))
        .or(() -> file.answerAttempt().map(id -> turn.resolve("attempts").resolve(id.toString())))
        .orElse(turn);
    return owner.resolve("attachments").resolve(file.id().toString()).resolve("content");
  }

  File reference(UUID investigation, InvestigationFileDbo file) throws IOException {
    final Path path = content(investigation, file);
    files.requireFile(path);
    return new File(file.id().toString(), file.name(), path.toString());
  }
}
