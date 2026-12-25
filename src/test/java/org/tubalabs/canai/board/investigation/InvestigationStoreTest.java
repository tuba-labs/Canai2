package org.tubalabs.canai.board.investigation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.tubalabs.canai.board.investigation.ExchangeDbo.Status;
import org.tubalabs.canai.board.investigation.InvestigationStore.Card;
import org.tubalabs.canai.board.investigation.TurnDbo.Kind;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.attachments.TicketAttachmentUpload;
import org.tubalabs.canai.integration.ai.HarnessResult;
import org.tubalabs.canai.integration.ai.prompts.contract.PromptEngineChoice;
import org.tubalabs.canai.integration.ai.prompts.contract.PromptReply.Proposal;
import org.tubalabs.canai.integration.ai.prompts.contract.PromptReply.Proposals;

class InvestigationStoreTest {
  private final AtomicInteger lifetime = new AtomicInteger(3600);
  private InvestigationStore store;
  private InvestigationFiles files;

  @BeforeEach
  void setup(@TempDir Path checkout) throws IOException {
    store = new InvestigationStore(checkout, false, lifetime::get);
    files = new InvestigationFiles(checkout);
  }

  @Test
  void readsAllSavedDraftsAndOriginalMessagesAfterUpgrade(@TempDir Path root) throws IOException {
    final InvestigationStore original = new InvestigationStore(root);
    final UUID id = original.create("Review").id();
    final TurnDbo message = original.begin(original.read(id), Kind.CHAT, "Export", List.of(),
        Optional.empty());
    final Conversation.Turn turn = original.read(id).latest().orElseThrow();
    final PromptEngineChoice engine = new PromptEngineChoice("fixture", null, null);
    final Proposal draft = new Proposal("Style", "Keep text", engine, engine,
        List.of(), List.of("Check rows"), List.of(), List.of());
    final Proposal second = draft.toBuilder().title("Next").build();
    original.exchanges().suggestions(turn, Optional.of(new Proposals(List.of(draft, second))),
        Optional.empty(), Optional.empty());
    final InvestigationFiles disk = new InvestigationFiles(root);
    final Path path = disk.attempt(message, turn.attempt());
    final Path saved = path.resolve("drafts/1.yml");
    final String old = disk.text(saved).replace("IMPLEMENTATION", "MICRO_IMPLEMENTATION");
    assertThat(old).contains("MICRO_IMPLEMENTATION");
    disk.writeText(saved, old);
    disk.writeText(path.resolve("response.txt"), "{\"answer\":\"MICRO_IMPLEMENTATION\"}");
    original.exchanges().finish(message, Status.COMPLETED, Optional.empty(), Optional.empty());
    final Conversation.Turn reopened = new InvestigationStore(root).read(id).latest().orElseThrow();
    assertThat(reopened.proposals()).containsExactly(draft, second);
    assertThat(reopened.answer()).isEqualTo("MICRO_IMPLEMENTATION");
    assertThat(disk.text(saved)).isEqualTo(old);
  }

  @Test
  void reopeningInterruptedReviewExposesOnlyTheOriginalAndRefusesLateResults(
      @TempDir Path root) throws IOException {
    final InvestigationStore first = new InvestigationStore(root);
    final UUID id = first.create("Review").id();
    final TurnDbo message = first.begin(first.read(id), Kind.CHAT, "Export", List.of(),
        Optional.empty());
    final Conversation.Turn turn = first.read(id).latest().orElseThrow();
    final PromptEngineChoice engine = new PromptEngineChoice("fixture", null, null);
    final Proposal draft = new Proposal("Original", "Export the rows", engine, engine,
        List.of(), List.of("Check rows"), List.of(), List.of());
    final Proposals original = new Proposals(List.of(draft));
    final UUID thread = UUID.randomUUID();
    first.exchanges().record(message, new HarnessResult("{\"answer\":\"Ready\"}",
        Optional.empty(), Optional.empty(), Optional.of(thread)));
    first.exchanges().suggestions(turn, Optional.of(original), Optional.empty(), Optional.empty());
    first.exchanges().beginReview(turn, thread);
    final InvestigationStore reopened = new InvestigationStore(root);
    assertThat(reopened.read(id).latest().orElseThrow().proposals()).isEmpty();
    reopened.exchanges().finish(message, Status.FAILED, Optional.empty(), Optional.of("Stopped"));
    final Proposals late = new Proposals(List.of(draft.toBuilder().title("Late").build()));
    assertThatThrownBy(() -> first.exchanges().reviewed(turn, late))
        .isInstanceOf(InvestigationConflict.class);
    final Conversation.Turn result = reopened.read(id).latest().orElseThrow();
    assertThat(result.proposals()).containsExactly(draft);
    assertThat(result.attempt().thread()).contains(thread);
    assertThat(result.attempt().error()).contains(InvestigationExchanges.REVIEW_WARNING);
  }

