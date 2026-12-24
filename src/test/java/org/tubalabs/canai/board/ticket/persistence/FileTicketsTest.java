package org.tubalabs.canai.board.ticket.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.tubalabs.canai.board.ticket.persistence.files.EventFixture.at;

import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.YearMonth;
import java.util.ArrayDeque;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.tubalabs.canai.board.ticket.Maintenance;
import org.tubalabs.canai.board.ticket.ReleaseCandidate;
import org.tubalabs.canai.board.ticket.TicketDbo;
import org.tubalabs.canai.board.ticket.TicketDraft;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketOptimisticLockingException;
import org.tubalabs.canai.board.ticket.TicketPriority;
import org.tubalabs.canai.board.ticket.TicketType;
import org.tubalabs.canai.board.ticket.attachments.TicketAttachmentUpload;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
import org.tubalabs.canai.board.ticket.comments.TicketCommentDbo;
import org.tubalabs.canai.board.ticket.memory.TicketMemoryCategoryDbo;
import org.tubalabs.canai.board.ticket.persistence.files.TicketFiles;
import org.tubalabs.canai.board.ticket.persistence.files.TicketTransactions;
import org.tubalabs.canai.board.ticket.persistence.files.TicketWrite;
import org.tubalabs.canai.board.ticket.persistence.files.TicketYaml;

class FileTicketsTest extends TicketRepositoryFixture {
  @Test
  void maintenanceUsesLocalArchiveAlongsideExistingBoardHistory(@TempDir Path registration)
      throws IOException {
    checkout = Files.createDirectory(registration.resolve("board"));
    open();
    final TicketFiles files = new TicketFiles(checkout);
    final TicketDbo ordinary = create();
    store.tickets().saveTicket(ordinary.toBuilder().status(TicketStatus.DONE).build());
    final TicketDraft draft = new TicketDraft("Inspect", "Local check", TicketPriority.HIGH,
        false, ENGINE, ENGINE).toBuilder().type(TicketType.MAINTENANCE)
        .maintenance(Optional.of(new Maintenance(Maintenance.Scope.READ_ONLY, ""))).build();
    final TicketDbo task = store.tickets().createTicket(draft);
    final TicketDbo done = store.tickets().saveTicket(task.toBuilder()
        .status(TicketStatus.DONE).build());
    final Path local = files.maintenanceArchive().resolve("2026-11").resolve(task.id().value());
    assertThat(files.text(local.resolve("description.md"))).isEqualTo("Local check");
    assertThat(active(task.id())).doesNotExist();
    assertThat(archived(task.id())).doesNotExist();
    open();
    store.reloadTickets(true);
    assertThat(store.history().archiveMonths()).containsExactly(YearMonth.of(2026, 11));
    assertThat(store.history().listArchived(YearMonth.of(2026, 11)))
        .extracting(ticket -> ticket.id()).containsExactlyInAnyOrder(task.id(), ordinary.id());
    assertThat(store.display().tickets().find(task.id())).contains(done);
    assertThat(store.display().timeLog().history(task.id())).isNotEmpty();
    assertThat(store.tickets().find(task.id())).contains(done);
    Files.move(local, archived(task.id()));
    open();
    assertThat(store.tickets().find(task.id())).contains(done);
    assertThat(store.problems()).isEmpty();
  }

  @Test
  void interruptedAcceptanceKeepsTheLocalTicketAndBlocksDependencyEvidence(
      @TempDir Path registration) throws IOException {
    final TicketFiles files = new TicketFiles(Files.createDirectory(registration.resolve("board")));
    final TicketId id = new TicketId("CA-261128-ABC234");
    final Path local = files.privateTickets().resolve(id.value());
    try (final TicketWrite write = new TicketTransactions(files).begin(id, local)) {
      write.text("description.md", "Private task");
      write.create();
    }
    Files.createDirectories(files.acceptance(id));
    final TicketTransactions writes = new TicketTransactions(files);
    assertThatThrownBy(() -> {
      try (final TicketWrite write = writes.beginAcceptance(id)) {
        write.accept(List.of());
      }
    }).isInstanceOf(java.nio.file.FileAlreadyExistsException.class);
    final Path pending = writes.privateWork().resolve(id.value());
    assertThat(files.text(files.yoloArchive(id).resolve("description.md"))).isEqualTo("Private task");
    assertThat(pending.resolve("committed")).doesNotExist();
    assertThat(pending.resolve("plan.yml")).content().contains("accepted/" + id);
    final TicketGitRepoStorage recovered = new TicketGitRepoStorage(registration.resolve("board"),
        date -> id, CLOCK, () -> DEFAULTS);
    assertThat(recovered.dependencies().acceptedParents(id)).isEmpty();
  }

