package org.tubalabs.canai.board.ticket.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.tubalabs.canai.board.ticket.TicketDbo;
import org.tubalabs.canai.board.ticket.TicketDraft;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketMetadata;
import org.tubalabs.canai.board.ticket.TicketOptimisticLockingException;
import org.tubalabs.canai.board.ticket.TicketPriority;
import org.tubalabs.canai.board.ticket.TicketType;
import org.tubalabs.canai.board.ticket.attachments.TicketAttachmentDbo;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
import org.tubalabs.canai.board.ticket.cancellation.TicketCancellationDbo.State;
import org.tubalabs.canai.board.ticket.combine.MergeReview;
import org.tubalabs.canai.board.ticket.work.TicketLeaseDbo;
import org.tubalabs.canai.integration.ai.AIEffort;
import org.tubalabs.canai.integration.ai.AIModel;
import org.tubalabs.canai.integration.ai.EngineChoice;

class TodoMergesTest extends TicketRepositoryFixture {
  private final Map<TicketId, Long> selection = new LinkedHashMap<>();

  @ParameterizedTest
  @EnumSource(value = TicketType.class, names = {"IMPLEMENTATION", "SEQUENTIAL"})
  void preservesOrderAndContentAcrossReopen(TicketType mode) throws IOException {
    final TicketId parent = create().id();
    final TicketId first = add("Same", "  first\r\n\nend  ", parent);
    final TicketId last = add("Finish", "last\r\n", first, parent);
    final TicketId middle = add("Same", "next\n  indented");
    final TicketId dependent = add("Later", "", last, first, parent);
    final TicketDbo urgent = store.tickets().saveTicket(store.tickets().find(middle)
        .orElseThrow().toBuilder().priority(TicketPriority.EMERGENCY).build());
    store.categories().add(first, "Library", "User");
    store.categories().add(last, "Library", "User");
    store.categories().add(middle, "Search", "User");
    store.goals().add(last, 0, "User", "Last goal");
    store.goals().add(first, 0, "User", "First goal");
    upload(first, 1);
    upload(middle, 2);
    select(last, first);
    selection.put(middle, urgent.version());
    final MergeReview review = store.todoMerges().review(mode, selection);
    assertThat(review.ids()).containsExactly(first, last, middle);
    assertThat(review.redirects()).extracting(r -> r.ticket().id()).containsExactly(dependent);
    assertThatThrownBy(() -> confirm(review, List.of(last, first, middle)))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> confirm(review, List.of(first, first, last)))
        .isInstanceOf(IllegalArgumentException.class);
    final TicketId merged = confirm(review, List.of(middle, first, last));
    open();
    final TicketDbo ticket = store.tickets().find(merged).orElseThrow();
    assertThat(ticket.type()).isEqualTo(mode);
    assertThat(ticket.status()).isEqualTo(TicketStatus.TODO);
    assertThat(ticket.ready()).isFalse();
    assertThat(ticket.title()).isEqualTo("Merged ticket");
    assertThat(ticket.text()).isEqualTo(
        "Merged tickets:\n\n#1\nnext\n  indented\n\n#2\n  first\r\n\nend  \n\n#3\nlast\r\n");
    assertThat(ticket.priority()).isEqualTo(TicketPriority.EMERGENCY);
    assertThat(store.dependencies().list(merged)).containsExactly(parent);
    assertThat(store.dependencies().list(dependent)).containsExactlyInAnyOrder(parent, merged);
    assertThat(store.children(merged).categories()).extracting(c -> c.categoryId())
        .containsExactlyInAnyOrder("Library", "Search");
    assertThat(store.children(merged).goals()).extracting(g -> g.text())
        .containsExactly("First goal", "Last goal");
    assertThat(store.references().list(merged)).containsExactlyInAnyOrder(first, last, middle);
    assertThat(store.tickets().listActive()).extracting(TicketMetadata::id)
        .containsExactlyInAnyOrder(merged, parent, dependent);
    assertThat(store.subtasks().plan(merged).isPresent()).isEqualTo(review.sequential());
    if (review.sequential()) {
      assertThat(store.subtasks().names(merged)).isEqualTo("#1 Same\n#2 Same\n#3 Finish");
      assertThat(store.subtasks().progress(merged).total()).isEqualTo(3);
    }
    final List<TicketAttachmentDbo> files = store.attachments().list(merged);
    assertThat(files).extracting(TicketAttachmentDbo::storedFilename)
        .containsExactlyInAnyOrder("report.bin", "report(2).bin");
    assertThat(files).extracting(TicketAttachmentDbo::originalFilename)
        .containsExactlyInAnyOrder("report.bin", "report(2).bin");
    assertThat(files).extracting(this::bytes).containsExactlyInAnyOrder(1, 2);
    for (final TicketId id : review.ids()) {
      assertThat(store.cancellations().current(id).orElseThrow().state()).isEqualTo(State.CANCELED);
      assertThat(store.cancellations().current(id).orElseThrow().replacement()).contains(merged);
      assertThat(store.metadata(id).responseVersion()).isZero();
      assertThat(store.history().transitions(id)).hasSize(2);
    }
    assertThat(store.description(first)).isEqualTo("  first\r\n\nend  ");
    assertThatThrownBy(() -> confirm(review, review.ids()))
        .isInstanceOf(TicketOptimisticLockingException.class);
    assertThat(store.history().allIds()).hasSize(6);
  }

  @Test
  void blocksIndirectCycleBeforeRegistering() {
    final TicketId original = create().id();
    final TicketId dependent = add("Dependent", "", original);
    final TicketId bridge = add("Bridge", "", dependent);
    select(original, add("Later", "", bridge));
    final MergeReview review = review();
    assertThat(review.blockers()).anyMatch(message -> message.contains("cycle"));
    assertThatThrownBy(() -> confirm(review, review.ids()))
        .isInstanceOf(TicketOptimisticLockingException.class);
    assertThat(store.tickets().listActive()).hasSize(4);
  }

  @Test
  void staleCoreChildrenDependentsAndClaimsCannotPublish() {
    final TicketId first = create().id();
    final TicketId second = create().id();
    select(first, second);
    final MergeReview original = review();
    store.goals().add(first, 0, "User", "New goal");
    stale(original);
    final MergeReview beforeLink = review();
    final TicketId linked = add("Dependent", "", second);
    stale(beforeLink);
    final MergeReview beforeEdit = review();
    store.goals().add(linked, 0, "User", "Related edit");
    stale(beforeEdit);
    final MergeReview beforeClaim = review();
    final TicketLeaseDbo lease = store.leases().claim(store.metadata(first), UUID.randomUUID(),
        CLOCK.instant()).orElseThrow();
    stale(beforeClaim);
    store.leases().release(lease);
    store.tickets().saveTicket(store.tickets().find(second).orElseThrow().toBuilder()
        .title("Edited").build());
    stale(beforeClaim);
    assertThat(store.history().allIds()).hasSize(3);
    assertThat(store.dependencies().list(linked)).containsExactly(second);
  }

  @Test
  void resumesAfterRedirectAndFirstArchiveWithoutRepeatingEither() throws IOException {
    final TicketId first = create().id();
    final TicketId second = create().id();
    final TicketId dependent = add("Later", "", first, second);
    select(first, second);
    final MergeReview review = review();
    Files.createDirectories(archived(second));
    assertThatThrownBy(() -> confirm(review, review.ids()))
        .isInstanceOf(TicketStorageException.class);
    assertThat(archived(first).resolve("ticket.jsonl")).exists();
    assertThat(active(second).resolve("ticket.jsonl")).exists();
    assertThat(store.checkpoint(() -> true)).isFalse();
    Files.delete(archived(second));
    final TicketDbo unrelated = create();
    final Path pending = Files.createDirectory(checkout
        .resolve(".canai/.ticket-work").resolve(second.value()));
    open();
    assertThat(store.tickets().listActive()).containsExactly(unrelated.metadata());
    assertThat(store.problems()).anyMatch(p -> p.name().contains("Interrupted"));
    Files.move(pending, checkout.resolve("reviewed-write"));
    open();
    final TicketId merged = store.cancellations().current(first).orElseThrow()
        .replacement().orElseThrow();
    assertThat(store.cancellations().current(second).orElseThrow().replacement()).contains(merged);
    assertThat(store.dependencies().list(dependent)).containsExactly(merged);
    assertThat(store.metadata(dependent).version()).isEqualTo(2);
    assertThat(store.cancellations().history(first)).hasSize(1);
    assertThat(store.description(second)).isEqualTo("First line\r\nSecond line.\n");
    open();
    assertThat(store.history().allIds()).hasSize(5);
    assertThat(store.checkpoint(() -> true)).isTrue();
    stale(review);
  }

  @Test
  void cannotDropAnUnreadableUploadFromTheReview() throws IOException {
    final TicketId first = create().id();
    select(first, create().id());
    upload(first, 3);
    final TicketAttachmentDbo file = store.attachments().list(first).getFirst();
    Files.delete(active(first).resolve("attachments").resolve(file.id().toString())
        .resolve(file.storedFilename()));
    assertThatThrownBy(this::review).isInstanceOf(TicketDataException.class);
    assertThat(store.history().allIds()).hasSize(2);
  }

  @Test
  void ranksStepsSeparatelyAndUsesManualSelectionForUnrankedModels() throws IOException {
    final EngineChoice high = engine("gpt-6.3-astra", AIEffort.HIGH);
    final EngineChoice low = engine("gpt-6.3-astra", AIEffort.LOW);
    final EngineChoice sol = engine("gpt-6.2-sol", AIEffort.MAX);
    final TicketId first = store.tickets().createTicket(new TicketDraft("A", "",
        TicketPriority.LOW, false, high, sol)).id();
    final TicketId second = store.tickets().createTicket(new TicketDraft("B", "",
        TicketPriority.LOW, false, low, low)).id();
    select(first, second);
    final MergeReview review = review();
    assertThat(review.design().preferred()).isZero();
    assertThat(review.implementation().preferred()).isOne();
    select(create().id());
    final MergeReview manual = review();
    assertThat(manual.design().preferred()).isEqualTo(-1);
    assertThat(manual.implementation().preferred()).isEqualTo(-1);
    final TicketId result = store.todoMerges().confirm(manual.type(), selection,
        store.todoMerges().revision(manual), manual.ids().reversed(), "Manual", 2, 1, "Sam");
    assertThat(store.metadata(result).suggestedDesignEngine()).isEqualTo(ENGINE);
    assertThat(store.metadata(result).suggestedImplementationEngine()).isEqualTo(low);
  }

  private static EngineChoice engine(String name, AIEffort effort) {
    return new EngineChoice("codex", new AIModel(name), effort);
  }

  private void stale(MergeReview review) {
    assertThatThrownBy(() -> confirm(review, review.ids()))
        .isInstanceOf(TicketOptimisticLockingException.class);
  }

  private MergeReview review() {
    return store.todoMerges().review(TicketType.IMPLEMENTATION, selection);
  }

  private void select(TicketId... ids) {
    for (final TicketId id : ids) {
      selection.put(id, 1L);
    }
  }

  private TicketId confirm(MergeReview review, List<TicketId> order) throws IOException {
    return store.todoMerges().confirm(review.type(), selection, store.todoMerges().revision(review),
        order, "Merged ticket", 0, 0, "Sam");
  }

  private TicketId add(String title, String text, TicketId... parents) {
    return store.register(new TicketDraft(title, text, TicketPriority.MEDIUM, true, ENGINE, ENGINE),
        List.of(), List.of(), List.of(), "Sam", List.of(), Optional.empty(), List.of(parents)).id();
  }

  private void upload(TicketId owner, int value) {
    store.attachments().add(owner, "User", "report.bin", "application/octet-stream",
        new ByteArrayInputStream(new byte[] {(byte) value}));
  }

  private int bytes(TicketAttachmentDbo file) {
    final ByteArrayOutputStream content = new ByteArrayOutputStream();
    store.attachments().copyContent(file.ticketId(), file.id(), content);
    return content.toByteArray()[0];
  }
}
