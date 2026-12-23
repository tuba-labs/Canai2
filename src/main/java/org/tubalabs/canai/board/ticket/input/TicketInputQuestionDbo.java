package org.tubalabs.canai.board.ticket.input;

import java.util.Optional;
import java.util.UUID;
import lombok.Builder;
import lombok.NonNull;
import org.tubalabs.canai.board.ticket.TicketChild;
import org.tubalabs.canai.board.ticket.TicketId;

@Builder(toBuilder = true)
public record TicketInputQuestionDbo(
    @NonNull TicketId ticketId,
    @NonNull UUID roundId,
    @NonNull UUID id,
    int position,
    @NonNull String question,
    InputQuestion.Type type,
    Optional<String> optionText,
    Optional<String> recommendation,
    Boolean skipped,
    @NonNull Optional<String> answer,
    @NonNull Optional<String> comment) implements TicketChild {
  public TicketInputQuestionDbo {
    if (position < 1 || question.isBlank()) {
      throw new IllegalArgumentException("An interview question needs a position and text.");
    }
    type = type == null ? InputQuestion.Type.TEXT : type;
    optionText = optionText == null ? Optional.empty() : optionText;
    recommendation = recommendation == null ? Optional.empty() : recommendation;
    final InputQuestion definition = definition(question, type, optionText, recommendation);
    skipped = skipped == null ? answer.filter(InputQuestion.SKIPPED::equals).isPresent() : skipped;
    if (skipped) {
      if (answer.filter(InputQuestion.SKIPPED::equals).isEmpty()) {
        throw new IllegalArgumentException("Invalid skipped answer.");
      }
    } else {
      answer.ifPresent(value -> definition.validate(value, comment.orElse("")));
    }
  }

  public InputQuestion definition() {
    return definition(question, type, optionText, recommendation);
  }

  private static InputQuestion definition(String question, InputQuestion.Type type,
      Optional<String> optionText, Optional<String> recommendation) {
    return new InputQuestion(question, type, optionText.stream().flatMap(String::lines).toList(),
        recommendation.orElse(null));
  }
}
