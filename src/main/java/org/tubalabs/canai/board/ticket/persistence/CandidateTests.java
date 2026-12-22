package org.tubalabs.canai.board.ticket.persistence;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketMetadata;
import org.tubalabs.canai.board.ticket.TicketOptimisticLockingException;
import org.tubalabs.canai.board.ticket.attachments.TicketAttachmentDbo;
import org.tubalabs.canai.board.ticket.attachments.TicketAttachmentUpload;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
import org.tubalabs.canai.board.ticket.persistence.attachments.FileAttachments;
import org.tubalabs.canai.board.ticket.persistence.files.TicketWrite;
import org.tubalabs.canai.board.ticket.persistence.records.ChildRecords;
import org.tubalabs.canai.board.ticket.release.CandidateBoard;
import org.tubalabs.canai.board.ticket.release.CandidateBoard.Card;
import org.tubalabs.canai.board.ticket.release.CandidateBoard.Check;
import org.tubalabs.canai.board.ticket.release.CandidateEventDbo;
import org.tubalabs.canai.board.ticket.release.CandidateEventDbo.Kind;
import org.tubalabs.canai.board.ticket.release.CandidateGoalDbo;
import org.tubalabs.canai.board.ticket.release.CandidateTicketDbo;
import org.tubalabs.canai.board.ticket.testablegoal.TicketTestableGoalDbo;
import org.tubalabs.canai.board.ticket.work.ReleaseMemberDbo;

@RequiredArgsConstructor(access = AccessLevel.PACKAGE)
public final class CandidateTests {
  private final TicketBoard board;
  private final TicketGitRepoStorage store;
  private final FileAttachments files;
  private final ChildRecords<CandidateTicketDbo> snapshots;
  private final ChildRecords<CandidateGoalDbo> goals;
  private final ChildRecords<CandidateEventDbo> events;
  private volatile boolean running;

  void capture(TicketWrite write, ReleaseMemberDbo member) throws IOException {
    final TicketId id = member.included();
    final TicketId release = member.ticketId();
    final TicketMetadata ticket = store.metadata(id);
    final List<TicketTestableGoalDbo> active = store.goals().list(id, false);
    final StringBuilder history = new StringBuilder(store.description(id));
    store.comments().list(id).forEach(comment -> history.append("\nComment · ")
        .append(comment.content()));
    store.testResponses().history(id, active.stream().map(TicketTestableGoalDbo::id).toList())
        .forEach(test -> history.append("\nManual test ").append(test.responseVersion())
            .append(" · ").append(test.testedGoalText()).append(" · ").append(test.result())
            .append(" · ").append(test.comment()));
    store.aiTests().history(id).forEach(test -> history.append("\nImplementation AI · ")
        .append(test.testedGoalText()).append(" · ").append(test.verdict()).append(" · ")
        .append(test.comment()));
    snapshots.stage(write, new CandidateTicketDbo(release, member.id(), id, ticket.title(),
        ticket.aiTests(), active.size(), history.toString()), Optional.empty());
    for (final TicketTestableGoalDbo goal : active) {
      goals.stage(write, new CandidateGoalDbo(release, UUID.randomUUID(), id, goal.id(),
          goal.text()), Optional.empty());
    }
    final List<TicketAttachmentUpload> uploads = new ArrayList<>();
    for (final TicketAttachmentDbo file : files.list(id)) {
      uploads.add(new TicketAttachmentUpload(id + "-" + file.originalFilename(), file.mimeType(),
          () -> {
            final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            files.copyContent(id, file.id(), bytes);
            return new ByteArrayInputStream(bytes.toByteArray());
          }));
    }
    files.stageInitial(write, release, uploads, "Canai", board.now());
  }

