package org.tubalabs.canai.board.ticket.persistence.comments;

import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketMetadata;
import org.tubalabs.canai.board.ticket.attachments.TicketAttachmentTarget;
import org.tubalabs.canai.board.ticket.attachments.TicketAttachmentUpload;
import org.tubalabs.canai.board.ticket.comments.TicketCommentDbo;
import org.tubalabs.canai.board.ticket.comments.TicketCommentService;
import org.tubalabs.canai.board.ticket.persistence.attachments.FileAttachments;
import org.tubalabs.canai.board.ticket.persistence.files.TicketWrite;
import org.tubalabs.canai.board.ticket.persistence.records.ChildRecords;
import org.tubalabs.canai.board.ticket.persistence.records.TicketDocument;
import org.tubalabs.canai.board.ticket.persistence.records.TicketRecordStore;

public final class FileComments implements TicketCommentService {
  private final TicketRecordStore board;
  private final ChildRecords<TicketCommentDbo> records;
  private final FileAttachments attachments;

  public FileComments(TicketRecordStore board, TicketDocument<TicketCommentDbo> document,
      FileAttachments attachments) {
    this.board = board;
    this.attachments = attachments;
    records = new ChildRecords<>(board, document);
  }

  @Override
  public TicketCommentDbo add(TicketId ticket, String userId, String content,
      Optional<TicketCommentDbo.AuthorType> authorType) {
    return add(ticket, userId, content, authorType, List.of());
  }

  @Override
  public TicketCommentDbo add(TicketId ticket, String userId, String content,
      Optional<TicketCommentDbo.AuthorType> authorType, List<TicketAttachmentUpload> uploads) {
    return board.at(ticket, dir -> {
      final TicketMetadata state = board.metadata(dir);
      final TicketCommentDbo comment = new TicketCommentDbo(ticket, UUID.randomUUID(), userId,
          content, board.now(), state.status(), state.ticketSubState(), authorType);
      try (final TicketWrite write = board.writes().begin(ticket, dir)) {
        records.stage(write, comment, Optional.empty());
        attachments.stageFeedback(write, dir, ticket, uploads, userId, comment.created(),
            TicketAttachmentTarget.comment(comment.id()), content);
        write.update();
      }
      return comment;
    });
  }

  @Override
  public Optional<TicketCommentDbo> find(TicketId ticket, UUID id) {
    return records.find(ticket, id);
  }

  @Override
  public List<TicketCommentDbo> list(TicketId ticket) {
    return records.list(ticket).stream().sorted(Comparator
        .comparing((TicketCommentDbo comment) -> comment.created().toInstant())
        .thenComparing(TicketCommentDbo::id)).toList();
  }

  @Override
  public TicketCommentDbo edit(TicketId ticket, UUID id, String content) {
    return records.edit(ticket, id, comment -> comment.toBuilder().content(content).build());
  }

  @Override
  public void delete(TicketId ticket, UUID id) {
    records.delete(ticket, id);
  }
}
