package org.tubalabs.canai.board.knowledge.attachments;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import java.util.UUID;
import org.tubalabs.canai.board.knowledge.KnowledgeRequest.Kind;
import org.tubalabs.canai.board.ticket.attachments.AttachmentNames;
import org.tubalabs.canai.board.ticket.attachments.TicketAttachmentUpload;
import org.tubalabs.canai.tools.BoardFileSize;
import org.tubalabs.canai.tools.CanaiDirectory;
import org.tubalabs.canai.tools.PortableFilename;
import org.tubalabs.canai.tools.RepositoryFiles;

final class AttachmentFiles extends RepositoryFiles {
  private static final ObjectMapper JSON = new ObjectMapper();
  private final Path directory;

  AttachmentFiles(Path board) throws IOException {
    super(board);
    directory = checkout.resolve(CanaiDirectory.NAME).resolve("knowledge/.attachments");
  }

  private Path content(UUID id) {
    return directory.resolve(id + ".bin");
  }

  private Path metadata(UUID id) {
    return directory.resolve(id + ".json");
  }

  Optional<KnowledgeAttachmentDbo> find(Kind kind, UUID entry, UUID id) throws IOException {
    if (!regular(metadata(id))) {
      return Optional.empty();
    }
    final KnowledgeAttachmentDbo file = JSON.readValue(text(metadata(id)),
        KnowledgeAttachmentDbo.class);
    if (kind != file.kind() || !entry.equals(file.entryId()) || !id.equals(file.id())) {
      return Optional.empty();
    }
    return regular(content(id)) && fileAttributes(content(id)).size() == file.size()
        ? Optional.of(file) : Optional.empty();
  }

  InputStream open(KnowledgeAttachmentDbo file) throws IOException {
    return input(content(file.id()));
  }

  UUID create(Kind kind, UUID entry, TicketAttachmentUpload upload) throws IOException {
    final Path attributes = directory.resolve(".gitattributes");
    if (!regular(attributes)) {
      writeText(attributes, "*.bin -text\n");
    }
    final UUID id = UUID.randomUUID();
    final Path staging = directory.resolve(".tmp");
    prepareIgnoredDirectory(staging);
    final Path temporary = Files.createTempFile(staging, "upload-", ".tmp");
    try {
      final long size;
      try (final InputStream source = BoardFileSize.limit(upload.content().open());
           final OutputStream output = Files.newOutputStream(temporary)) {
        size = source.transferTo(output);
      }
      if (upload.size().orElse(size) != size) {
        throw new IOException("Incomplete knowledge attachment.");
      }
      final String name = PortableFilename.sanitize(AttachmentNames.original(upload.filename()));
      final KnowledgeAttachmentDbo file = new KnowledgeAttachmentDbo(kind, entry, id, name,
          upload.mimeType(), size);
      Files.move(temporary, content(id));
      try {
        writeText(metadata(id), JSON.writeValueAsString(file));
      } catch (final IOException e) {
        Files.delete(content(id));
        throw e;
      }
      return id;
    } finally {
      Files.deleteIfExists(temporary);
    }
  }

  void discard(UUID id) throws IOException {
    Files.deleteIfExists(metadata(id));
    Files.deleteIfExists(content(id));
  }
}