  @Test
  void publishesTheTicketOnlyAfterStagingAllCategoryLinks() throws IOException {
    final TicketId id = new TicketId("CA-261128-ABC234");
    store = new TicketGitRepoStorage(checkout, date -> id, CLOCK, () -> DEFAULTS);
    final TicketDraft draft = new TicketDraft("Review", "", TicketPriority.HIGH, true,
        ENGINE, ENGINE);

    assertThatThrownBy(() -> store.register(draft, List.of("Build", "bad,name"), List.of(),
        List.of(), "System"))
        .isInstanceOf(IllegalArgumentException.class);
    final TicketAttachmentUpload failed = new TicketAttachmentUpload("notes.txt", "text/plain",
        () -> {
          throw new IOException("Upload failed");
        });
    assertThatThrownBy(() -> store.register(draft, List.of("Build"), List.of("Goal"),
        List.of(failed), "System")).isInstanceOf(TicketStorageException.class);
    assertThat(active(id)).doesNotExist();
    assertThat(store.tickets().listActive()).isEmpty();

    final TicketDbo registered = store.register(draft, List.of("Build", "UI", "Build"),
        List.of(), List.of(), "System");
    assertThat(registered.version()).isOne();
    open();
    assertThat(store.tickets().find(id)).contains(registered);
    assertThat(store.categories().list(id)).extracting(TicketMemoryCategoryDbo::categoryId)
        .containsExactlyInAnyOrder("Build", "UI");
  }

  @Test
  void readsLegacyTicketDefaultsWithoutRewritingUntilEdited() throws IOException {
    final TicketDbo initial = create();
    assertThat(initial.branchName()).isEmpty();
    final ObjectNode fields = TicketYaml.fields(initial.metadata());
    fields.remove("suggestedDesignEngine");
    fields.remove("skipDesign");
    fields.remove("branchName");
    fields.remove("type");
    ((ObjectNode) fields.get("suggestedImplementationEngine")).remove("harness");
    final Path yaml = active(initial.id()).resolve("ticket.yml");
    final byte[] legacy = TicketYaml.bytes(fields);
    at(yaml).write(legacy);
    open();
    assertThat(store.tickets().listActive()).containsExactly(initial.metadata());
    assertThat(store.tickets().find(initial.id())).contains(initial);
    assertThat(initial.type()).isSameAs(TicketType.IMPLEMENTATION);
    assertThat(at(yaml).read().getBytes(java.nio.charset.StandardCharsets.UTF_8)).isEqualTo(legacy);
    store.tickets().saveTicket(initial.toBuilder().title("Edited").build());
    assertThat(at(yaml).read()).contains("suggestedDesignEngine:", "harness: \"fixture\"",
        "skipDesign: false", "type: \"IMPLEMENTATION\"");
  }

