package org.tubalabs.canai.board.ticket.persistence.comments;

import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketMetadata;
import org.tubalabs.canai.board.ticket.comments.TicketCommentDbo;
import org.tubalabs.canai.board.ticket.comments.TicketCommentService;
import org.tubalabs.canai.board.ticket.persistence.records.ChildRecords;
import org.tubalabs.canai.board.ticket.persistence.records.TicketDocument;
import org.tubalabs.canai.board.ticket.persistence.records.TicketRecordStore;

public final class FileComments implements TicketCommentService {
  private final TicketRecordStore board;
  private final ChildRecords<TicketCommentDbo> records;

  public FileComments(TicketRecordStore board, TicketDocument<TicketCommentDbo> document) {
    this.board = board;
    records = new ChildRecords<>(board, document);
  }

  @Override
  public TicketCommentDbo add(TicketId ticket, String userId, String content,
      Optional<TicketCommentDbo.AuthorType> authorType) {
    return board.at(ticket, dir -> {
      final TicketMetadata state = board.metadata(dir);
      return records.create(dir, new TicketCommentDbo(ticket, UUID.randomUUID(), userId, content,
          board.now(), state.status(), state.ticketSubState(), authorType));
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
