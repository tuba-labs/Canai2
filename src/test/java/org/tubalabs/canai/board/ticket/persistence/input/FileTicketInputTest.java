package org.tubalabs.canai.board.ticket.persistence.input;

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
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInfo;
import org.tubalabs.canai.board.ticket.TicketDbo;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketOptimisticLockingException;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
import org.tubalabs.canai.board.ticket.input.InputQuestion;
import org.tubalabs.canai.board.ticket.input.InterviewResults;
import org.tubalabs.canai.board.ticket.input.TicketInputDbo;
import org.tubalabs.canai.board.ticket.input.TicketInputDbo.State;
import org.tubalabs.canai.board.ticket.input.TicketInputQuestionDbo;
import org.tubalabs.canai.board.ticket.input.TicketInputService;
import org.tubalabs.canai.board.ticket.persistence.TicketDataException;
import org.tubalabs.canai.board.ticket.persistence.TicketRepositoryFixture;

class FileTicketInputTest extends TicketRepositoryFixture {
  private static final List<InputQuestion> TYPED = List.of(
      new InputQuestion("How many?", InputQuestion.Type.INTEGER, List.of("5", "10")),
      new InputQuestion("Which?", InputQuestion.Type.CHOICE, List.of("A & B", "C")));
  private FileSystem files;
  private TicketDbo running;
  private TicketId ticket;

  @BeforeEach
  void startDesign(TestInfo test) throws IOException {
    if (test.getTags().contains("validation")) {
      files = Jimfs.newFileSystem(Configuration.unix());
      checkout = Files.createDirectory(files.getPath("/board"));
      open();
    }
    running = store.tickets().saveTicket(create().toBuilder().status(TicketStatus.RUNNING)
        .ticketSubState(Optional.of(TicketStatus.RUNNING.substate().DESIGNING)).build());
    ticket = running.id();
  }

  @AfterEach
  void closeBoard() throws IOException {
    if (files != null) {
      files.close();
    }
  }

  @Test
  void countsOnlyTheFinalEditAtResumeAcrossReopenAndArchive() throws IOException {
    final InputQuestion question = new InputQuestion("Title?", InputQuestion.Type.TEXT,
        List.of("Export"), "Export\nreport");
    final TicketInputDbo round = store.input().requestQuestions(ticket, running.version(),
        List.of(question), Optional.empty(), Optional.empty(), Optional.empty());
    final UUID id = store.inputQuestions().list(ticket, round.id()).getFirst().id();
    for (final String text : List.of("Export", "Export\nreport", "Export report")) {
      final TicketInputDbo current = store.input().current(ticket).orElseThrow();
      final TicketInputDbo saved = store.input().saveAnswer(ticket, current.ticketVersion(),
          round.id(), new TicketInputService.Answer(id, text, "Tester", List.of()));
      assertThat(saved.results()).isEmpty();
      open();
      assertThat(store.inputQuestions().find(ticket, round.id(), id).orElseThrow().definition())
          .isEqualTo(question);
    }
    final long version = store.input().current(ticket).orElseThrow().ticketVersion();
    final TicketInputDbo resumed = store.input().resume(ticket, version, round.id());
    assertThat(resumed.results()).contains(new InterviewResults(0, 1, 0, 0));
    assertThatThrownBy(() -> store.input().resume(ticket, version, round.id()))
        .isInstanceOf(TicketOptimisticLockingException.class);
    store.tickets().saveTicket(store.tickets().find(ticket).orElseThrow().toBuilder()
        .status(TicketStatus.DONE).ticketSubState(Optional.empty()).build());
    open();
    assertThat(store.input().history(ticket)).containsExactly(resumed);
  }

  private TicketInputDbo typedRound() throws IOException {
    final TicketInputDbo round = store.input().requestQuestions(ticket, running.version(),
        TYPED, Optional.empty(), Optional.empty(), Optional.empty());
    open();
    return round;
  }

