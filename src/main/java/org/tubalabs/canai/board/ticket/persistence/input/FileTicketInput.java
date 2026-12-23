package org.tubalabs.canai.board.ticket.persistence.input;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.UnaryOperator;
import org.tubalabs.canai.board.ticket.Maintenance.Scope;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketMetadata;
import org.tubalabs.canai.board.ticket.TicketOptimisticLockingException;
import org.tubalabs.canai.board.ticket.TicketWorkflowChange;
import org.tubalabs.canai.board.ticket.attachments.TicketAttachmentTarget;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
import org.tubalabs.canai.board.ticket.input.InputQuestion;
import org.tubalabs.canai.board.ticket.input.InterviewResults;
import org.tubalabs.canai.board.ticket.input.TicketInputDbo;
import org.tubalabs.canai.board.ticket.input.TicketInputDbo.State;
import org.tubalabs.canai.board.ticket.input.TicketInputQuestionDbo;
import org.tubalabs.canai.board.ticket.input.TicketInputQuestionService;
import org.tubalabs.canai.board.ticket.input.TicketInputService;
import org.tubalabs.canai.board.ticket.persistence.attachments.FileAttachments;
import org.tubalabs.canai.board.ticket.persistence.input.InputRoundFiles.Stored;
import org.tubalabs.canai.board.ticket.persistence.prompts.TicketExchangeOrigins;
import org.tubalabs.canai.board.ticket.persistence.records.ChildRecords;
import org.tubalabs.canai.board.ticket.persistence.records.TicketDocument;
import org.tubalabs.canai.board.ticket.persistence.records.TicketRecordStore;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptService;

public final class FileTicketInput implements TicketInputService {
  private final TicketRecordStore board;
  private final InputRoundFiles rounds;
  private final FileInputQuestions questions;
  private final InputRoundWrites writes;
  private final FileAttachments attachments;
  private final TicketExchangeOrigins origins;

  public FileTicketInput(TicketRecordStore board, TicketDocument<TicketInputDbo> roundDocument,
      ChildRecords<TicketInputQuestionDbo> questionRecords, FileAttachments attachments,
      TicketPromptService prompts) {
    this.board = board;
    this.attachments = attachments;
    origins = new TicketExchangeOrigins(prompts);
    rounds = new InputRoundFiles(board, roundDocument, questionRecords.document().folder());
    questions = new FileInputQuestions(board, rounds, questionRecords);
    writes = new InputRoundWrites(board, rounds, questionRecords);
  }

  public TicketInputQuestionService questions() {
    return questions;
  }

  @Override
  public Optional<TicketInputDbo> current(TicketId ticket) {
    return board.readAt(ticket, path -> {
      final TicketMetadata metadata = board.metadata(path);
      return metadata.status() == TicketStatus.RUNNING
          ? latest(path).filter(stored -> pending(metadata, stored.round())).map(Stored::round)
          : Optional.empty();
    });
  }

  @Override
  public Optional<TicketInputDbo> find(TicketId ticket, UUID round) {
    return board.readAt(ticket, path -> rounds.find(path, round).map(Stored::round));
  }

  @Override
  public List<TicketInputDbo> history(TicketId ticket) {
    return board.readAt(ticket, path -> rounds.history(path).stream().map(Stored::round).toList());
  }

  @Override
  public List<Round> transcript(TicketId ticket) {
    return board.readAt(ticket, path -> rounds.history(path).stream()
        .map(stored -> new Round(stored.round(), questions.list(path, stored))).toList());
  }

  @Override
  public TicketInputDbo requestQuestions(TicketId ticket, long version,
      List<InputQuestion> questions,
      Optional<UUID> originatingExchange, Optional<String> source, Optional<String> target) {
    return request(ticket, version, questions, originatingExchange, source, target,
        Optional.empty(), Optional.empty());
  }

  @Override
  public TicketInputDbo reviewYolo(TicketId ticket, long version, String text, UUID plan) {
    return request(ticket, version, List.of(new InputQuestion(text)), Optional.of(plan),
        Optional.empty(), Optional.empty(), Optional.empty(), Optional.of(TicketInputDbo.Review.YOLO));
  }

  @Override
  public TicketInputDbo reviewMaintenance(TicketId ticket, long version, String text, UUID plan,
      Scope scope) {
    return request(ticket, version, List.of(new InputQuestion(text)), Optional.of(plan),
        Optional.empty(), Optional.empty(), Optional.of(scope), Optional.empty());
  }

  private TicketInputDbo request(TicketId ticket, long version, List<InputQuestion> questions,
      Optional<UUID> originatingExchange, Optional<String> source, Optional<String> target,
      Optional<Scope> maintenanceScope, Optional<TicketInputDbo.Review> review) {
    final List<InputQuestion> definitions = List.copyOf(questions);
    return board.at(ticket, path -> {
      final TicketMetadata metadata = running(path, version);
      if (maintenanceScope.isPresent() && metadata.ticketSubState()
          .filter(TicketStatus.RUNNING.substate().MAINTENANCE_PLAN::equals).isEmpty()) {
        throw conflict();
      }
      final Optional<Stored> previous = latest(path);
      if (previous.filter(stored -> pending(metadata, stored.round())).isPresent()) {
        throw conflict();
      }
      final long sequence = Math.incrementExact(previous.map(item -> item.round().sequence())
          .orElse(0L));
      final UUID id = originatingExchange.map(exchange ->
          TicketInputDbo.roundId(ticket, sequence, exchange)).orElseGet(UUID::randomUUID);
      final TicketInputDbo round = new TicketInputDbo(ticket, id, sequence, version,
          metadata.ticketSubState(), definitions.size(), State.AWAITING_ANSWERS,
          Optional.of(board.now()), Optional.empty(), originatingExchange, source, target,
          maintenanceScope, review, Optional.empty());
      if (originatingExchange.isPresent() && origins.interview(round).isEmpty()) {
        throw conflict();
      }
      final List<TicketInputQuestionDbo> items = new ArrayList<>();
      for (int index = 0; index < definitions.size(); index++) {
        final InputQuestion item = definitions.get(index);
        items.add(new TicketInputQuestionDbo(ticket, round.id(), UUID.randomUUID(), index + 1,
            item.question(), item.type(), Optional.of(String.join("\n", item.options()))
                .filter(value -> !value.isEmpty()), Optional.ofNullable(item.recommendation()),
            false, Optional.empty(), Optional.empty()));
      }
      final TicketInputDbo saved = writes.create(path, round, items);
      board.workflowChanged(new TicketWorkflowChange.Interview(ticket, saved.id()));
      return saved;
    });
  }

