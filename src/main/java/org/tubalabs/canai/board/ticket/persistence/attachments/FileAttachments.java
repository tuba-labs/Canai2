package org.tubalabs.canai.board.ticket.persistence.attachments;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Path;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.function.Predicate;
import org.tubalabs.canai.board.ticket.TicketFields;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketOptimisticLockingException;
import org.tubalabs.canai.board.ticket.attachments.AttachmentNames;
import org.tubalabs.canai.board.ticket.attachments.TicketAttachmentDbo;
import org.tubalabs.canai.board.ticket.attachments.TicketAttachmentReferences;
import org.tubalabs.canai.board.ticket.attachments.TicketAttachmentService;
import org.tubalabs.canai.board.ticket.attachments.TicketAttachmentTarget;
import org.tubalabs.canai.board.ticket.attachments.TicketAttachmentUpload;
import org.tubalabs.canai.board.ticket.persistence.files.TicketFiles;
import org.tubalabs.canai.board.ticket.persistence.files.TicketWrite;
import org.tubalabs.canai.board.ticket.persistence.records.ChildRecords;
import org.tubalabs.canai.board.ticket.persistence.records.TicketDocument;
import org.tubalabs.canai.board.ticket.persistence.records.TicketRecordStore;
import org.tubalabs.canai.tools.BoardFileSize;

public final class FileAttachments implements TicketAttachmentService {
  private final TicketRecordStore board;
  private final ChildRecords<TicketAttachmentDbo> records;