  @Test
  void recoveryDiscardsAnInterruptedAnswerCopyWithoutRemovingUploads() throws IOException {
    final UUID id = store.create("Interrupted export").id();
    final TicketAttachmentUpload upload = new TicketAttachmentUpload("user.txt", "text/plain",
        InputStream::nullInputStream);
    final TurnDbo turn = store.begin(store.read(id), Kind.CHAT, "Attach", List.of(upload),
        Optional.empty());
    final Path pending = files.attempt(turn, store.exchanges().latest(turn)).resolve("attachments");
    files.writeText(pending.resolve(UUID.randomUUID().toString()).resolve("content"), "partial");
    final InvestigationStore reopened = new InvestigationStore(files.root.getParent().getParent());
    assertThat(reopened.read(id).files()).extracting(InvestigationFileDbo::id)
        .containsExactly(upload.id());
    reopened.exchanges().finish(turn, Status.FAILED, Optional.empty(), Optional.of("Interrupted"));
    assertThat(pending).doesNotExist();
    assertThat(reopened.read(id).files()).extracting(InvestigationFileDbo::id)
        .containsExactly(upload.id());
  }

  @Test
  void reopensInlineTextAndBinaryDownloadsUsingTheirOriginalIdsAndOrder() throws IOException {
    final UUID id = store.create("Old downloads").id();
    final TurnDbo turn = store.begin(store.read(id), Kind.CHAT, "Attach", List.of(),
        Optional.empty());
    final Path saved = files.attempt(turn, store.exchanges().latest(turn));
    final byte[] text = "café\r\n".getBytes(StandardCharsets.UTF_8);
    final byte[] binary = {0, -1};
    final TicketAttachmentUpload notes = new TicketAttachmentUpload("notes.txt", "text/plain",
        () -> new ByteArrayInputStream(text));
    final TicketAttachmentUpload data = new TicketAttachmentUpload("data.bin",
        "application/octet-stream", () -> new ByteArrayInputStream(binary));
    final TicketAttachmentUpload extra = new TicketAttachmentUpload("orphan.bin",
        "application/octet-stream", InputStream::nullInputStream);
    new InvestigationAttachments(files).stage(saved, turn.id(), List.of(data, notes, extra));
    final String legacy = """
        {"answer":"Attached","files":[{"name":"notes.txt","text":"café\\r\\n"},
        {"name":"data.bin","base64":"AP8="}]}
        """;
    files.writeText(saved.resolve("response.txt"), legacy);
    store.exchanges().finish(turn, Status.COMPLETED, Optional.of(UUID.randomUUID()),
        Optional.empty());
    final InvestigationStore reopened = new InvestigationStore(files.root.getParent().getParent());
    final Conversation chat = reopened.read(id);
    assertThat(chat.files()).extracting(InvestigationFileDbo::id)
        .containsExactly(notes.id(), data.id());
    try (final InputStream first = reopened.open(id, chat.file(notes.id()));
        final InputStream second = reopened.open(id, chat.file(data.id()))) {
      assertThat(first.readAllBytes()).isEqualTo(text);
      assertThat(second.readAllBytes()).isEqualTo(binary);
    }
    assertThat(files.text(saved.resolve("response.txt"))).isEqualTo(legacy);
  }

