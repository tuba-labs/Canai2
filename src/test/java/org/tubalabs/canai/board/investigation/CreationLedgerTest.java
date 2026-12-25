package org.tubalabs.canai.board.investigation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import com.google.common.jimfs.Configuration;
import com.google.common.jimfs.Jimfs;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileSystem;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.tubalabs.canai.board.CardColor;
import org.tubalabs.canai.board.investigation.CreationBatch.Draft;
import org.tubalabs.canai.board.investigation.CreationStateDbo.Status;
import org.tubalabs.canai.board.investigation.PlanOperationDbo.Outcome;
import org.tubalabs.canai.board.investigation.TurnDbo.Kind;
import org.tubalabs.canai.board.prompts.context.InvestigationContext;
import org.tubalabs.canai.board.ticket.BacklogChange;
import org.tubalabs.canai.board.ticket.TicketDbo;
import org.tubalabs.canai.board.ticket.TicketDraft;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketMetadata;
import org.tubalabs.canai.board.ticket.TicketPriority;
import org.tubalabs.canai.board.ticket.TicketType;
import org.tubalabs.canai.board.ticket.TicketWork;
import org.tubalabs.canai.board.ticket.persistence.MemoryTickets;
import org.tubalabs.canai.board.ticket.persistence.TicketDependencies;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage.Origin;
import org.tubalabs.canai.board.ticket.persistence.TicketStorageException;
import org.tubalabs.canai.board.ticket.template.TicketTemplate;
import org.tubalabs.canai.board.ticket.template.TicketTemplateDbo;
import org.tubalabs.canai.integration.ai.EngineChoice;
import org.tubalabs.canai.integration.ai.prompts.PromptCatalog;
import org.tubalabs.canai.integration.ai.prompts.contract.PromptReply.CreationPlan.Assignment;
import org.tubalabs.canai.integration.ai.prompts.template.PromptFragments;

@Tag("automated-integration")
class CreationLedgerTest extends CreationOrderFixture {
  private static CreationBatch batch(Draft... drafts) {
    return new CreationBatch(List.of(drafts), "More trees", false);
  }

  @Test
  void keepsApprovedScopeBoundToItsOriginalNamesAfterReplay() throws IOException {
    final InvestigationStore chats = new InvestigationStore(checkout);
    final UUID id = chats.create("Priorities").id();
    final TurnDbo message = chats.begin(chats.read(id), Kind.CHAT, "Colour", List.of(),
        Optional.empty());
    final Conversation current = chats.read(id);
    final Conversation.Turn latest = current.latest().orElseThrow();
    final PlanScope scope = new PlanScope("Colours", "Update the menu", 2,
        List.of(TicketType.IMPLEMENTATION, TicketType.TEST_FEATURE), List.of(), List.of(),
        List.of(), List.of());
    final BacklogPlan plan = BacklogPlan.prepare("board", current, scope, List.of(),
        store.display(), DEFAULTS, ENGINE, List.of(), false);
    chats.exchanges().suggestions(latest, Optional.empty(), Optional.empty(), Optional.of(plan));
    final InvestigationFiles files = new InvestigationFiles(checkout);
    final Path path = files.attempt(message, latest.attempt());
    files.writeText(path.resolve("response.txt"), "{\"answer\":\"Review the plan.\"}");
    chats.exchanges().finish(message, ExchangeDbo.Status.COMPLETED, Optional.empty(),
        Optional.empty());
    final TicketCreation creation = chats.creation(chats.read(id), message.id());
    final String old = plan.toString().replace("TEST_FEATURE", "MICRO_IMPLEMENTATION");
    final UUID revision = UUID.nameUUIDFromBytes(old.getBytes(StandardCharsets.UTF_8));
    creation.save(creation.read().toBuilder().status(Status.RUNNING)
        .user("Reviewer").planRevision(revision).build());
    final Path saved = path.resolve("plan.yml");
    final String original = files.text(saved).replace("TEST_FEATURE", "MICRO_IMPLEMENTATION")
        .replace(plan.revision().toString(), revision.toString());
    files.writeText(saved, original);
    final InvestigationStore restored = new InvestigationStore(checkout);
    final TicketCreation resumed = restored.creation(restored.read(id), message.id());
    assertThat(resumed.plan().orElseThrow().scope().create())
        .containsExactly(TicketType.IMPLEMENTATION);
    assertThat(resumed.read().status()).isEqualTo(Status.RUNNING);
    assertThat(files.text(saved)).isEqualTo(original);
    files.writeText(saved, original.replace("Update the menu", "Change the scope"));
    assertThatThrownBy(resumed::read).isInstanceOf(IOException.class);
  }

