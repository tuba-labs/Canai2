package org.tubalabs.canai.board.ticket.persistence;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.tubalabs.canai.board.ticket.TicketFields;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.attachments.AttachmentNames;
import org.tubalabs.canai.board.ticket.attachments.TicketAttachmentDbo;
import org.tubalabs.canai.board.ticket.attachments.TicketAttachmentService;
import org.tubalabs.canai.board.ticket.persistence.files.TicketWrite;
import org.tubalabs.canai.board.ticket.persistence.files.TicketYaml;

@RequiredArgsConstructor
final class FileAttachments implements TicketAttachmentService {
  private static final String METADATA = "metadata.yml";
  private final TicketBoard board;

  @Override
  public TicketAttachmentDbo add(TicketId ticket, String userId, String filename, String mimeType,
      InputStream content) {
    return board.at(ticket, dir -> store(dir, ticket, UUID.randomUUID(), userId, filename,
        mimeType, content, Optional.empty()));
  }

  @Override
  public TicketAttachmentDbo replace(TicketId ticket, UUID id, String userId, String filename,
      String mimeType, InputStream content) {
    return board.at(ticket, dir -> store(dir, ticket, id, userId, filename, mimeType, content,
        Optional.of(require(dir, id))));
  }

  private TicketAttachmentDbo store(Path dir, TicketId ticket, UUID id, String userId,
      String filename, String mimeType, InputStream content, Optional<TicketAttachmentDbo> before)
      throws IOException {
    TicketFields.user(userId);
    TicketFields.line(mimeType, "MIME type", 255);
    final String original = AttachmentNames.original(filename);
    final String available = AttachmentNames.available(original, occupied(dir, id));
    final String stored = before.map(TicketAttachmentDbo::storedFilename)
        .filter(available::equalsIgnoreCase).orElse(available);
    try (final TicketWrite write = board.writes.begin(ticket, directory(dir, id))) {
      final long size = write.upload(stored, content);
      final TicketAttachmentDbo attachment = before.map(TicketAttachmentDbo::toBuilder)
          .orElseGet(() -> TicketAttachmentDbo.builder().ticketId(ticket).id(id))
          .userId(userId).originalFilename(original).storedFilename(stored)
          .mimeType(mimeType).size(size).uploaded(board.now()).build();
      write.yaml(METADATA, attachment);
      if (before.isEmpty()) {
        write.create();
      } else {
        before.map(TicketAttachmentDbo::storedFilename).filter(name -> !stored.equals(name))
            .ifPresent(write::remove);
        write.update();
      }
      return attachment;
    }
  }

  private Set<String> occupied(Path ticket, UUID except) throws IOException {
    final Set<String> names = new HashSet<>();
    for (final Path dir : board.files.entries(ticket.resolve("attachments"))) {
      if (!dir.equals(directory(ticket, except))) {
        for (final Path entry : board.files.entries(dir)) {
          names.add(entry.getFileName().toString());
        }
      }
    }
    return names;
  }

  @Override
  public Optional<TicketAttachmentDbo> find(TicketId ticket, UUID id) {
    return board.at(ticket, dir -> {
      final Path attachment = directory(dir, id);
      return board.problems.read(attachment, () -> board.files.directory(attachment)
          ? Optional.of(read(ticket, attachment)) : Optional.empty());
    });
  }

  private TicketAttachmentDbo require(Path dir, UUID id) {
    final Path path = directory(dir, id);
    return board.problems.read(path, () -> {
      if (!board.files.directory(path)) {
        throw new NoSuchElementException("Unknown attachment " + id);
      }
      return read(ChildRecords.ticketId(dir), path);
    });
  }

  private TicketAttachmentDbo read(TicketId ticket, Path path) throws IOException {
    final UUID id = TicketFields.uuid(path.getFileName().toString());
    final TicketAttachmentDbo data = TicketYaml.read(board.files, path.resolve(METADATA),
        TicketAttachmentDbo.class);
    if (!ticket.equals(data.ticketId()) || !id.equals(data.id())) {
      throw new IOException("Attachment identity differs from its directory.");
    }
    final Path payload = path.resolve(data.storedFilename());
    final long size = board.files.fileAttributes(payload).size();
    final Set<String> expected = Set.of(METADATA, data.storedFilename());
    for (final Path entry : board.files.entries(path)) {
      if (!expected.contains(entry.getFileName().toString())) {
        throw new IOException("Unexpected attachment file at " + entry);
      }
    }
    if (size != data.size()) {
      throw new IOException("Attachment size differs from its metadata.");
    }
    return data;
  }

  @Override
  public List<TicketAttachmentDbo> list(TicketId ticket) {
    return board.at(ticket,
        dir -> board.rows(dir.resolve("attachments"), path -> read(ticket, path)));
  }

  @Override
  public void copyContent(TicketId ticket, UUID id, OutputStream destination) {
    board.at(ticket, dir -> {
      final TicketAttachmentDbo data = require(dir, id);
      try (final InputStream input = board.files.input(
          directory(dir, id).resolve(data.storedFilename()))) {
        input.transferTo(destination);
      }
      return null;
    });
  }

  @Override
  public void delete(TicketId ticket, UUID id) {
    board.at(ticket, dir -> {
      final TicketAttachmentDbo data = require(dir, id);
      board.writes.delete(ticket, directory(dir, id), Set.of(METADATA, data.storedFilename()));
      return null;
    });
  }

  private static Path directory(Path ticket, UUID id) {
    return ticket.resolve("attachments").resolve(id.toString());
  }
}