  @Test
  @Tag("validation")
  void rejectsInvalidTypedAnswersWithoutPartialWrites() throws IOException {
    final TicketInputDbo round = typedRound();
    final List<TicketInputQuestionDbo> items = store.inputQuestions().list(ticket, round.id());
    final UUID number = items.getFirst().id();
    final UUID choice = items.getLast().id();
    assertThatThrownBy(() -> store.input().answer(ticket, round.ticketVersion(), round.id(),
        Map.of(number, "3", choice, "Unknown"))).isInstanceOf(IllegalArgumentException.class);
    assertThat(store.inputQuestions().list(ticket, round.id())).isEqualTo(items);
    assertThatThrownBy(() -> store.input().saveAnswer(ticket, round.ticketVersion(), round.id(),
        new TicketInputService.Answer(number, "3.5", "Tester", List.of())))
        .isInstanceOf(IllegalArgumentException.class);
    assertThat(store.inputQuestions().list(ticket, round.id())).isEqualTo(items);
    assertThat(store.input().current(ticket)).contains(round);
    assertThat(store.input().answer(ticket, round.ticketVersion(), round.id(),
        Map.of(number, "-3", choice, "A & B")).readyToResume()).isTrue();
  }

  @Test
  void validatesTypedAnswersBeforeResumingAndReopensTheSameOptions() throws IOException {
    final TicketInputDbo round = typedRound();
    final List<TicketInputQuestionDbo> items = store.inputQuestions().list(ticket, round.id());
    assertThat(items).extracting(TicketInputQuestionDbo::definition).isEqualTo(TYPED);
    final UUID number = items.getFirst().id();
    final UUID choice = items.getLast().id();
    assertThat(store.input().answer(ticket, round.ticketVersion(), round.id(),
        Map.of(number, "-3", choice, "A & B")).readyToResume()).isTrue();
    open();
    assertThat(store.inputQuestions().list(ticket, round.id())).extracting(
        TicketInputQuestionDbo::answer).containsExactly(Optional.of("-3"), Optional.of("A & B"));
  }

  @Test
  void reopensAndEditsOtherWithoutChangingTheOriginalChoices() throws IOException {
    final InputQuestion format = new InputQuestion("Format?", InputQuestion.Type.CHOICE,
        List.of("CSV", "JSON"));
    final TicketInputDbo round = store.input().requestQuestions(ticket, running.version(),
        List.of(format), Optional.empty(), Optional.empty(), Optional.empty());
    final UUID id = store.inputQuestions().list(ticket, round.id()).getFirst().id();
    assertThatThrownBy(() -> store.input().saveAnswer(ticket, running.version(), round.id(),
        new TicketInputService.Answer(id, "Other", " ", "Tester", List.of())))
        .isInstanceOf(IllegalArgumentException.class);
    assertThat(store.input().current(ticket)).contains(round);
    final TicketInputDbo saved = store.input().saveAnswer(ticket, running.version(), round.id(),
        new TicketInputService.Answer(id, "Other", "Tab separated", "Tester", List.of()));
    assertThat(saved.readyToResume()).isTrue();
    open();
    final TicketInputQuestionDbo item = store.inputQuestions().find(ticket, round.id(), id)
        .orElseThrow();
    assertThat(item.definition()).isEqualTo(format);
    assertThat(item.answer()).contains("Other");
    assertThat(item.comment()).contains("Tab separated");
    store.input().saveAnswer(ticket, saved.ticketVersion(), round.id(),
        new TicketInputService.Answer(id, "CSV", "Tester", List.of()));
    final TicketInputQuestionDbo edited = store.inputQuestions().find(ticket, round.id(), id)
        .orElseThrow();
    assertThat(edited.answer()).contains("CSV");
    assertThat(edited.comment()).isEmpty();
  }