  @Test
  void reconcilesLostEditAcknowledgementAndCountsItAgainstNextBatch() throws IOException {
    final TicketId ticket = create().id();
    final TicketId second = create().id();
    final InvestigationStore chats = new InvestigationStore(checkout);
    final UUID id = chats.create("Priorities").id();
    final TurnDbo message = chats.begin(chats.read(id), Kind.CHAT, "Unblock work", List.of(),
        Optional.empty());
    final Conversation current = chats.read(id);
    final Conversation.Turn latest = current.latest().orElseThrow();
    final PlanScope scope = new PlanScope("Unblock work", "Postpone independent work", 2,
        List.of(TicketType.IMPLEMENTATION), List.of(ticket, second), List.of(TicketPriority.LOW),
        List.of(), List.of());
    final BacklogPlan plan = BacklogPlan.prepare("board", current, scope,
        List.of(new Assignment(1, "Tree 1", List.of(ticket))), store.display(), DEFAULTS, ENGINE,
        List.of(), false);
    chats.exchanges().suggestions(latest, Optional.empty(), Optional.empty(), Optional.of(plan));
    final InvestigationFiles files = new InvestigationFiles(checkout);
    files.writeText(files.attempt(message, latest.attempt()).resolve("response.txt"),
        "{\"answer\":\"Review the plan.\"}");
    chats.exchanges().finish(message, ExchangeDbo.Status.COMPLETED, Optional.empty(),
        Optional.empty());
    final TicketCreation creation = chats.creation(chats.read(id), message.id());
    final CreationLedger ledger = creation.ledger(store);
    final BacklogChange change = new BacklogChange(ticket, "LOW", List.of(), List.of(),
        List.of(), List.of());
    assertThatThrownBy(() -> ledger.edit(creation.read(), change))
        .isInstanceOf(InvestigationConflict.class);
    final CreationStateDbo state = creation.save(creation.read().toBuilder().status(Status.RUNNING)
        .user("Reviewer").build());
    final PlanOperationDbo result = ledger.edit(state, change);
    assertThat(result.outcome()).isEqualTo(Outcome.COMPLETED);
    final Path metadata = creation.directory().resolve("operations").resolve(result.id().toString())
        .resolve("metadata.yml");
    files.save(metadata, result.toBuilder().outcome(Outcome.PENDING).build());
    open();
    final InvestigationStore restored = new InvestigationStore(checkout);
    final TicketCreation resumed = restored.creation(restored.read(id), message.id());
    final CreationLedger recovered = resumed.ledger(store);
    assertThat(recovered.recover(state)).isFalse();
    assertThat(recovered.edit(state, change).id()).isEqualTo(result.id());
    assertThat(recovered.edits()).singleElement().satisfies(edit ->
        assertThat(edit.outcome()).isEqualTo(Outcome.COMPLETED));
    assertThat(store.metadata(ticket).version()).isEqualTo(2);
    assertThatThrownBy(() -> recovered.stage(state, batch(draft(1), draft(2, 1))))
        .hasMessageContaining("Maximum");
    assertThatThrownBy(() -> recovered.stage(state, batch(typed(1,
        new TicketWork(TicketType.YOLO, "", ""))))).hasMessageContaining("outside");
    assertThatThrownBy(() -> recovered.edit(state, new BacklogChange(second, "LOW",
        List.of(), List.of(), List.of(), List.of()))).hasMessageContaining("slots");
    assertThatThrownBy(() -> recovered.publish(state)).hasMessageContaining("assignments");
    recovered.stage(state, batch(linked(1, "Tree 1", ticket)));
    recovered.publish(state);
    assertThat(resumed.read().status()).isEqualTo(Status.LIMIT);
    assertThat(store.tickets().listActive()).hasSize(3);
    assertThat(recovered.page(1).getFirst().prerequisites()).containsExactly(ticket);
    assertThat(store.metadata(recovered.page(1).getFirst().id()).ready()).isFalse();
  }