  @Test
  void releaseCandidateRetagsAnUnchangedSuggestionWhenTheFullIdCollides() throws IOException {
    final TicketDbo existing = create();
    final TicketId next = new TicketId("CA-261128-XYZ234");
    store = new TicketGitRepoStorage(checkout, date -> next, CLOCK, () -> DEFAULTS);
    final ReleaseCandidate release = new ReleaseCandidate("a".repeat(40), "test", "main",
        ReleaseCandidate.suggestTag(CLOCK.instant(), existing.id()));
    final TicketDbo registered = store.tickets().createTicket(TicketDraft.release(release,
        existing.id(), CLOCK.instant(), ENGINE, ENGINE));

    assertThat(registered.id()).isEqualTo(next);
    assertThat(registered.title()).isEqualTo("Release Candidate 20261128-0130-XYZ234");
    assertThat(registered.releaseCandidate().orElseThrow().tagName())
        .isEqualTo("20261128-0130-XYZ234");
    assertThat(registered.branchName()).isEmpty();
    open();
    assertThat(store.tickets().find(next)).contains(registered);
    assertThat(store.tickets().listActive()).contains(registered.metadata());
  }

  @Test
  void reservesFullIdsAcrossActiveAndArchivedDirectories() throws IOException {
    final TicketId done = new TicketId("CA-260518-ABC234");
    final TicketId active = new TicketId("CA-260519-ABC234");
    final TicketId next = new TicketId("CA-260519-DEF567");
    final ArrayDeque<TicketId> candidates = new ArrayDeque<>(
        List.of(done, active, done, active, next));
    store = new TicketGitRepoStorage(checkout, date -> candidates.remove(), CLOCK, () -> DEFAULTS);
    final TicketDbo first = create();
    store.tickets().saveTicket(first.toBuilder().status(TicketStatus.DONE).build());
    assertThat(create().id()).isEqualTo(active);
    final TicketDbo named = store.tickets().createTicket(new TicketDraft("Next", "",
        TicketPriority.LOW, false, ENGINE, ENGINE, "fix_2"));
    assertThat(named.id()).isEqualTo(next);
    assertThat(named.branchName()).isEqualTo("canai/CA-260519-DEF567_fix_2");
    assertThat(candidates).isEmpty();
    assertThat(archived(done)).isDirectory();
    open();
    assertThat(store.tickets().find(next)).contains(named);
    assertThat(store.tickets().listActive()).extracting(data -> data.id())
        .containsExactly(active, next);
    assertThat(store.history().listArchived(YearMonth.of(2026, 11)))
        .extracting(data -> data.id()).containsExactly(done);
  }

