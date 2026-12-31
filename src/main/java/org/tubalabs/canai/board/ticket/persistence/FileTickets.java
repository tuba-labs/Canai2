package org.tubalabs.canai.board.ticket.persistence;

import java.io.IOException;
import java.nio.file.Path;
import java.time.OffsetDateTime;
import java.time.YearMonth;
import java.util.Comparator;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Predicate;
import java.util.function.UnaryOperator;
import lombok.RequiredArgsConstructor;
import org.tubalabs.canai.board.ticket.ReleaseCandidate;
import org.tubalabs.canai.board.ticket.TicketBranchName;
import org.tubalabs.canai.board.ticket.TicketDbo;
import org.tubalabs.canai.board.ticket.TicketDraft;
import org.tubalabs.canai.board.ticket.TicketHistoryService;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketIdGenerator;
import org.tubalabs.canai.board.ticket.TicketMetadata;
import org.tubalabs.canai.board.ticket.TicketOptimisticLockingException;
import org.tubalabs.canai.board.ticket.TicketService;
import org.tubalabs.canai.board.ticket.TicketType;
import org.tubalabs.canai.board.ticket.TicketWorkflowChange;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
import org.tubalabs.canai.board.ticket.history.TicketTransitionDbo;
import org.tubalabs.canai.board.ticket.history.TicketTransitionDbo.FailedRun;
import org.tubalabs.canai.board.ticket.persistence.files.TicketWrite;
import org.tubalabs.canai.board.ticket.persistence.records.ChildRecords;
import org.tubalabs.canai.board.ticket.subtask.SubtaskList;
import org.tubalabs.canai.board.ticket.subtask.SubtaskPlanDbo;
import org.tubalabs.canai.board.ticket.subtask.SubtaskProgressDbo;
import org.tubalabs.canai.board.ticket.subtask.SubtaskService;

@RequiredArgsConstructor
final class FileTickets implements TicketService, TicketHistoryService {
  private final TicketBoard board;
  private final TicketIdGenerator ids;
  private final PromotionBatches batches;
  private final SubtaskService subtasks;
  private final ChildRecords<TicketTransitionDbo> transitions;

  @Override
  public TicketId newDraftId() {
    return ids.generateTicketId(board.now().toInstant());
  }

  void restart(TicketDbo ticket, InitialChildren children) {
    final boolean merging = ticket.ticketSubState()
        .filter(TicketStatus.RUNNING.substate().MERGING::equals).isPresent();
    final TicketDbo next = ticket.toBuilder().ready(true).ticketSubState(merging
        ? Optional.of(TicketStatus.RUNNING.substate().IMPLEMENTING)
        : ticket.ticketSubState()).build();
    saveWithChildren(next, (saved, write) -> {
      if (!merging) {
        stageTransition(write, saved, board.now(), Optional.empty());
      }
      children.stage(saved, write);
    });
  }

  @Override
  public TicketDbo createTicket(TicketDraft draft) {
    return createTicket(draft, (ticket, write) -> {});
  }

  TicketDbo createTicket(TicketDraft draft, InitialChildren children) {
    return createTicket(draft, UnaryOperator.identity(), children);
  }

  TicketDbo createTicket(TicketDraft draft, UnaryOperator<TicketDbo> initialize,
                         InitialChildren children) {
    final Optional<SubtaskList> list = subtaskList(draft);
    final TicketDraft parsed = list.map(value -> draft.toBuilder().text(value.instructions())
        .build()).orElse(draft);
    return createTicket(parsed, initialize, children, list);
  }