  @Test
  void savesCommentsWithTypedAnswersAndClearsThemOnEdit() throws IOException {
    final TicketInputDbo round = store.input().requestQuestions(ticket, running.version(),
        List.of(new InputQuestion("Enable?", InputQuestion.Type.BOOLEAN, List.of())),
        Optional.empty(), Optional.empty(), Optional.empty());
    final UUID question = store.inputQuestions().list(ticket, round.id()).getFirst().id();
    final String comment = "Only for new users.\nKeep existing settings.";
    final Path file = active(ticket).resolve("input").resolve(round.id().toString())
        .resolve("questions").resolve(question.toString()).resolve("comment.md");
    assertThatThrownBy(() -> store.input().saveAnswer(ticket, round.ticketVersion(), round.id(),
        new TicketInputService.Answer(question, "", comment, "Tester", List.of())))
        .isInstanceOf(IllegalArgumentException.class);
    assertThat(at(file).exists()).isFalse();
    final TicketInputDbo saved = store.input().saveAnswer(ticket, round.ticketVersion(), round.id(),
        new TicketInputService.Answer(question, "Yes", comment, "Tester", List.of()));
    assertThat(saved.readyToResume()).isTrue();
    open();
    final TicketInputQuestionDbo item = store.inputQuestions().find(ticket, round.id(), question)
        .orElseThrow();
    assertThat(item.answer()).contains("Yes");
    assertThat(item.comment()).contains(comment);
    assertThat(at(file).read()).isEqualTo(comment);
    store.input().saveAnswer(ticket, saved.ticketVersion(), round.id(),
        new TicketInputService.Answer(question, "No", "  ", "Tester", List.of()));
    assertThat(at(file).exists()).isFalse();
    assertThat(store.inputQuestions().list(ticket, round.id()).getFirst().comment()).isEmpty();
  }

  @Test
  void resumesOlderQuestionsWithoutInferringARecommendation() throws IOException {
    final TicketInputDbo first = ask("I recommend CSV. Format?");
    final UUID id = store.inputQuestions().list(ticket, first.id()).getFirst().id();
    final Path file = active(ticket).resolve("input").resolve(first.id().toString())
        .resolve("questions").resolve(id.toString()).resolve("metadata.yml");
    at(file).write(at(file).read().replaceAll("(?m)^skipped:.*$", ""));
    open();
    final TicketInputDbo answered = store.input().answer(ticket, first.ticketVersion(),
        first.id(), "CSV");
    final TicketInputDbo resumed =
        store.input().resume(ticket, answered.ticketVersion(), first.id());
    assertThat(resumed.results()).contains(InterviewResults.EMPTY);
    assertThat(store.inputQuestions().find(ticket, first.id(), id).orElseThrow().answer())
        .contains("CSV");
  }

  @Test
  void readsRoundsWrittenBeforeMaintenanceWithoutRewritingThem() throws IOException {
    final TicketInputDbo first = ask("Which format?");
    final Path header = active(ticket).resolve("input").resolve(first.id().toString())
        .resolve("metadata.yml");
    final String old = at(header).read().replaceAll("(?m)^maintenanceScope:.*$", "");
    assertThat(old).doesNotContain("maintenanceScope");
    at(header).write(old);
    open();
    assertThat(store.input().current(ticket)).contains(first);
    assertThat(at(header).read()).isEqualTo(old);
  }