  @Test
  void keepsHistoricalAnswersDecisionsAndBreakdownsReadable() throws IOException {
    final UUID id = store.create("Saved investigation").id();
    final TurnDbo answer = store.begin(store.read(id), Kind.CHAT, "Priority", List.of(),
        Optional.empty());
    final Path path = files.attempt(answer, store.exchanges().latest(answer));
    files.writeText(path.resolve("response.txt"), """
        {"answer":"Start here.","saveRequest":{"kind":"PRODUCT","category":"Board",
        "summary":"Priorities","content":"Check blocked tickets first."}}
        """);
    store.exchanges().finish(answer, Status.COMPLETED, Optional.of(UUID.randomUUID()),
        Optional.empty());
    assertThat(store.read(id).latest().orElseThrow().saveRequest().orElseThrow().summary())
        .isEqualTo("Priorities");
    files.writeText(path.resolve("knowledge.yml"), "decision: REJECT\n");
    final TurnDbo breakdown = turn(store.read(id).header(), 2, Kind.BREAKDOWN, Status.COMPLETED, 3);
    files.writeText(files.turn(breakdown).resolve("message.md"), "Tickets");
    files.writeText(files.attempt(breakdown, store.exchanges().latest(breakdown))
        .resolve("response.txt"), """
        {"tickets":[{"title":"Search","text":"Apply","categories":[],"attachmentIds":[],
          "designEngine":{"harness":"fixture"},"implementationEngine":{"harness":"fixture"},
          "proposedTestableGoals":["Search by ID"],"dependsOn":[]}]}
        """);
    final Conversation history = store.read(id);
    assertThat(history.turns().getFirst().saveRequest()).isEmpty();
    assertThat(history.turns().getFirst().answer()).isEqualTo("Start here.");
    assertThat(history.latest().orElseThrow().proposals()).singleElement().satisfies(draft ->
        assertThat(draft.title()).isEqualTo("Search"));
    assertThat(store.list().getFirst().pendingSuggestions()).isOne();
    store.rejectSuggestion(history, breakdown.id(), 1);
    assertThat(store.list().getFirst().pendingSuggestions()).isZero();
    assertThat(store.list().getFirst().revision()).isEqualTo(store.read(id).revision());
    final Conversation rejected = store.read(id);
    assertThat(rejected.suggestions(breakdown.id()).rejected()).containsExactly(1);
    store.undoRejection(rejected, breakdown.id(), 1);
    assertThat(store.list().getFirst().pendingSuggestions()).isOne();
    final Conversation restored = store.read(id);
    assertThat(store.list().getFirst().revision()).isEqualTo(restored.revision());
    assertThat(restored.suggestions(breakdown.id()).proposal(1).title()).isEqualTo("Search");
    assertThatThrownBy(() -> store.undoRejection(restored, breakdown.id(), 1))
        .isInstanceOf(InvestigationConflict.class);
  }

  @Test
  void legacyRecordsStayReadOnlyEvenWhenYoloIsAvailable() throws IOException {
    final InvestigationDbo existing = investigation("Legacy", 1);
    final Path file = files.home(existing.id()).resolve("investigation.yml");
    files.writeText(file, files.text(file).replace("yolo: false\n", ""));
    assertThat(files.text(file)).doesNotContain("yolo");
    final Conversation chat = store.read(existing.id());
    assertThat(chat.header().yolo()).isFalse();
    assertThatThrownBy(() -> store.begin(chat, Kind.EXECUTE, "Run", List.of(), Optional.empty()))
        .isInstanceOf(InvestigationConflict.class);
    assertThatThrownBy(() -> store.save(existing.toBuilder().yolo(true).build()))
        .isInstanceOf(InvestigationConflict.class);
    assertThat(store.read(existing.id()).header()).isEqualTo(existing);
  }

  @Test
  void expiresUnchangedInvestigationSummaries() throws IOException {
    final InvestigationDbo item = investigation("Original", 1);
    store.list(Instant.EPOCH);
    final InvestigationDbo changed = item.toBuilder().title("External edit").build();
    files.save(files.home(item.id()).resolve("investigation.yml"), changed);
    assertThat(store.list(Instant.ofEpochSecond(9)).getFirst().item()).isEqualTo(item);
    lifetime.set(10);
    assertThat(store.list(Instant.ofEpochSecond(10)).getFirst().item()).isEqualTo(changed);
    files.save(files.home(item.id()).resolve("investigation.yml"), item);
    store.clearSummaries();
    assertThat(store.list(Instant.ofEpochSecond(11)).getFirst().item()).isEqualTo(item);
  }