  @Test
  void recoversOnlyApprovedLinksTogetherWithEarlierBatchNumbers() throws IOException {
    final TicketId base = create().id();
    final TicketId other = create().id();
    final TicketOrder order = new TicketOrder(true, 2, true, true, false, ENGINE, CODER);
    final Assignment assignment = new Assignment(2, "Tree 2", List.of(base));
    final TicketCreation creation = order(order, assignment);
    final CreationLedger ledger = creation.ledger(store);
    final CreationStateDbo initial = creation.read();
    assertThatThrownBy(() -> ledger.stage(initial,
        new CreationBatch(List.of(draft(1)), "", true))).hasMessageContaining("assignments");
    final Draft extra = linked(1, "Tree 1", base);
    assertThatThrownBy(() -> ledger.stage(initial, batch(extra))).hasMessageContaining("approved");
    ledger.stage(initial, batch(draft(1)));
    ledger.publish(initial);
    final CreationStateDbo next = creation.read();
    for (final Draft invalid : List.of(draft(2), linked(2, "Tree 2", other),
        linked(2, "Different", base), linked(2, "Tree 2", base, base))) {
      assertThatThrownBy(() -> ledger.stage(next, batch(invalid))).hasMessageContaining("approved");
    }
    ledger.stage(next, new CreationBatch(List.of(linked(2, "Tree 2", base)), "", true));
    open();
    final TicketCreation restarted = new InvestigationStore(checkout).creation(chat, turn);
    final CreationLedger recovered = restarted.ledger(store);
    assertThat(recovered.recover(next)).isTrue();
    assertThat(recovered.recover(restarted.read())).isFalse();
    final List<CreationLedger.Entry> entries = recovered.page(1);
    assertThat(entries).hasSize(2);
    assertThat(entries.getLast().prerequisites()).containsExactlyInAnyOrder(base,
        entries.getFirst().id());
    assertThat(store.metadata(entries.getLast().id()).ready()).isTrue();
    assertThat(store.tickets().listActive()).hasSize(4);
  }

  private static Draft linked(int number, String title, TicketId... ids) {
    return new Draft(number, title, "Model", List.of("Four seasons"), List.of(), List.of(),
        number == 1 ? List.of() : List.of(1), TicketWork.IMPLEMENTATION, List.of(ids));
  }

  @Test
  void resumesWithSeparateFeatureValuesAndNoRawGoals() throws IOException {
    final TicketTemplateDbo fields = TicketTemplateDbo.builder().id(UUID.randomUUID())
        .revision(UUID.randomUUID()).name("Check").ticketType(TicketType.TEST_FEATURE)
        .title("Check ${url}").description("In view at ${url}").goals(1).build();
    final TicketTemplate template = new TicketTemplate(fields, List.of("Open ${url}"), List.of());
    final TicketCreation creation = order(new TicketOrder(true, 2, false, true, true, ENGINE,
        CODER, fields.revision(), template));
    assertThat(InvestigationContext.ticketInstructions(creation.context(), false,
        new PromptFragments(new PromptCatalog(List.of())::bundled)))
        .contains("Never ask the user for placeholder values", "Open ${url}", "templateValues");
    final CreationStateDbo state = creation.read();
    creation.ledger(store).stage(state, batch(view(1, "/settings"), view(2, "/help")));
    open();
    final TicketCreation restarted = new InvestigationStore(checkout).creation(chat, turn);
    final CreationLedger recovered = restarted.ledger(store);
    assertThat(recovered.recover(state)).isTrue();
    assertThat(recovered.page(1)).hasSize(2);
    for (final CreationLedger.Entry entry : recovered.page(1)) {
      final String url = entry.number() == 1 ? "/settings" : "/help";
      final TicketMetadata ticket = store.metadata(entry.id());
      assertThat(ticket.type()).isEqualTo(TicketType.TEST_FEATURE);
      assertThat(ticket.skipDesign()).isTrue();
      assertThat(ticket.title()).isEqualTo("Check " + url);
      assertThat(store.description(entry.id())).containsOnlyOnce("In view at " + url)
          .doesNotContain("${url}");
      assertThat(store.children(entry.id()).goals()).extracting(goal -> goal.text())
          .containsExactly("Open " + url);
    }
  }