  @Test
  void validatesBranchOwnershipAndSuffixOnDomainWrites() {
    final TicketDbo ticket = create();
    final String prefix = "canai/" + ticket.id().value() + "_";
    final String longest = "x".repeat(50);
    final String tooLong = longest + "x";
    for (final String invalid : List.of("fix", " ", prefix, prefix + "UPPER", prefix + "a b",
        prefix + "new\nline", prefix + "ø", prefix + "../other",
        "canai/" + ticket.id().shortId() + "_fix", "canai/CA-260519-ABC234_fix")) {
      assertThatThrownBy(() -> ticket.toBuilder().branchName(invalid).build())
          .isInstanceOf(IllegalArgumentException.class);
    }
    assertThatThrownBy(() -> store.tickets().createTicket(new TicketDraft("Bad suffix", "",
        TicketPriority.LOW, false, ENGINE, ENGINE, "feature/bad")))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> store.tickets().createTicket(new TicketDraft("Long suffix", "",
        TicketPriority.LOW, false, ENGINE, ENGINE, tooLong)))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> store.tickets().saveTicket(ticket.toBuilder()
        .branchName(prefix + tooLong).build())).isInstanceOf(IllegalArgumentException.class);
    final TicketDbo updated = store.tickets().saveTicket(ticket.toBuilder()
        .branchName(prefix + longest).build());
    assertThat(updated.branchName()).isEqualTo(prefix + longest);
    assertThat(store.tickets().listActive()).containsExactly(updated.metadata());
  }

  @Test
  void roundTripsCoreMetadataAndMovesTheWholeTicket() throws IOException {
    final TicketDbo initial = create();
    final TicketId id = initial.id();
    final Path description = active(id).resolve("description.md");
    final String prefix = Files.readString(at(description).log());
    final TicketDbo running = store.tickets().saveTicket(initial.toBuilder()
        .status(TicketStatus.RUNNING).branchName("canai/" + id.value() + "_review")
        .ticketSubState(Optional.of(TicketStatus.RUNNING.substate().DESIGNING))
        .ready(true).suggestedDesignEngine(ENGINE).suggestedImplementationEngine(ENGINE).build());

    assertThat(Files.readString(at(description).log())).startsWith(prefix)
        .containsOnlyOnce("description.md");
    assertThat(at(active(id).resolve("ticket.yml")).read())
        .contains("RUNNING", "DESIGNING", id.value())
        .doesNotContain("First line", "class:", "testGoals");
    open();
    final TicketDbo restored = store.tickets().find(id).orElseThrow();
    assertThat(restored).isEqualTo(running);
    assertThat(restored.status()).isSameAs(TicketStatus.RUNNING);
    assertThat(restored.ticketSubState().orElseThrow()).isSameAs(
        TicketStatus.RUNNING.substate().DESIGNING);
    final TicketCommentDbo comment = store.comments().add(id, "Petter", "Keep this.");
    final TicketDbo done = store.tickets().saveTicket(running.toBuilder().status(TicketStatus.DONE)
        .ticketSubState(Optional.empty()).build());
    assertThat(done.completed()).isPresent();
    assertThat(active(id)).doesNotExist();
    assertThat(store.tickets().listActive()).isEmpty();
    open();
    assertThat(store.history().archiveMonths()).containsExactly(YearMonth.of(2026, 11));
    assertThat(store.tickets().find(id)).contains(done);
    final TicketDbo reopened = store.tickets()
        .saveTicket(done.toBuilder().status(TicketStatus.TODO).build());
    assertThat(reopened.id()).isEqualTo(id);
    assertThat(reopened.branchName()).isEqualTo(running.branchName());
    assertThat(reopened.completed()).isEmpty();
    assertThat(archived(id)).doesNotExist();
    assertThat(store.comments().find(id, comment.id())).contains(comment);
    assertThat(store.tickets().listActive()).containsExactly(reopened.metadata());
  }

  @Test
  void rejectsStaleCoreWritesAndProtectsLifecycleFields() {
    final TicketDbo initial = create();
    final TicketDbo edited = store.tickets()
        .saveTicket(initial.toBuilder().title("Edited").build());
    assertThat(edited.version()).isEqualTo(initial.version() + 1);
    assertThatThrownBy(() -> store.tickets().saveTicket(initial))
        .isInstanceOf(TicketOptimisticLockingException.class);
    assertThatThrownBy(
        () -> store.tickets().saveTicket(edited.toBuilder().responseVersion(5).build()))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> store.tickets()
        .saveTicket(edited.toBuilder().created(edited.created().plusDays(1)).build()))
        .isInstanceOf(IllegalArgumentException.class);
    assertThat(store.tickets().find(initial.id())).contains(edited);
    assertThatThrownBy(() -> initial.toBuilder().title("line\nbreak").build())
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> ENGINE.toBuilder().harness("provider\n").build())
        .isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  void failedStagingAndOccupiedMoveDestinationsLeaveTheLastSavedTicketVisible() throws IOException {
    final TicketDbo initial = create();
    assertThat(store.tickets().listActive()).containsExactly(initial.metadata());
    assertThatThrownBy(() -> store.tickets().saveTicket(initial.toBuilder().text("\uD800").build()))
        .isInstanceOf(TicketStorageException.class);
    assertThat(store.tickets().find(initial.id())).contains(initial);
    final Path destination = Files.createDirectories(archived(initial.id()));
    Files.writeString(destination.resolve("user-data"), "Keep me");
    assertThatThrownBy(
        () -> store.tickets().saveTicket(initial.toBuilder().status(TicketStatus.DONE).build()))
        .isInstanceOf(TicketStorageException.class);
    assertThat(store.tickets().listActive()).containsExactly(initial.metadata());
    assertThat(store.tickets().find(initial.id())).contains(initial);
    assertThat(Files.readString(destination.resolve("user-data"))).isEqualTo("Keep me");
  }
}