  TicketDbo createTicket(TicketDraft draft, UnaryOperator<TicketDbo> initialize,
      InitialChildren children, Optional<SubtaskList> list) {
    final OffsetDateTime now = board.now();
    TicketId candidate = draft.candidateId().orElseGet(() -> ids.generateTicketId(now.toInstant()));
    while (true) {
      final TicketId id = candidate;
      final Optional<TicketDbo> created = board.locked(id, () -> {
        if (board.locations.occupied(id) || board.writes().unfinished(id)) {
          return Optional.empty();
        }
        if (draft.type() == TicketType.YOLO && !board.yoloEnabled.get()) {
          throw new IllegalArgumentException("YOLO tickets are disabled for this board.");
        }
        final TicketDbo ticket = initialize.apply(draft.allocate(id, now));
        final Path directory = board.headers.location(ticket.metadata());
        try (final TicketWrite write = board.writes().begin(id, directory)) {
          write.yaml("ticket.yml", ticket.metadata());
          write.text("description.md", ticket.text());
          stageTransition(write, ticket, now, Optional.empty());
          board.timeLog().changed(write, ticket, now);
          if (list.isPresent()) {
            subtasks.initialize(write, id, list.get(), Optional.empty(), Optional.empty());
          }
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

  private static Optional<SubtaskList> subtaskList(TicketDraft draft) {
    return draft.type() == TicketType.SEQUENTIAL
        ? Optional.of(SubtaskList.parse(draft.text())) : Optional.empty();
  }

  @FunctionalInterface
  interface InitialChildren {
    void stage(TicketDbo ticket, TicketWrite write) throws IOException;
  }

  @Override
  public Optional<TicketDbo> find(TicketId id) {
    if (board.view != null) {
      try {
        final CachedTicket ticket = board.view.require(id);
        return Optional.of(ticket.header().withDescription(description(ticket.directory())));
      } catch (final NoSuchElementException missing) {
        return Optional.empty();
      }
    }
    return board.reading(id, () -> {
      board.checkPending(id);
      return board.locations.find(id)
          .map(dir -> board.headers.read(dir).withDescription(description(dir)));
    });
  }

  @Override
  public List<TicketMetadata> listActive() {
    if (board.view != null) {
      return board.view.list(null);
    }
    return board.indexed(
        () -> list(board.locations.activeIds(), data -> data.completed().isEmpty()));
  }

  @Override
  public List<TicketId> allIds() {
    return board.view == null ? board.indexed(board.locations::allIds) : board.view.allIds();
  }

  @Override
  public List<YearMonth> archiveMonths() {
    return board.view == null ? board.indexed(board.locations::archiveMonths) : board.view.months();
  }

  @Override
  public List<TicketMetadata> listArchived(YearMonth month) {
    if (board.view != null) {
      return board.view.list(month);
    }
    return board.indexed(() -> list(board.locations.archivedIds(month),
        data -> data.completed().map(YearMonth::from).filter(month::equals).isPresent()));
  }

  @Override
  public List<TicketTransitionDbo> transitions(TicketId ticket) {
    return transitions.list(ticket).stream()
        .sorted(Comparator.comparingLong(TicketTransitionDbo::ticketVersion)).toList();
  }

  private List<TicketMetadata> list(List<TicketId> ids, Predicate<TicketMetadata> include) {
    return ids.stream().flatMap(id -> {
      try {
        return board.readAt(id, dir -> Optional.of(board.headers.forListing(dir)).filter(include))
            .stream();
      } catch (final TicketDataException | NoSuchElementException e) {
        return java.util.stream.Stream.empty();
      }
    }).toList();
  }

  @Override
  public TicketDbo saveTicket(TicketDbo input) {
    return saveWithChildren(input, (ticket, write) -> {});
  }

  void acceptYolo(TicketDbo ticket, List<TicketId> parents) throws IOException {
    final OffsetDateTime now = board.now();
    final TicketDbo done = ticket.toBuilder().status(TicketStatus.DONE).ready(false)
        .version(Math.incrementExact(ticket.version())).completed(Optional.of(now)).build();
    try (final TicketWrite write = board.writes().beginAcceptance(ticket.id())) {
      write.yaml("ticket.yml", done.metadata());
      stageTransition(write, done, now, Optional.empty());
      board.timeLog().changed(write, done, now);
      write.accept(parents);
    }
  }

  TicketDbo saveWithChildren(TicketDbo input, InitialChildren children) {
    return board.at(input.id(), directory -> save(directory, input, board.headers.read(directory),
        children, Optional.empty()));
  }

  TicketDbo archiveFailedRun(TicketDbo current, FailedRun failedRun) {
    final TicketDbo archived = current.toBuilder().status(TicketStatus.DONE)
        .ticketSubState(Optional.empty()).ready(false).build();
    return board.at(current.id(), directory -> save(directory, archived,
        board.headers.read(directory), (ticket, write) -> {}, Optional.of(failedRun)));
  }

  @FunctionalInterface
  interface EditChildren {
    InitialChildren prepare() throws IOException;
  }

  TicketDbo edit(TicketId id, long version, TicketDraft draft, EditChildren children) {
    return board.at(id, directory -> {
      final TicketMetadata current = board.headers.read(directory);
      if (draft.type() == TicketType.RELEASE_CANDIDATE) {
        throw new IllegalArgumentException("Use the release editor.");
      }
      requireEditable(current, version, draft.type());
      final Optional<SubtaskList> list = subtaskList(draft);
      final TicketDbo previous = current.withDescription(
          list.map(SubtaskList::instructions).orElse(draft.text()));
      final String branchName = draft.branchSuffix().equals(TicketBranchName.suffix(previous))
          ? previous.branchName() : TicketBranchName.fromSuffix(id, draft.branchSuffix());
      final TicketDbo input = previous.toBuilder().version(version)
          .title(draft.title()).priority(draft.priority()).ready(draft.ready()).color(draft.color())
          .maintenance(draft.maintenance()).skipDesign(draft.skipDesign())
          .aiTests(draft.aiTests()).branchName(branchName)
          .suggestedDesignEngine(draft.designEngine())
          .suggestedImplementationEngine(draft.implementationEngine()).build();
      final InitialChildren edits = children.prepare();
      if (list.isEmpty()) {
        return save(directory, input, current, edits, Optional.empty());
      }
      final Optional<SubtaskPlanDbo> plan = subtasks.plan(id);
      final SubtaskProgressDbo cursor = subtasks.progress(id);
      if (cursor.sequence() != 0 || cursor.pending().isPresent()) {
        throw new TicketOptimisticLockingException("Subtask execution already started.");
      }
      return save(directory, input, current, (ticket, write) -> {
        subtasks.initialize(write, id, list.get(), plan, Optional.of(cursor));
        edits.stage(ticket, write);
      }, Optional.empty());
    });
  }

  @Override
  public TicketDbo editReleaseCandidate(TicketId id, long version, ReleaseCandidate release) {
    return board.at(id, directory -> {
      final TicketMetadata current = board.headers.read(directory);
      requireEditable(current, version, TicketType.RELEASE_CANDIDATE);
      final TicketDbo input = current.withDescription(description(directory)).toBuilder()
          .title(release.title()).releaseCandidate(Optional.of(release)).build();
      return save(directory, input, current, (ticket, write) -> {}, Optional.empty());
    });
  }

  private static void requireEditable(TicketMetadata current, long version, TicketType type) {
    if (current.status() != TicketStatus.TODO || current.version() != version
        || current.type() != type) {
      throw new TicketOptimisticLockingException("The ticket changed before it could be saved.");
    }
  }

  TicketDbo archiveMember(TicketDbo ticket) {
    final TicketDbo done = ticket.toBuilder().status(TicketStatus.DONE)
        .ticketSubState(Optional.empty()).ready(false).build();
    return board.at(ticket.id(), directory -> save(directory, done, board.headers.read(directory),
        (saved, write) -> {}, Optional.empty(), true));
  }

  private TicketDbo save(Path directory, TicketDbo input, TicketMetadata current,
      InitialChildren children, Optional<FailedRun> failedRun) throws IOException {
    return save(directory, input, current, children, failedRun, false);
  }

  private TicketDbo save(Path directory, TicketDbo input, TicketMetadata current,
      InitialChildren children, Optional<FailedRun> failedRun, boolean release) throws IOException {
    if (input.type() == TicketType.YOLO && input.status() == TicketStatus.DONE) {
      throw new IllegalArgumentException("Approve YOLO results from Test to archive the ticket.");
    }
    if (current.status() == TicketStatus.TODO) {
      batches.requireComplete(input.id());
    }
    if (input.version() != current.version()) {
      throw new TicketOptimisticLockingException("Stale ticket version for " + input.id());
    }
    final Optional<String> sourceBranch = input.releaseCandidate()
        .map(ReleaseCandidate::sourceBranch);
    if (input.type() != current.type()
        || current.status() != TicketStatus.TODO
        && !input.maintenance().equals(current.maintenance())
        || !sourceBranch.equals(current.releaseCandidate().map(ReleaseCandidate::sourceBranch))) {
      throw new IllegalArgumentException("The ticket type and release source are fixed.");
    }
    if (current.status() != TicketStatus.TODO
        && !input.releaseCandidate().equals(current.releaseCandidate())) {
      throw new IllegalArgumentException("Only To do release candidates can be edited.");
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
    final OffsetDateTime now = board.now();
    final Optional<OffsetDateTime> completed = input.status() == TicketStatus.DONE
        ? current.completed().or(() -> Optional.of(now)) : Optional.empty();
    final int iteration =
        input.status() == TicketStatus.TEST && current.status() != TicketStatus.TEST
            ? Math.incrementExact(current.responseVersion()) : current.responseVersion();
    final TicketDbo updated = input.toBuilder().version(Math.incrementExact(current.version()))
        .responseVersion(iteration).completed(completed).build();
    final Path destination = board.headers.location(updated.metadata());
    final boolean moved = current.status() != updated.status()
        || !current.ticketSubState().equals(updated.ticketSubState());
    try (final TicketWrite write = release ? board.writes().beginArchive(input.id(), directory)
        : board.writes().begin(input.id(), directory)) {
      write.yaml("ticket.yml", updated.metadata());
      if (!description(directory).equals(updated.text())) {
        write.text("description.md", updated.text());
      }
      if (moved) {
        stageTransition(write, updated, now, failedRun);
      }
      if (moved || (current.ready() != updated.ready() && updated.status() != TicketStatus.TEST
          && updated.status() != TicketStatus.DONE)) {
        board.timeLog().changed(write, updated, now);
      }
      children.stage(updated, write);
      write.update(destination);
    }
    board.locations.published(input.id(), destination);
    board.headers.invalidate(input.id());
    if (moved && (updated.status() == TicketStatus.TEST || updated.status() == TicketStatus.DONE
        || updated.releaseCandidate().isPresent() && !updated.ready())) {
      board.workflowChanged(new TicketWorkflowChange.Transition(updated.id(), updated.version()));
    }
    if (updated.responseVersion() > 0 && (updated.status() == TicketStatus.TEST
        || current.status() == TicketStatus.TEST || updated.status() == TicketStatus.DONE)) {
      board.testingChanged(input.id());
    }
    return updated;
  }

  private void stageTransition(TicketWrite write, TicketDbo ticket, OffsetDateTime now,
      Optional<FailedRun> failedRun) throws IOException {
    transitions.stage(write, new TicketTransitionDbo(ticket.id(), UUID.randomUUID(),
        ticket.version(), now, ticket.status(), ticket.ticketSubState(), failedRun),
        Optional.empty());
  }

  String description(Path directory) {
    final Path file = directory.resolve("description.md");
    return board.problems.read(file, () -> board.files().text(file));
  }
}