  private static Draft view(int number, String url) {
    return new Draft(number, "Check " + url, "In view at " + url, List.of("Open " + url),
        List.of(), List.of(), List.of(), TicketWork.IMPLEMENTATION, List.of(), Map.of("url", url));
  }

  @Test
  void recoversFilledRequirementsOnceForEachTicket() throws IOException {
    final TicketTemplateDbo fields = TicketTemplateDbo.builder().id(UUID.randomUUID())
        .revision(UUID.randomUUID()).name("Views").title("Visit ${url}")
        .description("Check ${url}").goals(2).build();
    final TicketTemplate template = new TicketTemplate(fields,
        List.of("Reload ${url}", "Keyboard works"), List.of());
    final TicketCreation creation = order(new TicketOrder(true, 2, false, true, true, ENGINE,
        CODER, fields.revision(), template));
    final CreationLedger ledger = creation.ledger(store);
    final CreationStateDbo state = creation.read();
    ledger.stage(state, batch(
        new Draft(1, "Visit /settings", "Check /settings", List.of("Reload /settings"),
            List.of(), List.of(), List.of(), null, List.of(), Map.of("url", "/settings")),
        new Draft(2, "Visit ${url}", "Extra", List.of("Reload ${url}"),
            List.of(), List.of(), List.of(), null, List.of(), Map.of("url", "/reports"))));
    open();
    final CreationLedger recovered = new InvestigationStore(checkout).creation(chat, turn)
        .ledger(store);
    assertThat(recovered.recover(state)).isTrue();
    assertThat(recovered.page(1)).hasSize(2).allSatisfy(entry -> {
      final String url = entry.number() == 1 ? "/settings" : "/reports";
      assertThat(entry.title()).isEqualTo("Visit " + url);
      assertThat(store.description(entry.id())).containsOnlyOnce("Check " + url)
          .doesNotContain("${url}");
      assertThat(store.children(entry.id()).goals()).extracting(goal -> goal.text())
          .containsExactly("Reload " + url, "Keyboard works");
    });
  }