  @Test
  void ordersByLatestActionButCountsOnlyCompletedChatAnswers() throws IOException {
    final InvestigationDbo first = investigation("First", 1);
    final InvestigationDbo second = investigation("Second", 2);
    final TurnDbo answer = turn(first, 1, Kind.CHAT, Status.COMPLETED, 3);
    turn(second, 1, Kind.CHAT, Status.COMPLETED, 4);
    turn(first, 2, Kind.BREAKDOWN, Status.COMPLETED, 5);
    turn(first, 3, Kind.CHAT, Status.FAILED, 6);
    turn(first, 4, Kind.CHAT, Status.STOPPED, 7);
    final InvestigationDbo renamed = first.toBuilder().title("Renamed")
        .modified(Instant.ofEpochSecond(8)).build();
    store.save(renamed);
    final TurnDbo pending = turn(renamed, 5, Kind.CHAT, Status.RUNNING, 9);

    final List<Card> cards = store.list();
    assertThat(cards).extracting(Card::item).containsExactly(renamed, second);
    assertThat(cards.getFirst().activity()).isEqualTo(Instant.ofEpochSecond(9));
    assertThat(cards.getFirst().answers()).containsExactly(answer.id());
    assertThat(cards.getFirst().usage().attempts()).hasSize(4);

    store.save(second.toBuilder().modified(Instant.ofEpochSecond(10)).build());
    assertThat(store.list().getFirst().item().id()).isEqualTo(second.id());
    store.exchanges().finish(pending, Status.COMPLETED, Optional.empty(), Optional.empty());
    assertThat(store.list().getFirst().item()).isEqualTo(renamed);
  }

  @Test
  void listingKeepsAnInterviewThroughCompactionUntilExplicitlyEnded() throws IOException {
    final InvestigationDbo item = investigation("Report", 1);
    turn(item, 1, Kind.CHAT, Status.COMPLETED, 2);
    final TurnDbo request = turn(item, 2, Kind.CHAT, Status.COMPLETED, 3,
        Optional.of(InterviewStep.SINGLE));
    turn(item, 3, Kind.COMPACT, Status.COMPLETED, 4);
    assertThat(store.list().getFirst().ongoingInterview()).isTrue();
    assertThat(store.list().getFirst().interviewUsage().orElseThrow().attempts()).hasSize(1);
    assertThat(store.list().getFirst().usage().attempts()).hasSize(3);

    store.save(item.toBuilder().endedInterview(Optional.of(request.id())).build());
    assertThat(store.list().getFirst().ongoingInterview()).isFalse();
  }

  @Test
  void excludesLocalPlanRejectionFromUsage() throws IOException {
    final InvestigationDbo item = investigation("Plan", 1);
    turn(item, 1, Kind.PLAN, Status.COMPLETED, 2);
    turn(item, 2, Kind.REJECT, Status.COMPLETED, 3);
    assertThat(store.list().getFirst().usage().attempts()).hasSize(1);
  }

  @Test
  void compactionCannotReviveAStoppedInterviewOrEndAnActiveOne() throws IOException {
    final InvestigationDbo stopped = investigation("Stopped", 1);
    final TurnDbo request = turn(stopped, 1, Kind.CHAT, Status.STOPPED, 2,
        Optional.of(InterviewStep.BREAKDOWN));
    files.writeText(files.turn(request).resolve("message.md"), "Report");
    final TurnDbo compact = turn(stopped, 2, Kind.COMPACT, Status.COMPLETED, 3);
    files.writeText(files.turn(compact).resolve("message.md"), "");
    assertThat(store.read(stopped.id()).interview()).isEmpty();
    assertThat(store.list().getFirst().ongoingInterview()).isFalse();

    final InvestigationDbo active = investigation("Active", 4);
    turn(active, 1, Kind.CHAT, Status.COMPLETED, 5, Optional.of(InterviewStep.SINGLE));
    turn(active, 2, Kind.COMPACT, Status.STOPPED, 6);
    assertThat(store.list().getFirst().ongoingInterview()).isTrue();
  }

