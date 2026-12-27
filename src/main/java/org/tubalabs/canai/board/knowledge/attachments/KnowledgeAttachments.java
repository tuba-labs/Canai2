package org.tubalabs.canai.board.knowledge.attachments;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.tubalabs.canai.board.knowledge.KnowledgeRequest.Kind;
import org.tubalabs.canai.board.ticket.attachments.TicketAttachmentReferences;
import org.tubalabs.canai.board.ticket.attachments.TicketAttachmentUpload;
import org.tubalabs.canai.tools.BoardFileSize;

/** Resolve references against the actual current or pinned entry, never a board-wide file ID. */
public final class KnowledgeAttachments {
  private final AttachmentFiles files;

  public KnowledgeAttachments(Path board) throws IOException {
    files = new AttachmentFiles(board);
  }

  public List<KnowledgeAttachmentDbo> list(Kind kind, UUID entry, String body) throws IOException {
    final List<KnowledgeAttachmentDbo> result = new ArrayList<>();
    for (final UUID id : TicketAttachmentReferences.in(body).stream().sorted().toList()) {
      files.find(kind, entry, id).ifPresent(result::add);
    }
    return List.copyOf(result);
  }

  public Optional<KnowledgeAttachmentDbo> find(Kind kind, UUID entry, String body, UUID id)
      throws IOException {
    return TicketAttachmentReferences.in(body).contains(id)
        ? files.find(kind, entry, id) : Optional.empty();
  }

  public void copy(KnowledgeAttachmentDbo file, OutputStream output) throws IOException {
    try (final InputStream input = files.open(file)) {
      input.transferTo(output);
    }
  }

  public byte[] read(KnowledgeAttachmentDbo file, int offset, int limit) throws IOException {
    if (offset < 0 || offset > file.size() || limit <= 0) {
      throw new IllegalArgumentException("Invalid attachment range.");
    }
    try (final InputStream input = files.open(file)) {
      input.skipNBytes(offset);
      final byte[] bytes = new byte[(int) Math.min(file.size() - offset, limit)];
      if (input.readNBytes(bytes, 0, bytes.length) != bytes.length) {
        throw new IOException("Incomplete attachment.");
      }
      return bytes;
    }
  }

  /** Call under the catalog lock. Publishing the text commits all its new references together. */
  public <T> T save(Kind kind, UUID entry, String body, List<TicketAttachmentUpload> uploads,
      Publish<T> publish) throws IOException {
    validate(kind, entry, body, uploads);
    final List<UUID> added = new ArrayList<>();
    String text = body;
    try {
      for (final TicketAttachmentUpload upload : uploads) {
        // A client-supplied draft ID must never supply bytes to an older snapshot.
        final UUID id = files.create(kind, entry, upload);
        added.add(id);
        text = text.replace(reference(upload.id()), reference(id));
      }
      return publish.save(text);
    } catch (final IOException | RuntimeException failure) {
      for (final UUID id : added) {
        try {
          files.discard(id);
        } catch (final IOException cleanup) {
          failure.addSuppressed(cleanup);
        }
      }
      throw failure;
    }
  }

  private void validate(Kind kind, UUID entry, String body, List<TicketAttachmentUpload> uploads)
      throws IOException {
    if (TicketAttachmentReferences.malformed(body)) {
      throw new IllegalArgumentException("Remove the incomplete attachment reference.");
    }
    final Set<UUID> existing = new HashSet<>(TicketAttachmentReferences.in(body));
    for (final TicketAttachmentUpload upload : uploads) {
      if (upload.size().orElse(0) > BoardFileSize.MAX_BYTES) {
        throw new IllegalArgumentException("Choose files of 50 MiB or less each.");
      }
      if (!existing.remove(upload.id()) || files.find(kind, entry, upload.id()).isPresent()) {
        throw new IllegalArgumentException("Insert a distinct reference for each new file.");
      }
    }
    for (final UUID id : existing) {
      if (files.find(kind, entry, id).isEmpty()) {
        throw new IllegalArgumentException("Attach the missing file or remove its reference.");
      }
    }
  }

  public static String reference(UUID id) {
    return "${attachment:" + id + "}";
  }

  @FunctionalInterface
  public interface Publish<T> {
    T save(String text) throws IOException;
  }
}