  @Test
  void resumesMixedTemplateBatchWithoutAuthorizingYolo() throws IOException {
    final TicketTemplateDbo fields = TicketTemplateDbo.builder().id(UUID.randomUUID())
        .revision(UUID.randomUUID()).name("Common").priority(TicketPriority.HIGH).color("TEAL")
        .description("Check all seasons.").goals(1).categories(1).branchSuffix("season").build();
    final TicketTemplate template = new TicketTemplate(fields, List.of("Spring"), List.of("Trees"));
    final EngineChoice codex = new EngineChoice("codex", null, null);
    final TicketCreation creation = order(new TicketOrder(true, 4, true, true, true, ENGINE, codex,
        fields.revision(), template));
    final CreationLedger ledger = creation.ledger(store);
    final CreationBatch batch = batch(typed(1, TicketWork.IMPLEMENTATION),
        typed(2, TicketWork.IMPLEMENTATION),
        typed(3, new TicketWork(TicketType.MAINTENANCE, "REPOSITORY", "trees.txt")),
        typed(4, new TicketWork(TicketType.YOLO, "", "")));
    final CreationStateDbo state = creation.read();
    assertThatThrownBy(() -> ledger.stage(state, batch)).hasMessageContaining("disabled");
    assertThat(store.tickets().listActive()).isEmpty();
    store.allowYoloWhen(() -> true);
    ledger.stage(state, batch);
    try (final Stream<Path> records = Files.walk(creation.directory())) {
      final List<Path> selections = records
          .filter(path -> path.endsWith("selection.json")).toList();
      assertThat(selections).hasSize(4);
      boolean converted = false;
      for (final Path selection : selections) {
        final String original = Files.readString(selection);
        if (!converted && original.contains("IMPLEMENTATION")) {
          Files.writeString(selection, original.replace("IMPLEMENTATION", "MICRO_IMPLEMENTATION"));
          converted = true;
        }
      }
      assertThat(converted).isTrue();
    }
    open();
    store.allowYoloWhen(() -> true);
    final TicketCreation restarted = new InvestigationStore(checkout).creation(chat, turn);
    final CreationLedger recovered = restarted.ledger(store);
    assertThat(recovered.recover(state)).isTrue();
    final List<CreationLedger.Entry> entries = recovered.page(1);
    assertThat(entries).hasSize(4);
    for (final CreationLedger.Entry entry : entries) {
      final TicketMetadata ticket = store.metadata(entry.id());
      assertThat(ticket.type()).isEqualTo(batch.tickets().get(entry.number() - 1).work().type());
      assertThat(ticket.ready()).isEqualTo(entry.number() != 4);
      assertThat(ticket.priority()).isEqualTo(TicketPriority.HIGH);
      assertThat(ticket.color()).contains(CardColor.TEAL);
      assertThat(store.description(entry.id())).contains("Check all seasons.", "More work");
      assertThat(store.children(entry.id()).goals()).extracting(goal -> goal.text())
          .containsExactly("Spring", "Summer");
      assertThat(store.children(entry.id()).categories()).extracting(item -> item.categoryId())
          .containsExactlyInAnyOrder("Trees", "Fields");
      if (entry.number() > 1) {
        assertThat(entry.prerequisites()).containsExactly(entries.get(entry.number() - 2).id());
      }
    }
    final TicketMetadata second = store.metadata(entries.get(1).id());
    assertThat(second.suggestedDesignEngine()).isEqualTo(ENGINE);
    assertThat(second.skipDesign()).isTrue();
    assertThat(second.aiTests()).isTrue();
    assertThat(second.branchName()).endsWith("_season");
    assertThat(store.metadata(entries.get(2).id()).maintenance().orElseThrow().resource())
        .isEqualTo("trees.txt");
    assertThat(recovered.recover(restarted.read())).isFalse();
  }

  private static Draft typed(int number, TicketWork work) {
    return new Draft(number, "Work " + number, "More work", List.of("Summer", "Spring"),
        List.of("trees", "Fields"), List.of(), number == 1 ? List.of() : List.of(number - 1),
        work, List.of());
  }

  @Test
  void thousandTicketsInFortyBatchesWithNoReviewGraph() throws IOException {
    try (final FileSystem memory = Jimfs.newFileSystem(Configuration.unix())) {
      checkout = Files.createDirectory(memory.getPath("/checkout"));
      store = new MemoryTickets(CLOCK, DEFAULTS).store;
      // Later batches only reference the published root of the first batch.
      final TicketDependencies dependencies = store.dependencies();
      doAnswer(call -> {
        final List<TicketId> links = call.getArgument(0);
        assertThat(links).hasSizeLessThanOrEqualTo(1).allSatisfy(id -> {
          assertThat(store.metadata(id).title()).isEqualTo("Tree 1");
          assertThat(store.batches().pending(id)).isEmpty();
        });
        return null;
      }).when(dependencies).validateNew(anyList());
      // MemoryTickets has no category store. Check the category at the registration boundary.
      doAnswer(call -> store.register(call.getArgument(0), List.of(), call.getArgument(2),
          call.getArgument(3), call.getArgument(4), call.getArgument(5), call.getArgument(6),
          call.getArgument(7))).when(store).register(any(), eq(List.of("Trees")), anyList(),
          anyList(), anyString(), anyList(), any(), anyList());
      checkThousandTickets();
      verify(store, times(1000)).register(any(), eq(List.of("Trees")), anyList(), anyList(),
          anyString(), anyList(), any(), anyList());
    }
  }