  @Test
  void keepsOrderedPairsAndRoundHistoryAcrossFollowupsRestartAndArchive() throws IOException {
    final String question = "Which format?\r\n\nInclude an example.\n";
    final TicketInputDbo first = ask(question, "Who receives it?");
    final List<TicketInputQuestionDbo> items = store.inputQuestions().list(ticket, first.id());
    assertThat(items).extracting(TicketInputQuestionDbo::question)
        .containsExactly(question, "Who receives it?");
    assertThat(items).extracting(TicketInputQuestionDbo::position).containsExactly(1, 2);
    assertThat(items).allMatch(item -> item.ticketId().equals(ticket)
        && item.roundId().equals(first.id()) && item.answer().isEmpty());
    final UUID format = items.getFirst().id();
    final UUID recipients = items.getLast().id();
    assertThat(format).isNotEqualTo(recipients);
    final String example = "CSV, UTF-8\r\n\nInclude headers.\n";
    final Path dir = active(ticket).resolve("input").resolve(first.id().toString());
    final Path file = dir.resolve("questions").resolve(format.toString()).resolve("question.md");
    assertThat(at(dir.resolve("metadata.yml")).read()).doesNotContain("Which format?");
    assertThat(at(file.resolveSibling("answer.md")).exists()).isFalse();
    final TicketInputDbo answered = store.input().answer(ticket, running.version(), first.id(),
        Map.of(recipients, "Finance", format, example));
    assertThat(answered.state()).isEqualTo(State.ANSWERED);
    assertThat(at(file).read()).isEqualTo(question);
    assertThat(at(file.resolveSibling("answer.md")).read()).isEqualTo(example);
    open();
    assertThat(store.input().current(ticket)).contains(answered);
    assertThat(store.metadata(ticket).ready()).isTrue();
    final TicketInputDbo resumed = store.input().resume(ticket, answered.ticketVersion(), first.id());
    assertThat(store.metadata(ticket).ready()).isFalse();
    assertThat(store.input().current(ticket)).isEmpty();
    running = store.tickets().find(ticket).orElseThrow();
    final TicketInputDbo followup = ask("Which delimiter?");
    assertThat(followup.sequence()).isEqualTo(first.sequence() + 1);
    assertThat(followup.id()).isNotEqualTo(first.id());
    assertThat(store.inputQuestions().list(ticket, followup.id()).getFirst().answer()).isEmpty();
    assertThat(store.tickets().find(ticket)).contains(running);
    store.tickets().saveTicket(running.toBuilder().status(TicketStatus.DONE)
        .ticketSubState(Optional.empty()).build());
    open();
    assertThat(store.input().history(ticket)).containsExactly(resumed, followup);
    assertThat(store.input().find(ticket, first.id())).contains(resumed);
    assertThat(store.input().find(ticket, format)).isEmpty();
    assertThat(store.inputQuestions().find(ticket, first.id(), format)).contains(
        items.getFirst().toBuilder().answer(Optional.of(example)).build());
    assertThat(store.inputQuestions().find(ticket, first.id(), recipients)).contains(
        items.getLast().toBuilder().answer(Optional.of("Finance")).build());
    assertThat(store.inputQuestions().find(ticket, followup.id(), format)).isEmpty();
  }

