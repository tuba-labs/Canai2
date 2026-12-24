package org.tubalabs.canai.board.ticket.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.tubalabs.canai.board.ticket.persistence.files.EventFixture.at;

import com.google.common.jimfs.Configuration;
import com.google.common.jimfs.Jimfs;
import java.io.IOException;
import java.nio.file.FileSystem;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.Test;
import org.tubalabs.canai.board.ticket.TicketDbo;
import org.tubalabs.canai.board.ticket.TicketDependencyDbo;
import org.tubalabs.canai.board.ticket.TicketDraft;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketOptimisticLockingException;
import org.tubalabs.canai.board.ticket.TicketPriority;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage.Edit;
import org.tubalabs.canai.tools.IdGenerator;

class TicketDependenciesTest extends TicketRepositoryFixture {
  private final TicketDraft draft = new TicketDraft("Work", "Depends on CA-261218-7E4A8B.",
      TicketPriority.MEDIUM, true, ENGINE, ENGINE);

  @Test
  void persistsDirectLinksAcrossRestartsMovesAndRemoval() throws IOException {
    final TicketDbo a = create();
    final TicketDbo b = store.tickets().createTicket(draft);
    assertThat(store.dependencies().list(b.id())).isEmpty();
    final String revision = store.children(b.id()).revision();
    final TicketDbo updated = store.edit(b.id(), edit(b, a.id()));
    assertThat(store.children(b.id()).revision()).isNotEqualTo(revision);
    final Path record = active(b.id()).resolve("dependencies")
        .resolve(new TicketDependencyDbo(b.id(), a.id()).id().toString()).resolve("metadata.yml");
    assertThat(at(record).exists()).isTrue();
    assertThatThrownBy(() -> store.deletion().delete(a.id(), a.version(), ticket -> {}))
        .isInstanceOf(TicketOptimisticLockingException.class).hasMessageContaining(b.id().value());
    final TicketDbo done = store.tickets().saveTicket(updated.toBuilder()
        .status(TicketStatus.DONE).ready(false).build());
    open();
    assertThat(store.dependencies().list(b.id())).containsExactly(a.id());
    final TicketDbo reopened = store.tickets().saveTicket(done.toBuilder()
        .status(TicketStatus.TODO).build());
    assertThatThrownBy(() -> store.edit(a.id(), edit(a, b.id())))
        .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("cycle");
    store.edit(b.id(), edit(reopened));
    assertThat(at(record).exists()).isFalse();
    store.deletion().delete(a.id(), a.version(), ticket -> {});
    assertThat(store.dependencies().list(b.id())).isEmpty();
  }

  @Test
  void rejectsForeignMissingDuplicateSelfAndUnreadableLinks() throws IOException {
    final TicketDbo a = create();
    final TicketDbo b = create();
    final TicketGitRepoStorage other = new TicketGitRepoStorage(
        Files.createDirectory(checkout.resolve("other")), new IdGenerator(), CLOCK, () -> DEFAULTS);
    final TicketId foreign = other.tickets().createTicket(draft).id();
    for (final List<TicketId> invalid : List.of(List.of(foreign), List.of(a.id()),
        List.of(b.id(), b.id()))) {
      assertThatThrownBy(() -> store.edit(a.id(), edit(a, invalid.toArray(TicketId[]::new))))
          .isInstanceOf(IllegalArgumentException.class);
    }
    assertThat(store.metadata(a.id()).version()).isOne();
    store.edit(a.id(), edit(a, b.id()));
    Files.move(active(b.id()), checkout.resolve("removed"));
    store.refresh();
    assertThat(store.problems()).anySatisfy(problem ->
        assertThat(problem.toString()).contains("Missing prerequisite", b.id().value()));
    at(active(a.id()).resolve("dependencies")
        .resolve(new TicketDependencyDbo(a.id(), b.id()).id().toString())
        .resolve("metadata.yml")).write("invalid");
    assertThatThrownBy(() -> store.dependencies().list(a.id()))
        .isInstanceOf(TicketDataException.class);
  }

  @Test
  void identifiesIndirectCyclesAndAllActiveDependants() throws IOException {
    try (final FileSystem files = Jimfs.newFileSystem(Configuration.unix())) {
      checkout = Files.createDirectory(files.getPath("/board"));
      open();
      final TicketDbo a = create();
      final TicketDbo b = dependingOn(a);
      final TicketDbo c = dependingOn(b);
      final TicketDbo d = dependingOn(a);
      assertThatThrownBy(() -> store.edit(a.id(), edit(a, c.id())))
          .isInstanceOf(IllegalArgumentException.class)
          .hasMessageContainingAll("cycle", a.id().value(), c.id().value(), b.id().value());
      assertThatThrownBy(() -> store.edit(a.id(), edit(a, a.id())))
          .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("itself");
      assertThat(store.deletion().inspect(a.id()).blocker().orElseThrow())
          .contains(b.id().value(), d.id().value());
      assertThat(store.dependencies().list(a.id())).isEmpty();
    }
  }

  private TicketDbo dependingOn(TicketDbo parent) {
    return store.register(draft, List.of(), List.of(), List.of(), "Reviewer", List.of(),
        Optional.empty(), List.of(parent.id()));
  }

  @Test
  void concurrentEditsCannotCreateACycle() throws Exception {
    final TicketDbo a = create();
    final TicketDbo b = create();
    final CountDownLatch start = new CountDownLatch(1);
    try (final ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
      final Future<Boolean> first = executor.submit(() -> attempt(start, a, b.id()));
      final Future<Boolean> second = executor.submit(() -> attempt(start, b, a.id()));
      start.countDown();
      assertThat(first.get()).isNotEqualTo(second.get());
    }
  }

  private boolean attempt(CountDownLatch start, TicketDbo owner, TicketId target)
      throws Exception {
    final Edit edit = edit(owner, target);
    start.await();
    try {
      store.edit(owner.id(), edit);
      return true;
    } catch (final IllegalArgumentException cycle) {
      assertThat(cycle).hasMessageContaining("cycle");
      return false;
    }
  }

  private Edit edit(TicketDbo owner, TicketId... dependencies) throws IOException {
    return new Edit(owner.version(), store.children(owner.id()).revision(), draft,
        List.of(), List.of(), List.of(), Set.of(), "Reviewer", List.of(dependencies));
  }
}
