package org.tubalabs.canai.board.investigation;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.tubalabs.canai.board.investigation.Conversation.Turn;
import org.tubalabs.canai.board.investigation.TurnDbo.Kind;
import org.tubalabs.canai.board.ticket.input.InputQuestion;

/** Reconstruct the current request from the same ordered messages used for retry and reopen. */
public record RequirementsInterview(Kind mode, String instructions, boolean ready,
                                    Optional<TicketOrder> order, UUID round,
                                    List<InputQuestion> questions) {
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
        last.message().id(), questions));
  }

  public static List<Turn> rounds(InvestigationDbo header, List<Turn> turns) {
    for (int i = turns.size() - 1; i >= 0; i--) {
      final TurnDbo message = turns.get(i).message();
      if (message.kind() == Kind.COMPACT) {
        continue;
      }
      if (message.interview().isEmpty() || header.endedInterview().filter(message.id()::equals)
          .isPresent()) {
        break;
      }
      if (message.interview().orElseThrow().startsInterview()) {
        return turns.subList(i, turns.size()).stream()
            .filter(turn -> turn.message().interview().isPresent()).toList();
      }
    }
    return List.of();
  }

  public String reply(List<String> answers) {
    if (questions.isEmpty()) {
      throw new InvestigationConflict("There are no interview questions to answer.");
    }
    if (answers.size() != questions.size() || answers.stream().anyMatch(String::isBlank)) {
      throw new IllegalArgumentException("Answer each question or select No answer.");
    }
    final StringBuilder text = new StringBuilder();
    for (int i = 0; i < answers.size(); i++) {
      if (!InputQuestion.NO_ANSWER.equals(answers.get(i))) {
        questions.get(i).validate(answers.get(i));
      }
      text.append(i + 1).append(". ").append(answers.get(i).strip().replace("\n", "\n   "))
          .append("\n");
    }
    return text.toString().stripTrailing();
  }

  public InvestigationMessage draft() {
    if (!ready) {
      throw new InvestigationConflict("Finish the interview before drafting tickets.");
    }
    return new InvestigationMessage(mode, instructions, List.of(), Optional.empty(),
        Optional.empty(), Optional.empty(), order);
  }
}
