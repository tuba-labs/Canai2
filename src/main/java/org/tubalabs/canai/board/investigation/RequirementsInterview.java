package org.tubalabs.canai.board.investigation;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import org.tubalabs.canai.board.investigation.Conversation.Turn;
import org.tubalabs.canai.board.investigation.ExchangeDbo.Status;
import org.tubalabs.canai.board.investigation.TurnDbo.Kind;
import org.tubalabs.canai.board.ticket.attachments.TicketAttachmentUpload;
import org.tubalabs.canai.board.ticket.input.InputQuestion;
import org.tubalabs.canai.board.ticket.input.InterviewResults;

/** Reconstruct the current request from the same ordered messages used for retry and reopen. */
public record RequirementsInterview(Kind mode, String instructions, boolean ready,
                                    Optional<TicketOrder> order, UUID round,
                                    List<InputQuestion> questions, InvestigationUsage usage) {
  static Optional<RequirementsInterview> active(InvestigationDbo header, List<Turn> turns) {
    final List<Turn> rounds = rounds(header, turns);
    if (rounds.isEmpty()) {
      return Optional.empty();
    }
    final Turn request = rounds.getFirst();
    final InterviewStep step = request.message().interview().orElseThrow();
    final Kind mode = step == InterviewStep.SINGLE ? Kind.SINGLE : Kind.BREAKDOWN;
    final Turn last = rounds.getLast();
    final List<InputQuestion> questions = last.assessment().map(reply -> reply.questions())
        .orElse(List.of());
    return Optional.of(new RequirementsInterview(mode, request.text(),
        last.assessment().isPresent() && questions.isEmpty(), request.message().order(),
        last.message().id(), questions,
        InvestigationUsage.from(rounds.stream().flatMap(turn -> turn.attempts().stream()))));
  }

  public static List<Turn> rounds(InvestigationDbo header, List<Turn> turns) {
    final Optional<ExchangeDbo> latest = Conversation.latestMessage(turns).map(Turn::attempt);
    return activeTurns(header, turns, Turn::message, latest);
  }

  static List<TurnDbo> rounds(InvestigationDbo header, List<TurnDbo> turns,
      Optional<ExchangeDbo> latestMessage) {
    return activeTurns(header, turns, Function.identity(), latestMessage);
  }

  private static <T> List<T> activeTurns(InvestigationDbo header, List<T> turns,
      Function<T, TurnDbo> messageOf, Optional<ExchangeDbo> latestMessage) {
    if (latestMessage.filter(attempt -> attempt.status() == Status.STOPPED).isPresent()) {
      return List.of();
    }
    for (int i = turns.size() - 1; i >= 0; i--) {
      final TurnDbo message = messageOf.apply(turns.get(i));
      if (message.kind() == Kind.COMPACT) {
        continue;
      }
      if (message.interview().isEmpty() || header.endedInterview().filter(message.id()::equals)
          .isPresent()) {
        break;
      }
      if (message.interview().orElseThrow().startsInterview()) {
        return turns.subList(i, turns.size()).stream()
            .filter(turn -> messageOf.apply(turn).interview().isPresent()).toList();
      }
    }
    return List.of();
  }

  public InvestigationMessage reply(List<String> answers, List<String> comments,
      List<String> skipped, List<TicketAttachmentUpload> uploads,
      Optional<List<String>> categories) {
    if (questions.isEmpty()) {
      throw new InvestigationConflict("There are no interview questions to answer.");
    }
    if (answers.size() != questions.size() || answers.stream().anyMatch(String::isBlank)) {
      throw new IllegalArgumentException("Answer each question or select No answer.");
    }
    if (!comments.isEmpty() && comments.size() != questions.size()) {
      throw new IllegalArgumentException("Match comments to the questions in this round.");
    }
    if (!skipped.isEmpty() && skipped.size() != questions.size()) {
      throw new IllegalArgumentException("Match skips to the questions in this round.");
    }
    InterviewResults results = InterviewResults.EMPTY;
    final StringBuilder text = new StringBuilder();
    for (int i = 0; i < answers.size(); i++) {
      final String comment = comments.isEmpty() ? "" : comments.get(i);
      final String answer = answers.get(i);
      final boolean skip = InputQuestion.NO_ANSWER.equals(answer)
          && (skipped.isEmpty() || "true".equals(skipped.get(i)));
      if (!skip) {
        questions.get(i).validate(answer, comment);
      }
      results = results.recordAnswer(questions.get(i), answer, skip);
      final String number = (i + 1) + ". ";
      final String indent = " ".repeat(number.length());
      text.append(number).append(answers.get(i).strip().replace("\n", "\n" + indent)).append("\n");
      if (!comment.isBlank()) {
        text.append(indent).append("Comment: ")
            .append(comment.strip().replace("\n", "\n" + indent)).append("\n");
      }
    }
    return new InvestigationMessage(Kind.CHAT, text.toString().stripTrailing(), uploads,
        Optional.empty(), categories, Optional.of(InterviewStep.REPLY), Optional.empty(),
        Optional.empty(), Optional.empty(), Optional.empty(), Optional.of(results));
  }

  public InvestigationMessage draft() {
    if (!ready) {
      throw new InvestigationConflict("Finish the interview before drafting tickets.");
    }
    return new InvestigationMessage(mode, instructions, List.of(), Optional.empty(),
        Optional.empty(), Optional.empty(), order);
  }
}