  @Test
  void recoversAcrossThePageBoundaryWithoutRepeatingEitherBatch() throws IOException {
    final TicketCreation creation = order(26, false);
    final CreationLedger ledger = creation.ledger(store);
    final CreationStateDbo initial = creation.read();
    ledger.stage(initial, trees(1, false));
    ledger.publish(initial);
    final List<CreationLedger.Entry> first = ledger.page(1);
    assertThat(first).hasSize(25);

    open();
    final TicketCreation resumed = new InvestigationStore(checkout).creation(chat, turn);
    final CreationStateDbo next = resumed.read();
    assertThat(next.registered()).isEqualTo(25);
    assertThat(next.status()).isEqualTo(Status.RUNNING);
    assertThat(next.remaining()).isEqualTo("Continue");
    final CreationLedger second = resumed.ledger(store);
    assertThat(second.page(1)).isEqualTo(first);
    second.stage(next, new CreationBatch(List.of(draft(26, 1, 25)), "", true));

    open();
    final TicketCreation restarted = new InvestigationStore(checkout).creation(chat, turn);
    final TicketGitRepoStorage lost = spy(store);
    doAnswer(call -> {
      call.callRealMethod();
      throw new TicketStorageException("Lost registration acknowledgement");
    }).when(lost).register(any(), anyList(), anyList(), anyList(), anyString(), anyList(),
        any(), anyList());
    assertThatThrownBy(() -> restarted.ledger(lost).recover(restarted.read()))
        .isInstanceOf(TicketStorageException.class).hasMessage("Lost registration acknowledgement");
    assertThat(restarted.receipts()).hasSize(25);
    assertThat(store.tickets().listActive()).hasSize(26);
    final TicketId allocated = store.tickets().listActive().stream()
        .filter(ticket -> ticket.title().equals("Tree 26")).findFirst().orElseThrow().id();
    assertThat(store.batches().pending(allocated)).isPresent();

    open();
    final TicketCreation retry = new InvestigationStore(checkout).creation(chat, turn);
    final CreationLedger recovery = retry.ledger(store);
    assertThat(recovery.recover(retry.read())).isTrue();
    final CreationStateDbo complete = retry.read();
    assertThat(complete.status()).isEqualTo(Status.COMPLETE);
    assertThat(complete.registered()).isEqualTo(26);
    assertThat(recovery.recover(complete)).isFalse();
    assertThatThrownBy(() -> recovery.stage(next, batch(draft(26))))
        .isInstanceOf(InvestigationConflict.class);

    open();
    final TicketCreation saved = new InvestigationStore(checkout).creation(chat, turn);
    final CreationLedger checked = saved.ledger(store);
    assertThat(checked.recover(saved.read())).isFalse();
    assertThat(saved.receipts()).hasSize(26);
    assertThat(store.tickets().listActive()).hasSize(26);
    assertThat(checked.page(1)).isEqualTo(first);
    assertThat(checked.page(26)).singleElement().satisfies(entry -> {
      assertThat(entry.number()).isEqualTo(26);
      assertThat(entry.id()).isEqualTo(allocated);
      assertThat(store.batches().pending(allocated)).isEmpty();
      assertThat(store.children(allocated).categories()).extracting(item -> item.categoryId())
          .containsExactly("Trees");
      assertThat(entry.prerequisites()).containsExactlyInAnyOrder(first.getFirst().id(),
          first.getLast().id());
    });
  }

