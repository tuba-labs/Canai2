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
    @NonNull Optional<String> answer,
    @NonNull Optional<String> comment) implements TicketChild {
  public TicketInputQuestionDbo {
    if (position < 1 || question.isBlank()) {
      throw new IllegalArgumentException("An interview question needs a position and text.");
    }
    type = type == null ? InputQuestion.Type.TEXT : type;
    optionText = optionText == null ? Optional.empty() : optionText;
    final InputQuestion definition = definition(question, type, optionText);
    answer.filter(value -> !value.equals(InputQuestion.SKIPPED))
        .ifPresent(value -> definition.validate(value, comment.orElse("")));
  }

  public InputQuestion definition() {
    return definition(question, type, optionText);
  }

  private static InputQuestion definition(String question, InputQuestion.Type type,
      Optional<String> optionText) {
    return new InputQuestion(question, type, optionText.stream().flatMap(String::lines).toList());
  }
}
