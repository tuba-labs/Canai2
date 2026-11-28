package org.tubalabs.canai.board.ticket.persistence;

import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketMetadata;
import org.tubalabs.canai.board.ticket.comments.TicketCommentDbo;
import org.tubalabs.canai.board.ticket.comments.TicketCommentService;

final class FileComments implements TicketCommentService {
  private final TicketBoard board;
  private final ChildRecords<TicketCommentDbo> records;

  FileComments(TicketBoard board) {
    this.board = board;
    records = new ChildRecords<>(board, "comments", new TicketDocument<>(TicketCommentDbo.class,
        "metadata.yml", Map.of("content", "body.md")));
  }

  @Override
  public TicketCommentDbo add(TicketId ticket, String userId, String content) {
    return board.at(ticket, dir -> {
      final TicketMetadata state = board.headers.read(dir);
      return records.create(dir, new TicketCommentDbo(ticket, UUID.randomUUID(), userId, content,
          board.now(), state.status(), state.ticketSubState()));
    });
  }

  @Override
  public Optional<TicketCommentDbo> find(TicketId ticket, UUID id) {
    return board.at(ticket, dir -> records.find(dir, id));
  }

  @Override
  public List<TicketCommentDbo> list(TicketId ticket) {
    return board.at(ticket, dir -> records.list(dir).stream().sorted(Comparator
        .comparing((TicketCommentDbo comment) -> comment.created().toInstant())
        .thenComparing(TicketCommentDbo::id)).toList());
  }

  @Override
  public TicketCommentDbo edit(TicketId ticket, UUID id, String content) {
    return board.at(ticket, dir -> {
      final TicketCommentDbo current = records.require(dir, id);
      return records.update(dir, current.toBuilder().content(content).build(),
          Optional.of(current));
    });
  }

  @Override
  public void delete(TicketId ticket, UUID id) {
    board.at(ticket, dir -> {
      records.delete(dir, records.require(dir, id), Set.of("metadata.yml", "body.md"));
      return null;
    });
  }
}