  @Test
  void reusesCompletedReviewAndHoldsAnInterruptedBatchForRetry() throws IOException {
    final TicketCreation creation = order(3, false);
    final CreationLedger ledger = creation.ledger(store);
    final CreationStateDbo state = creation.read();
    ledger.stage(state, batch(draft(1), draft(2, 1)), true);
    assertThatThrownBy(() -> ledger.publish(state)).isInstanceOf(InvestigationConflict.class);
    assertThat(store.tickets().listActive()).isEmpty();
    ledger.revise(state, ledger.stagedSelections().stream().map(item ->
        item.toBuilder().title("Edited " + item.number()).goals(List.of("Winter", "Summer"))
            .ready(true).build()).toList());
    open();
    final TicketCreation restarted = new InvestigationStore(checkout).creation(chat, turn);
    final CreationLedger recovered = restarted.ledger(store);
    assertThat(recovered.recover(state)).isTrue();
    assertThat(restarted.read().editWarning()).isFalse();
    assertThat(recovered.page(1)).extracting(CreationLedger.Entry::title)
        .containsExactly("Edited 1", "Edited 2");
    assertThat(recovered.recover(restarted.read())).isFalse();
    assertThat(store.children(recovered.page(1).getFirst().id()).goals())
        .extracting(goal -> goal.text()).containsExactly("Winter", "Summer");
    assertThat(store.tickets().listActive()).noneMatch(TicketMetadata::ready);
    final CreationStateDbo next = restarted.read();
    recovered.stage(next, batch(draft(3, 2)), true);
    final List<InvestigationPromotion.Selection> originals = recovered.stagedSelections();
    final CreationLedger interrupted = restarted.ledger(store);
    assertThat(interrupted.recover(next)).isFalse();
    assertThat(interrupted.reviewPending()).isTrue();
    assertThat(interrupted.stagedSelections()).isEqualTo(originals);
    assertThat(restarted.read()).isEqualTo(next);
    assertThat(store.tickets().listActive()).hasSize(2);
    interrupted.revise(next, List.of(originals.getFirst().toBuilder().title("Third").build()));
    assertThatThrownBy(() -> recovered.revise(next, originals))
        .isInstanceOf(InvestigationConflict.class);
    assertThatThrownBy(() -> recovered.publish(next)).isInstanceOf(InvestigationConflict.class);
    interrupted.publish(next);
    assertThatThrownBy(() -> recovered.revise(next, originals))
        .isInstanceOf(InvestigationConflict.class);
    assertThat(interrupted.page(3).getFirst().title()).isEqualTo("Third");
    assertThat(restarted.ledger(store).recover(restarted.read())).isFalse();
    assertThat(store.tickets().listActive()).hasSize(3);
  }

  @Test
  void recoveryRejectsAnUnreviewedBatchWithAnExistingAllocation() throws IOException {
    final TicketCreation creation = order(1, false);
    final CreationStateDbo state = creation.read();
    creation.ledger(store).stage(state, batch(draft(1)), true);
    final PromotionAttempt pending = creation.store.attempts.pending(creation.turn.message())
        .orElseThrow();
    final TicketDraft original = new TicketDraft("Registered", "User text", TicketPriority.MEDIUM,
        false, ENGINE, CODER);
    final UUID proposal = pending.items().getFirst().receipt().id();
    final TicketDbo ticket = store.register(original, List.of(), List.of(), List.of(), "Reviewer",
        List.of(), Optional.of(new Origin(chat.header().id(), proposal, Optional.of(pending.id()),
            Optional.of(turn))));
    open();
    final CreationLedger recovered = new InvestigationStore(checkout).creation(chat, turn)
        .ledger(store);
    assertThatThrownBy(() -> recovered.recover(state)).isInstanceOf(InvestigationConflict.class)
        .hasMessageContaining("existing ticket");
    assertThat(store.tickets().find(ticket.id())).contains(ticket);
    assertThat(creation.read()).isEqualTo(state);
  }