  @Override
  public TicketInputDbo answer(TicketId ticket, long version, UUID round,
      Map<UUID, String> answers) {
    final Map<UUID, String> submitted = Map.copyOf(answers);
    return board.at(ticket, path -> {
      final Stored current = requireCurrent(path, version, round, State.AWAITING_ANSWERS);
      final List<TicketInputQuestionDbo> items = questions.list(path, current);
      if (items.size() != submitted.size()) {
        throw new IllegalArgumentException("Submit one answer per interview question.");
      }
      final TicketInputDbo answered = current.round().toBuilder().state(State.ANSWERED).build();
      return writes.update(path, current, answered, items, question -> {
        final String answer = submitted.get(question.id());
        if (answer == null) {
          throw new IllegalArgumentException("Missing answer for question " + question.id());
        }
        return question.toBuilder().answer(Optional.of(answer))
            .skipped(InputQuestion.SKIPPED.equals(answer)).build();
      }, write -> {});
    });
  }

  @Override
  public TicketInputDbo answer(TicketId ticket, long version, UUID round, String answer) {
    final List<TicketInputQuestionDbo> items = questions.list(ticket, round);
    if (items.size() != 1) {
      throw conflict();
    }
    return answer(ticket, version, round, Map.of(items.getFirst().id(), answer));
  }

  @Override
  public TicketInputDbo saveAnswer(TicketId ticket, long version, UUID round, Answer answer) {
    return board.at(ticket, path -> {
      final Stored current = requireCurrent(path, version, round);
      final List<TicketInputQuestionDbo> items = questions.list(path, current);
      final TicketInputQuestionDbo question = items.stream()
          .filter(item -> item.id().equals(answer.questionId())).findFirst()
          .orElseThrow(FileTicketInput::conflict);
      final TicketInputQuestionDbo updated = question.toBuilder()
          .answer(Optional.of(answer.text())).skipped(answer.skipped())
          .comment(Optional.of(answer.comment()).filter(value -> !value.isBlank())).build();
      final boolean complete = items.stream().allMatch(
          item -> item.id().equals(question.id()) || item.answer().isPresent());
      final TicketInputDbo saved = current.round().toBuilder()
          .state(complete ? State.ANSWERED : State.AWAITING_ANSWERS).build();
      return writes.update(path, current, saved, items,
          item -> item.id().equals(updated.id()) ? updated : item,
          write -> attachments.stageFeedback(write, path, ticket, answer.uploads(),
              answer.userId(), board.now(), TicketAttachmentTarget.answer(question.id()),
              answer.text() + "\n" + answer.comment()));
    });
  }

  @Override
  public TicketInputDbo resume(TicketId ticket, long version, UUID round) {
    return board.at(ticket, path -> {
      final Stored current = requireCurrent(path, version, round, State.ANSWERED);
      final List<TicketInputQuestionDbo> items = questions.list(path, current);
      InterviewResults results = InterviewResults.EMPTY;
      for (final TicketInputQuestionDbo item : items) {
        results = results.recordAnswer(item.definition(), item.answer().orElseThrow(),
            item.skipped());
      }
      final TicketInputDbo resumed = current.round().toBuilder().state(State.RESUMED)
          .results(Optional.of(results))
          .resumedAt(Optional.of(board.now())).build();
      return writes.update(path, current, resumed, items,
          UnaryOperator.identity(), write -> {});
    });
  }

  private Optional<Stored> latest(Path path) {
    final List<Stored> history = rounds.history(path);
    return history.isEmpty() ? Optional.empty() : Optional.of(history.getLast());
  }

  private static boolean pending(TicketMetadata ticket, TicketInputDbo round) {
    return round.state() != State.RESUMED && round.ticketVersion() == ticket.version()
        && round.step().equals(ticket.ticketSubState());
  }

  private TicketMetadata running(Path path, long version) {
    final TicketMetadata metadata = board.metadata(path);
    if (metadata.status() != TicketStatus.RUNNING || metadata.version() != version) {
      throw conflict();
    }
    return metadata;
  }

  private Stored requireCurrent(Path path, long version, UUID round, State state) {
    final Stored stored = requireCurrent(path, version, round);
    if (stored.round().state() != state) {
      throw conflict();
    }
    return stored;
  }

  private Stored requireCurrent(Path path, long version, UUID round) {
    final TicketMetadata metadata = running(path, version);
    return latest(path).filter(stored -> !stored.round().maintenanceReview()
        && !stored.round().yoloReview()
        && pending(metadata, stored.round())
        && stored.round().id().equals(round))
        .orElseThrow(FileTicketInput::conflict);
  }

  private static TicketOptimisticLockingException conflict() {
    return new TicketOptimisticLockingException("The ticket's input request changed.");
  }
}