  // Pre-upgrade active candidates have membership but no independent test records.
  public void resumeLegacy(TicketId id) {
    synchronized (store.releases()) {
      final TicketMetadata ticket = store.metadata(id);
      if (ticket.ticketSubState().filter(step ->
          step == TicketStatus.RUNNING.substate().AWAITING_ACCEPTANCE
              || step == TicketStatus.RUNNING.substate().RELEASING).isEmpty()
          || ticket.releaseCandidate().orElseThrow().targetBranch().startsWith("canai-rc/")
          || !events.requireAll(id).isEmpty() || !snapshots.requireAll(id).isEmpty()) {
        return;
      }
      final List<ReleaseMemberDbo> members = store.releases().members(id);
      final boolean accepted = ticket.ticketSubState()
          .filter(TicketStatus.RUNNING.substate().RELEASING::equals).isPresent();
      if (members.isEmpty() && !accepted) {
        return;
      }
      new ReleaseReview(store).whenReady(members, () -> board.at(id, directory -> {
        try (final TicketWrite write = board.writes().begin(id, directory)) {
          for (final ReleaseMemberDbo member : members) {
            capture(write, member);
          }
          if (accepted) {
            decide(write, new CandidateBoard(ticket, List.of(), List.of()), true,
                "Approved before candidate board upgrade.");
          }
          write.update();
        }
        return null;
      }));
    }
  }

  Optional<CandidateEventDbo> decision(TicketId id) {
    return events.requireAll(id).stream().filter(CandidateEventDbo::decision).findFirst();
  }

  public CandidateBoard view(TicketId id) {
    return store.readSnapshot(id, () -> {
      final TicketMetadata ticket = store.metadata(id);
      final String commit = ticket.releaseCandidate().orElseThrow().commitId();
      final List<CandidateEventDbo> log = events.requireAll(id).stream()
          .sorted(Comparator.comparingLong(CandidateEventDbo::sequence)).toList();
      final List<CandidateGoalDbo> all = goals.requireAll(id);
      final List<Card> cards = snapshots.requireAll(id).stream()
          .sorted(Comparator.comparing(item -> item.member().value()))
          .map(item -> card(item, all, log)).toList();
      final List<TicketId> members = store.releases().historicalMembers(id).stream()
          .map(ReleaseMemberDbo::included).sorted(Comparator.comparing(TicketId::value)).toList();
      for (int i = 0; i < log.size(); i++) {
        final CandidateEventDbo event = log.get(i);
        if (event.sequence() != i + 1L || !event.revision().equals(commit)
            || event.decision() && i != log.size() - 1) {
          throw new TicketOptimisticLockingException("Candidate evidence changed.");
        }
      }
      if (!members.equals(cards.stream().map(Card::id).toList())
          || cards.stream().mapToInt(card -> card.snapshot().goals()).sum() != all.size()) {
        throw new TicketOptimisticLockingException("Incomplete candidate snapshot.");
      }
      return new CandidateBoard(ticket, cards, log);
    });
  }

  private static Card card(CandidateTicketDbo item, List<CandidateGoalDbo> all,
      List<CandidateEventDbo> events) {
    final List<CandidateGoalDbo> selected = all.stream()
        .filter(goal -> goal.member().equals(item.member()))
        .sorted(Comparator.comparing(CandidateGoalDbo::id)).toList();
    if (selected.size() != item.goals()) {
      throw new TicketOptimisticLockingException("Candidate goals changed.");
    }
    final List<CandidateEventDbo> log = events.stream()
        .filter(event -> event.member().equals(Optional.of(item.member()))).toList();
    for (final CandidateEventDbo event : log) {
      if (event.goal().isPresent() && selected.stream().noneMatch(goal ->
          goal.goal().equals(event.goal().get()) && goal.text().equals(event.testedGoalText()))) {
        throw new TicketOptimisticLockingException("Candidate evidence no longer matches.");
      }
    }
    if (selected.isEmpty()) {
      return new Card(item, List.of(new Check(Optional.empty(), log)));
    }
    return new Card(item, selected.stream().map(goal -> new Check(Optional.of(goal), log.stream()
        .filter(event -> event.goal().equals(Optional.of(goal.goal()))).toList())).toList());
  }