  @Test
  void invalidEdgesOrTooManyTicketsCannotStage() throws IOException {
    final TicketCreation creation = order(2, true);
    final CreationLedger ledger = creation.ledger(store);
    final CreationStateDbo state = creation.read();
    for (final CreationBatch invalid : List.of(batch(draft(1, 2), draft(2, 1)),
        batch(draft(1, 1)), batch(draft(1, 0)), batch(draft(2)), batch(draft(1, 99)),
        batch(draft(1), draft(2, 1, 1)), batch(draft(1), draft(2), draft(3)))) {
      assertThatThrownBy(() -> ledger.stage(state, invalid))
          .isInstanceOf(IllegalArgumentException.class);
    }
    assertThat(store.tickets().listActive()).isEmpty();
    ledger.stage(state, batch(draft(1)));
    ledger.publish(state);
    assertThatThrownBy(() -> ledger.stage(state, batch(draft(1))))
        .isInstanceOf(InvestigationConflict.class);
    assertThatThrownBy(() -> ledger.stage(creation.read(), batch(draft(2), draft(3))))
        .hasMessageContaining("Maximum tickets");
  }

  @Test
  void recoversAllocationBeforeReceiptThenPreservesEditedTicketAcrossBatches() throws IOException {
    final TicketCreation creation = order(2, true);
    final CreationLedger ledger = creation.ledger(store);
    final CreationStateDbo initial = creation.read();
    ledger.stage(initial, batch(draft(1)));
    final TurnDbo message = chat.latest().orElseThrow().message();
    final PromotionAttempt pending = creation.store.attempts.pending(message).orElseThrow();
    final PromotionDbo first = pending.items().getFirst().receipt();
    final TicketDraft draft = TicketDraft.builder().title("Tree 1").text("Model tree 1")
        .priority(TicketPriority.MEDIUM).branchSuffix("").ready(false).skipDesign(true)
        .aiTests(false).designEngine(ENGINE).implementationEngine(CODER).build();
    final TicketDbo allocated = store.register(draft, List.of(), List.of(), List.of(),
        "Reviewer", List.of(), Optional.of(new Origin(chat.header().id(), first.id(),
            Optional.of(pending.id()), Optional.of(turn))));
    assertThat(allocated.id()).isNotEqualTo(first.ticketId());
    assertThat(store.batches().pending(allocated.id())).isPresent();
    open();
    final TicketCreation restarted = new InvestigationStore(checkout).creation(chat, turn);
    final CreationLedger recovered = restarted.ledger(store);
    assertThat(recovered.recover(restarted.read())).isTrue();
    final TicketDbo ready = store.tickets().find(allocated.id()).orElseThrow();
    assertThat(ready.ready()).isTrue();
    store.tickets().saveTicket(ready.toBuilder().ready(false).title("Revised").build());
    recovered.stage(restarted.read(), batch(draft(2, 1)));
    open();
    final TicketCreation next = new InvestigationStore(checkout).creation(chat, turn);
    final CreationLedger second = next.ledger(store);
    assertThat(second.recover(next.read())).isTrue();
    assertThat(second.recover(next.read())).isFalse();
    assertThat(next.read().status()).isEqualTo(Status.LIMIT);
    assertThat(next.read().error()).contains("Start a new order");
    assertThat(store.tickets().listActive()).hasSize(2);
    assertThat(store.metadata(allocated.id()).title()).isEqualTo("Revised");
    assertThat(store.metadata(allocated.id()).ready()).isFalse();
    final TicketId dependent = second.page(2).getFirst().id();
    assertThat(store.dependencies().list(dependent)).containsExactly(allocated.id());
    final TicketDbo ticket = store.tickets().find(dependent).orElseThrow();
    assertThat(ticket.ready()).isTrue();
    assertThat(ticket.skipDesign()).isTrue();
    assertThat(ticket.aiTests()).isFalse();
    assertThat(ticket.suggestedImplementationEngine()).isEqualTo(CODER);
    assertThat(store.origins().list(dependent).getFirst().creation()).contains(turn);
  }
}