  @Test
  @Tag("validation")
  void rejectsPartialUnknownBlankAndStaleSubmissionsWithoutChangingAnyAnswers() {
    assertThatThrownBy(() -> ask()).isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> ask("Valid first", "  ")).isInstanceOf(IllegalArgumentException.class);
    assertThat(store.input().history(ticket)).isEmpty();
    final TicketInputDbo round = ask("First?", "Second?");
    final List<TicketInputQuestionDbo> items = store.inputQuestions().list(ticket, round.id());
    final UUID first = items.getFirst().id();
    final UUID second = items.getLast().id();
    final long version = running.version();
    assertThatThrownBy(() -> ask("Another?")).isInstanceOf(TicketOptimisticLockingException.class);
    assertThatThrownBy(() -> store.input().resume(ticket, version, round.id()))
        .isInstanceOf(TicketOptimisticLockingException.class);
    for (final Map<UUID, String> invalid : List.of(Map.of(first, "One"),
        Map.of(first, "One", UUID.randomUUID(), "Other"), Map.of(first, "One", second, " \n"))) {
      assertThatThrownBy(() -> store.input().answer(ticket, version, round.id(), invalid))
          .isInstanceOf(IllegalArgumentException.class);
    }
    assertThatThrownBy(() -> store.input().answer(ticket, version, round.id(), "Unpaired"))
        .isInstanceOf(TicketOptimisticLockingException.class);
    store.tickets().saveTicket(running.toBuilder()
        .ticketSubState(Optional.of(TicketStatus.RUNNING.substate().IMPLEMENTING)).build());
    assertThatThrownBy(() -> store.input().answer(ticket, version, round.id(),
        Map.of(first, "One", second, "Two"))).isInstanceOf(TicketOptimisticLockingException.class);
    assertThat(store.input().current(ticket)).isEmpty();
    assertThat(store.inputQuestions().list(ticket, round.id())).containsExactlyElementsOf(items);
  }

  @Test
  void racingSubmissionsPublishOneCompleteSetOfAnswers() throws Exception {
    final TicketInputDbo round = ask("First?", "Second?");
    final List<TicketInputQuestionDbo> items = store.inputQuestions().list(ticket, round.id());
    final CountDownLatch start = new CountDownLatch(2);
    try (final ExecutorService workers = Executors.newVirtualThreadPerTaskExecutor()) {
      final Future<Boolean> a = workers.submit(() -> submit(round, items, start, "A"));
      final Future<Boolean> b = workers.submit(() -> submit(round, items, start, "B"));
      assertThat(List.of(a.get(10, TimeUnit.SECONDS), b.get(10, TimeUnit.SECONDS)))
          .containsExactlyInAnyOrder(true, false);
    }
    final List<TicketInputQuestionDbo> saved = store.inputQuestions().list(ticket, round.id());
    assertThat(saved.getFirst().answer()).isPresent().isEqualTo(saved.getLast().answer());
  }

  private boolean submit(TicketInputDbo round, List<TicketInputQuestionDbo> items,
      CountDownLatch start, String value) throws InterruptedException {
    start.countDown();
    assertThat(start.await(10, TimeUnit.SECONDS)).isTrue();
    try {
      store.input().answer(ticket, running.version(), round.id(),
          Map.of(items.getFirst().id(), value, items.getLast().id(), value));
      return true;
    } catch (final TicketOptimisticLockingException e) {
      return false;
    }
  }

  @Test
  void aBrokenQuestionDoesNotHideTheTicketRoundOrAnIndependentQuestion() throws IOException {
    final TicketInputDbo round = ask("First?", "Second?");
    final List<TicketInputQuestionDbo> items = store.inputQuestions().list(ticket, round.id());
    final UUID broken = items.getLast().id();
    final Path dir = active(ticket).resolve("input").resolve(round.id().toString())
        .resolve("questions").resolve(broken.toString());
    at(dir.resolve("question.md")).remove();
    assertThat(store.input().current(ticket)).contains(round);
    assertThat(store.inputQuestions().find(ticket, round.id(), items.getFirst().id()))
        .contains(items.getFirst());
    final Map<UUID, String> answers = Map.of(items.getFirst().id(), "One", broken, "Two");
    assertThatThrownBy(() -> store.input().answer(ticket, running.version(), round.id(), answers))
        .isInstanceOf(TicketDataException.class);
    assertThat(store.problems())
        .anyMatch(problem -> problem.problemId().endsWith(broken.toString()));
    assertThat(store.tickets().find(ticket)).contains(running);
    assertThat(at(dir.resolve("answer.md")).exists()).isFalse();
  }

  @Test
  void addressesAQuestionIndependentlyOfItsRoundHeader() throws IOException {
    final TicketInputDbo round = ask("First?", "Second?");
    final TicketInputQuestionDbo first = store.inputQuestions().list(ticket, round.id()).getFirst();
    at(active(ticket).resolve("input").resolve(round.id().toString())
        .resolve("metadata.yml")).write("resumed: false\n");
    assertThat(store.inputQuestions().find(ticket, round.id(), first.id())).contains(first);
    assertThatThrownBy(() -> store.input().current(ticket)).isInstanceOf(TicketDataException.class);
    assertThat(store.problems())
        .anyMatch(problem -> problem.problemId().endsWith(round.id().toString()));
    assertThat(store.tickets().listActive()).contains(running.metadata());
  }

  private TicketInputDbo ask(String... questions) {
    return store.input().request(ticket, running.version(), List.of(questions));
  }
}
