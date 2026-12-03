package org.tubalabs.canai.board.ticket.persistence;

import java.io.IOException;
import java.nio.file.Path;
import java.time.OffsetDateTime;
import java.time.YearMonth;
import java.util.List;
import java.util.Optional;
import java.util.function.Predicate;
import lombok.RequiredArgsConstructor;
import org.tubalabs.canai.board.ticket.TicketBranchName;
import org.tubalabs.canai.board.ticket.TicketDbo;
import org.tubalabs.canai.board.ticket.TicketDraft;
import org.tubalabs.canai.board.ticket.TicketHistoryService;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketIdGenerator;
import org.tubalabs.canai.board.ticket.TicketMetadata;
import org.tubalabs.canai.board.ticket.TicketOptimisticLockingException;
import org.tubalabs.canai.board.ticket.TicketService;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
import org.tubalabs.canai.board.ticket.persistence.files.TicketWrite;

@RequiredArgsConstructor
final class FileTickets implements TicketService, TicketHistoryService {
  private final TicketBoard board;
  private final TicketIdGenerator ids;

  @Override
  public TicketId newDraftId() {
    return ids.generateTicketId(board.now().toInstant());
  }

  @Override
  public TicketDbo createTicket(TicketDraft draft) {
    return createTicket(draft, (ticket, write) -> {});
  }

  TicketDbo createTicket(TicketDraft draft, InitialChildren children) {
    final OffsetDateTime now = board.now();
    TicketId candidate = draft.candidateId().orElseGet(() -> ids.generateTicketId(now.toInstant()));
    while (true) {
      final TicketId id = candidate;
      final Optional<TicketDbo> created = board.locked(id, () -> {
        if (board.locations.occupied(id) || board.files().occupied(board.writes().pending(id))) {
          return Optional.empty();
        }
        final String branchName = TicketBranchName.fromSuffix(id, draft.branchSuffix());
        final TicketDbo ticket = new TicketDbo(id, 1, draft.title(), draft.text(), draft.priority(),
            TicketStatus.TODO, Optional.empty(), draft.designEngine(), draft.implementationEngine(),
            draft.ready(), now, Optional.empty(), 0, branchName);
        final Path directory = board.locations.active(id);
        try (final TicketWrite write = board.writes().begin(id, directory)) {
          write.yaml("ticket.yml", ticket.metadata());
          write.text("description.md", ticket.text());
          write.text(".gitattributes", """
              *.yml text eol=lf
              *.md -text
              *.txt -text
              attachments/** -text
              """);
          children.stage(ticket, write);
          write.create();
        }
        board.locations.published(id, directory);
        return Optional.of(ticket);
      });
      if (created.isPresent()) {
        return created.get();
      }
      candidate = ids.generateTicketId(now.toInstant());
    }
  }

  @FunctionalInterface
  interface InitialChildren {
    void stage(TicketDbo ticket, TicketWrite write) throws IOException;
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
    return board.at(input.id(), directory -> save(directory, input, board.headers.read(directory),
        (ticket, write) -> {}));
  }

  @FunctionalInterface
  interface EditChildren {
    InitialChildren prepare() throws IOException;
  }

  TicketDbo edit(TicketId id, long version, TicketDraft draft, EditChildren children) {
    return board.at(id, directory -> {
      final TicketMetadata current = board.headers.read(directory);
      if (current.status() != TicketStatus.TODO || current.version() != version) {
        throw new TicketOptimisticLockingException("The ticket changed before it could be saved.");
      }
      final TicketDbo previous = current.withDescription(draft.text());
      final String branchName = draft.branchSuffix().equals(TicketBranchName.suffix(previous))
          ? previous.branchName() : TicketBranchName.fromSuffix(id, draft.branchSuffix());
      final TicketDbo input = previous.toBuilder().version(version)
          .title(draft.title()).priority(draft.priority()).ready(draft.ready())
          .branchName(branchName)
          .suggestedDesignEngine(draft.designEngine())
          .suggestedImplementationEngine(draft.implementationEngine()).build();
      return save(directory, input, current, children.prepare());
    });
  }

  private TicketDbo save(Path directory, TicketDbo input, TicketMetadata current,
      InitialChildren children) throws IOException {
    if (input.version() != current.version()) {
      throw new TicketOptimisticLockingException("Stale ticket version for " + input.id());
    }
    if (!input.branchName().equals(current.branchName())
        && TicketBranchName.suffix(input).length() > TicketBranchName.MAX_SUFFIX_LENGTH) {
      throw new IllegalArgumentException("Invalid ticket branch suffix.");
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
    try (final TicketWrite write = board.writes().begin(input.id(), directory)) {
      write.yaml("ticket.yml", updated.metadata());
      if (!description(directory).equals(updated.text())) {
        write.text("description.md", updated.text());
      }
      children.stage(updated, write);
      write.update(destination);
    }
    board.locations.published(input.id(), destination);
    board.headers.invalidate(input.id());
    return updated;
  }

  String description(Path directory) {
    final Path file = directory.resolve("description.md");
    return board.problems.read(file, () -> board.files().text(file));
  }
}
