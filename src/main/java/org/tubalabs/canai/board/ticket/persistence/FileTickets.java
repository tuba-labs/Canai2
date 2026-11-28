package org.tubalabs.canai.board.ticket.persistence;

import java.nio.file.Path;
import java.time.OffsetDateTime;
import java.time.YearMonth;
import java.util.List;
import java.util.Optional;
import java.util.function.Predicate;
import lombok.RequiredArgsConstructor;
import org.tubalabs.canai.board.ticket.TicketDataException;
import org.tubalabs.canai.board.ticket.TicketDbo;
import org.tubalabs.canai.board.ticket.TicketHistoryService;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketIdGenerator;
import org.tubalabs.canai.board.ticket.TicketMetadata;
import org.tubalabs.canai.board.ticket.TicketOptimisticLockingException;
import org.tubalabs.canai.board.ticket.TicketPriority;
import org.tubalabs.canai.board.ticket.TicketService;
import org.tubalabs.canai.board.ticket.TicketStatus;
import org.tubalabs.canai.board.ticket.persistence.files.TicketWrite;

@RequiredArgsConstructor
final class FileTickets implements TicketService, TicketHistoryService {
  private final TicketBoard board;
  private final TicketIdGenerator ids;

  @Override
  public TicketDbo createTicket(String title, String text, TicketPriority priority) {
    final OffsetDateTime now = board.now();
    while (true) {
      final TicketId id = ids.generateTicketId(now.toInstant());
      final Optional<TicketDbo> created = board.locked(id, () -> {
        if (board.locations.occupied(id) || board.files.occupied(board.writes.pending(id))) {
          return Optional.empty();
        }
        final TicketDbo ticket = new TicketDbo(id, 1, title, text, priority, TicketStatus.TODO,
            Optional.empty(), Optional.empty(), Optional.empty(), false, now, Optional.empty(), 0);
        final Path directory = board.locations.active(id);
        try (final TicketWrite write = board.writes.begin(id, directory)) {
          write.yaml("ticket.yml", ticket.metadata());
          write.text("description.md", ticket.text());
          write.text(".gitattributes", """
              *.yml text eol=lf
              *.md -text
              *.txt -text
              attachments/** -text
              """);
          write.create();
        }
        board.locations.published(id, directory);
        return Optional.of(ticket);
      });
      if (created.isPresent()) {
        return created.get();
      }
    }
  }

  @Override
  public Optional<TicketDbo> find(TicketId id) {
    return board.locked(id, () -> {
      board.checkPending(id);
      return board.locations.find(id)
          .map(dir -> board.headers.read(dir).withDescription(description(dir)));
    });
  }

  @Override
  public List<TicketMetadata> listActive() {
    return board.indexed(
        () -> list(board.locations.activeIds(), data -> data.completed().isEmpty()));
  }

  @Override
  public List<YearMonth> archiveMonths() {
    return board.indexed(board.locations::archiveMonths);
  }

  @Override
  public List<TicketMetadata> listArchived(YearMonth month) {
    return board.indexed(() -> list(board.locations.archivedIds(month),
        data -> data.completed().map(YearMonth::from).filter(month::equals).isPresent()));
  }

  private List<TicketMetadata> list(List<TicketId> ids, Predicate<TicketMetadata> include) {
    return ids.stream().flatMap(id -> {
      try {
        return board.at(id, dir -> Optional.of(board.headers.forListing(dir)).filter(include))
            .stream();
      } catch (final TicketDataException e) {
        return java.util.stream.Stream.empty();
      }
    }).toList();
  }

  @Override
  public TicketDbo saveTicket(TicketDbo input) {
    return board.at(input.id(), directory -> {
      final TicketMetadata current = board.headers.read(directory);
      if (input.version() != current.version()) {
        throw new TicketOptimisticLockingException("Stale ticket version for " + input.id());
      }
      if (!input.created().equals(current.created()) || !input.completed()
          .equals(current.completed())
          || input.responseVersion() != current.responseVersion()) {
        throw new IllegalArgumentException(
            "Creation, completion and iteration are repository-owned.");
      }
      final Optional<OffsetDateTime> completed = input.status() == TicketStatus.DONE
          ? current.completed().or(() -> Optional.of(board.now())) : Optional.empty();
      final int iteration =
          input.status() == TicketStatus.TEST && current.status() != TicketStatus.TEST
              ? Math.incrementExact(current.responseVersion()) : current.responseVersion();
      final TicketDbo updated = input.toBuilder().version(Math.incrementExact(current.version()))
          .responseVersion(iteration).completed(completed).build();
      final Path destination = board.headers.location(updated.metadata());
      try (final TicketWrite write = board.writes.begin(input.id(), directory)) {
        write.yaml("ticket.yml", updated.metadata());
        if (!description(directory).equals(updated.text())) {
          write.text("description.md", updated.text());
        }
        write.update(destination);
      }
      board.locations.published(input.id(), destination);
      board.headers.invalidate(input.id());
      return updated;
    });
  }

  private String description(Path directory) {
    final Path file = directory.resolve("description.md");
    return board.problems.read(file, () -> board.files.text(file));
  }
}