  public FileAttachments(TicketRecordStore board, TicketDocument<TicketAttachmentDbo> document) {
    this.board = board;
    records = new ChildRecords<>(board, document);
  }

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
    try (final TicketWrite write = board.writes().begin(ticket, records.directory(dir, id))) {
      final TicketAttachmentDbo attachment = stage(write.content(), ticket, id, userId,
          original, stored, mimeType, content, board.now(),
          before.flatMap(TicketAttachmentDbo::target));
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

  public void stageInitial(TicketWrite write, TicketId ticket, List<TicketAttachmentUpload> uploads,
      String userId, OffsetDateTime created) throws IOException {
    stageUploads(write, ticket, uploads, userId, created, new HashSet<>(), Optional.empty());
  }

  public void requireComplete(TicketId ticket) {
    board.readAt(ticket, dir -> {
      final Path parent = dir.resolve(records.document().folder());
      for (final Path path : board.read(parent, () -> board.files().entries(parent))) {
        board.read(path, () -> read(ticket, path));
      }
      return null;
    });
  }

  /** Preserve inline references and distinguish duplicate names in the editor as well as on disk. */
  public List<TicketAttachmentUpload> transfers(List<TicketAttachmentDbo> files) {
    final Set<String> names = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
    final List<TicketAttachmentUpload> uploads = new ArrayList<>();
    for (final TicketAttachmentDbo file : files) {
      final String original = file.originalFilename();
      final String name = names.contains(original)
          ? AttachmentNames.available(original, names) : original;
      names.add(name);
      uploads.add(new TicketAttachmentUpload(file.id(), name, file.mimeType(),
          () -> board.readAt(file.ticketId(), dir -> board.files().input(
              records.directory(dir, file.id()).resolve(file.storedFilename()))),
          OptionalLong.of(file.size())));
    }
    return uploads;
  }

  public void stageSnapshot(TicketWrite write, TicketId source, TicketId destination,
      String userId, OffsetDateTime created) {
    board.readAt(source, directory -> {
      final Set<String> occupied = new HashSet<>();
      final Path parent = directory.resolve(records.document().folder());
      // Unlike a display list, a snapshot must fail if any attachment is unreadable.
      for (final Path path : board.read(parent, () -> board.files().entries(parent))) {
        final TicketAttachmentDbo file = board.read(path, () -> read(source, path));
        if (write.gitBacked()) {
          BoardFileSize.requireFits(file.size());
        }
        final TicketAttachmentUpload upload = new TicketAttachmentUpload(
            source + "-" + file.originalFilename(), file.mimeType(),
            () -> board.files().input(path.resolve(file.storedFilename())));
        final TicketAttachmentDbo copy = stageUpload(write, destination, upload, userId, created,
            occupied, Optional.empty());
        if (copy.size() != file.size()) {
          throw new IOException("Attachment size changed during capture.");
        }
      }
      return null;
    });
  }

  public void stageFeedback(TicketWrite write, Path directory, TicketId ticket,
      List<TicketAttachmentUpload> uploads, String userId, OffsetDateTime now,
      TicketAttachmentTarget target, String text) throws IOException {
    final Set<UUID> references = TicketAttachmentReferences.in(text);
    if (uploads.isEmpty() && references.isEmpty()) {
      return;
    }
    final Set<String> occupied = new HashSet<>();
    final Set<UUID> ids = new HashSet<>();
    for (final TicketAttachmentDbo file : list(ticket, directory)) {
      occupied.add(file.storedFilename());
      ids.add(file.id());
    }
    if (uploads.stream().anyMatch(upload -> !ids.add(upload.id()))) {
      throw new IllegalArgumentException("Each attachment needs a new ID.");
    }
    if (!ids.containsAll(references)) {
      throw new IllegalArgumentException("Attach the referenced files or remove their references.");
    }
    stageUploads(write, ticket, uploads, userId, now, occupied, Optional.of(target));
  }

  public void stageEdits(TicketWrite write, TicketId ticket, List<TicketAttachmentUpload> uploads,
      List<TicketAttachmentDbo> previous, Set<UUID> retained, String userId, OffsetDateTime now)
      throws IOException {
    final Set<UUID> ids = new HashSet<>();
    final Set<UUID> editorIds = new HashSet<>();
    final Set<String> occupied = new HashSet<>();
    for (final TicketAttachmentDbo file : previous) {
      ids.add(file.id());
      occupied.add(file.storedFilename());
      if (file.target().isEmpty()) {
        editorIds.add(file.id());
        if (!retained.contains(file.id())) {
          records.stageRemoval(write, file.id());
        }
      }
    }
    if (!editorIds.containsAll(retained)
        || uploads.stream().anyMatch(upload -> ids.contains(upload.id()))) {
      throw new TicketOptimisticLockingException("The attachments changed.");
    }
    stageUploads(write, ticket, uploads, userId, now, occupied, Optional.empty());
  }

  private void stageUploads(TicketWrite write, TicketId ticket,
      List<TicketAttachmentUpload> uploads, String userId, OffsetDateTime created,
      Set<String> occupied, Optional<TicketAttachmentTarget> target) throws IOException {
    for (final TicketAttachmentUpload upload : uploads) {
      stageUpload(write, ticket, upload, userId, created, occupied, target);
    }
  }

  private TicketAttachmentDbo stageUpload(TicketWrite write, TicketId ticket,
      TicketAttachmentUpload upload, String userId, OffsetDateTime created,
      Set<String> occupied, Optional<TicketAttachmentTarget> target) throws IOException {
    occupied.add(records.document().metadata());
    final String original = AttachmentNames.original(upload.filename());
    final String filename = AttachmentNames.available(original, occupied);
    occupied.add(filename);
    final UUID id = upload.id();
    if (write.gitBacked()) {
      upload.size().ifPresent(BoardFileSize::requireFits);
    }
    try (final InputStream input = upload.content().open()) {
      final TicketAttachmentDbo saved = stage(write.child(records.document().folder(), id),
          ticket, id, userId, original, filename, upload.mimeType(), input, created, target);
      if (upload.size().isPresent() && saved.size() != upload.size().getAsLong()) {
        throw new IOException("Attachment size changed during transfer.");
      }
      return saved;
    }
  }

  private TicketAttachmentDbo stage(TicketWrite.Staged write, TicketId ticket, UUID id,
      String userId, String original, String stored, String mimeType, InputStream input,
      OffsetDateTime created, Optional<TicketAttachmentTarget> target) throws IOException {
    final long size = write.upload(stored, input);
    final TicketAttachmentDbo attachment = TicketAttachmentDbo.builder().ticketId(ticket).id(id)
        .userId(userId).originalFilename(original).storedFilename(stored)
        .mimeType(mimeType).size(size).uploaded(created).target(target).build();
    records.document().stage(write, attachment, Optional.empty());
    return attachment;
  }

  private Set<String> occupied(Path ticket, UUID except) throws IOException {
    final Set<String> names = new HashSet<>();
    names.add(records.document().metadata());
    for (final Path dir : board.files().entries(ticket.resolve(records.document().folder()))) {
      if (!dir.equals(records.directory(ticket, except))) {
        for (final Path entry : board.files().entries(dir)) {
          names.add(entry.getFileName().toString());
        }
      }
    }
    return names;
  }

  @Override
  public Optional<TicketAttachmentDbo> find(TicketId ticket, UUID id) {
    return board.readAt(ticket, dir -> {
      final Path attachment = records.directory(dir, id);
      return board.read(attachment, () -> board.files().directory(attachment)
          ? Optional.of(read(ticket, attachment)) : Optional.empty());
    });
  }

  private TicketAttachmentDbo require(Path dir, UUID id) {
    final Path path = records.directory(dir, id);
    return board.read(path, () -> {
      if (!board.files().directory(path)) {
        throw new NoSuchElementException("Unknown attachment " + id);
      }
      return read(TicketFiles.ticketId(dir), path);
    });
  }

  private TicketAttachmentDbo read(TicketId ticket, Path path) throws IOException {
    final TicketAttachmentDbo data = records.read(ticket, path);
    if (records.document().metadata().equalsIgnoreCase(data.storedFilename())) {
      throw new IOException("Attachment filename is reserved for metadata.");
    }
    final Path payload = path.resolve(data.storedFilename());
    final long size = board.files().fileAttributes(payload).size();
    final Set<String> expected = records.document().filenames(data.storedFilename());
    for (final Path entry : board.files().entries(path)) {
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
    return board.readAt(ticket, dir -> list(ticket, dir));
  }

  private List<TicketAttachmentDbo> list(TicketId ticket, Path directory) {
    return board.rows(directory.resolve(records.document().folder()), path -> read(ticket, path));
  }

  @Override
  public List<String> repositoryPaths(TicketId ticket, Predicate<UUID> include) {
    return board.readAt(ticket, dir -> {
      final List<String> paths = new ArrayList<>();
      for (final TicketAttachmentDbo attachment : list(ticket)) {
        if (include.test(attachment.id())) {
          final Path file = records.directory(dir, attachment.id())
              .resolve(attachment.storedFilename());
          paths.add(board.files().checkoutRelative(file));
        }
      }
      return List.copyOf(paths);
    });
  }

  @Override
  public void copyContent(TicketId ticket, UUID id, OutputStream destination) {
    board.readAt(ticket, dir -> {
      final TicketAttachmentDbo data = require(dir, id);
      try (final InputStream input = board.files().input(
          records.directory(dir, id).resolve(data.storedFilename()))) {
        input.transferTo(destination);
      }
      return null;
    });
  }

  @Override
  public void delete(TicketId ticket, UUID id) {
    board.at(ticket, dir -> {
      final TicketAttachmentDbo data = require(dir, id);
      records.delete(dir, data, data.storedFilename());
      return null;
    });
  }
}