  public boolean running() {
    return running;
  }

  public record Result(TicketId member, Optional<UUID> goal, Kind kind, String comment) {
  }

  public void human(TicketId id, long version, int sequence, Optional<TicketId> member,
      Optional<UUID> goal, Kind kind, String comment) {
    if (kind != Kind.ACCEPT_AI && (member.isEmpty()
        || kind != Kind.PASS && kind != Kind.FAIL && kind != Kind.BLOCKED)) {
      throw new IllegalArgumentException("Invalid verdict.");
    }
    synchronized (store.releases()) {
      final CandidateBoard current = require(id, version, sequence);
      final List<Result> results = new ArrayList<>();
      for (final Card card : current.cards()) {
        for (final Check check : card.checks()) {
          if (kind == Kind.ACCEPT_AI ? check.eligible()
              : member.get().equals(card.id()) && (goal.isEmpty() || goal.equals(check.key()))) {
            results.add(new Result(card.id(), check.key(), kind, comment));
          }
        }
      }
      if (results.isEmpty()) {
        throw new TicketOptimisticLockingException("No matching checks.");
      }
      append(current, results);
    }
  }

  public void run(TicketId id, long version, int sequence, String prompt,
      Function<CandidateBoard, List<Result>> operation) {
    final CandidateBoard current;
    synchronized (store.releases()) {
      current = require(id, version, sequence);
      append(current, List.of(new Result(null, Optional.empty(), Kind.RUN, prompt)));
      running = true;
    }
    try {
      final List<Result> results = operation.apply(current);
      synchronized (store.releases()) {
        append(view(id), results);
      }
    } catch (final RuntimeException failure) {
      append(view(id), List.of(new Result(null, Optional.empty(), Kind.INTERRUPTED,
          "Run interrupted. Review recorded results before retrying.")));
      throw failure;
    } finally {
      running = false;
    }
  }

  CandidateBoard require(TicketId id, long version, int sequence) {
    final CandidateBoard current = view(id);
    if (running || current.ticket().version() != version || current.events().size() != sequence
        || current.decision().isPresent()
        || !current.ticket().ticketSubState().equals(
            Optional.of(TicketStatus.RUNNING.substate().AWAITING_ACCEPTANCE))
        || store.releases().active().filter(ticket -> ticket.id().equals(id)).isEmpty()) {
      throw new TicketOptimisticLockingException("Reload the candidate and review its results.");
    }
    return current;
  }

  private void append(CandidateBoard current, List<Result> results) {
    final TicketId id = current.ticket().id();
    board.at(id, directory -> {
      try (final TicketWrite write = board.writes().begin(id, directory)) {
        long sequence = current.events().size();
        for (final Result result : results) {
          events.stage(write, new CandidateEventDbo(id, UUID.randomUUID(), ++sequence,
              Instant.now(), current.release().commitId(), Optional.ofNullable(result.member()),
              result.goal(), result.kind(), result.comment(), testedText(current, result)),
              Optional.empty());
        }
        write.update();
      }
      return null;
    });
  }

  private static String testedText(CandidateBoard current, Result result) {
    return result.goal().map(key -> current.cards().stream()
        .filter(card -> card.id().equals(result.member())).flatMap(card -> card.checks().stream())
        .filter(check -> check.key().equals(result.goal())).findFirst().orElseThrow().text())
        .orElse("");
  }

  void decide(TicketWrite write, CandidateBoard current, boolean accept, String comment)
      throws IOException {
    events.stage(write, new CandidateEventDbo(current.ticket().id(), UUID.randomUUID(),
        current.events().size() + 1L, Instant.now(), current.release().commitId(),
        Optional.empty(), Optional.empty(), accept ? Kind.APPROVE : Kind.REJECT, comment, ""),
        Optional.empty());
  }
}