  @Test
  void includesUnansweredAndLegacyEmptyInvestigationsInActivityOrder() throws IOException {
    final InvestigationDbo answered = investigation("Answered", 1);
    turn(answered, 1, Kind.CHAT, Status.COMPLETED, 2);
    final InvestigationDbo waiting = investigation("Waiting", 3);
    final InvestigationDbo empty = investigation("Empty", 4);
    turn(waiting, 1, Kind.CHAT, Status.RUNNING, 5);

    assertThat(store.list()).extracting(Card::item).containsExactly(waiting, empty, answered);
  }

  @Test
  void usesPublishedTicketTimeWhenAvailable() throws IOException {
    final InvestigationDbo first = investigation("Planning", 1);
    final TurnDbo proposals = turn(first, 1, Kind.BREAKDOWN, Status.COMPLETED, 2);
    final PromotionDbo receipt = new PromotionDbo(proposals.id(), UUID.randomUUID(), 1,
        new TicketId("CA-261220-ABC234"), true);
    store.receipts.save(proposals, receipt);
    assertThat(store.list().getFirst().activity()).isEqualTo(Instant.ofEpochSecond(2));
    store.receipts.save(proposals, receipt.toBuilder()
        .publishedAt(Optional.of(Instant.ofEpochSecond(5))).build());
    store.invalidate(first.id());
    assertThat(store.list().getFirst().activity()).isEqualTo(Instant.ofEpochSecond(5));
  }

  @Test
  void failedUploadLeavesNoInvestigationAndCanBeRetriedWithJustAFile() throws IOException {
    final InvestigationDbo draft = InvestigationDbo.draft(UUID.randomUUID());
    final TicketAttachmentUpload broken = new TicketAttachmentUpload("notes", "text/plain",
        () -> {
          throw new IOException("Upload interrupted");
        });
    assertThatThrownBy(() -> store.start(draft, "", List.of(broken), Optional.empty()))
        .isInstanceOf(IOException.class).hasMessage("Upload interrupted");
    assertThat(files.home(draft.id())).doesNotExist();
    assertThat(store.list()).isEmpty();
    final TicketAttachmentUpload upload = new TicketAttachmentUpload("notes", "text/plain",
        InputStream::nullInputStream);
    store.start(draft, "", List.of(upload), Optional.empty());
    assertThat(store.read(draft.id()).file(upload.id()).name()).isEqualTo("notes");
    assertThat(store.list().getFirst().turns()).isOne();
  }

  @Test
  void keepsArchiveOrderedByActivity() throws IOException {
    final InvestigationDbo answered = investigation("Answered", 1);
    turn(answered, 1, Kind.CHAT, Status.COMPLETED, 2);
    store.save(answered.toBuilder().archived(true).modified(Instant.ofEpochSecond(3)).build());
    final InvestigationDbo empty = investigation("Empty", 4);
    store.save(empty.toBuilder().archived(true).build());

    assertThat(store.list()).extracting(Card::activity)
        .containsExactly(Instant.ofEpochSecond(4), Instant.ofEpochSecond(3));
  }

  private InvestigationDbo investigation(String title, long created) throws IOException {
    final Instant time = Instant.ofEpochSecond(created);
    final InvestigationDbo item = new InvestigationDbo(UUID.randomUUID(), title, false, time, time);
    store.save(item);
    return item;
  }

  private TurnDbo turn(InvestigationDbo item, int sequence, Kind kind, Status status, long second)
      throws IOException {
    return turn(item, sequence, kind, status, second, Optional.empty());
  }

  private TurnDbo turn(InvestigationDbo item, int sequence, Kind kind, Status status, long second,
      Optional<InterviewStep> interview) throws IOException {
    final Instant time = Instant.ofEpochSecond(second);
    final TurnDbo turn = new TurnDbo(item.id(), UUID.randomUUID(), sequence, kind, time,
        Optional.empty(), interview);
    files.save(files.turn(turn).resolve("metadata.yml"), turn);
    final ExchangeDbo exchange = ExchangeDbo.begin(turn.id(), 1).toBuilder()
        .started(time).status(status)
        .completed(status == Status.RUNNING ? Optional.empty() : Optional.of(time)).build();
    files.save(files.attempt(turn, exchange).resolve("metadata.yml"), exchange);
    return turn;
  }
}
