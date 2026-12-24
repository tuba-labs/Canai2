package org.tubalabs.canai.board.ticket.input;

import com.fasterxml.jackson.annotation.JsonCreator;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.Optional;
import lombok.NonNull;
import org.tubalabs.canai.board.ticket.InvalidFeedbackField;

/** Options constrain a choice, but only suggest values for text and integer questions. */
public record InputQuestion(@NonNull String question, @NonNull Type type,
                            List<String> options, String recommendation) {
  public static final String SKIPPED = "Use your best judgement.";
  public static final String NO_ANSWER = "No answer";

  public enum Type {
    TEXT, INTEGER, BOOLEAN, RGB, CHOICE, DATE
  }

  @JsonCreator(mode = JsonCreator.Mode.DELEGATING)
  public InputQuestion(String question) {
    this(question, Type.TEXT, List.of());
  }

  public InputQuestion(String question, Type type, List<String> options) {
    this(question, type, options, null);
  }

  public InputQuestion {
    options = options == null ? List.of() : List.copyOf(options);
    if (question.isBlank()) {
      throw new IllegalArgumentException("An interview question needs text.");
    }
    if (type == Type.CHOICE && options.size() < 2) {
      throw new IllegalArgumentException("Supply at least two choices.");
    }
    if (!options.isEmpty() && type != Type.CHOICE && type != Type.TEXT && type != Type.INTEGER) {
      throw new IllegalArgumentException("Unexpected options for " + type);
    }
    if (options.stream().distinct().count() != options.size()) {
      throw new IllegalArgumentException("Supply distinct options.");
    }
    for (final String option : options) {
      if (!option.equals(option.strip()) || option.contains("\n") || option.contains("\r")
          || option.equals(SKIPPED) || option.equals(NO_ANSWER)) {
        throw new IllegalArgumentException("Supply single-line options without skip messages.");
      }
      validate(type, options, option);
    }
    if (recommendation != null && recommendation.isBlank()) {
      recommendation = null;
    }
    if (recommendation != null) {
      recommendation = recommendation.replace("\r\n", "\n").replace('\r', '\n');
      if (recommendation.equals(SKIPPED) || recommendation.equals(NO_ANSWER)) {
        throw new IllegalArgumentException("Cannot recommend a skip.");
      }
      validate(type, options, recommendation);
    }
  }

  /** Keep an existing choice named Other distinct from the built-in alternative. */
  public Optional<String> otherAnswer() {
    if (type == Type.TEXT) {
      return Optional.empty();
    }
    if (!options.contains("Other")) {
      return Optional.of("Other");
    }
    for (int i = 1; ; i++) {
      final String label = i == 1 ? "Other (with comment)" : "Other (with comment " + i + ")";
      if (!options.contains(label)) {
        return Optional.of(label);
      }
    }
  }

  public void validate(String answer, String comment) {
    if (otherAnswer().filter(answer::equals).isPresent()) {
      if (comment.isBlank()) {
        throw new InvalidFeedbackField("comment", "Add a comment to explain your other answer.");
      }
      return;
    }
    validate(type, options, answer);
  }

  private static void validate(Type type, List<String> options, String answer) {
    final boolean valid = switch (type) {
      case TEXT -> !answer.isBlank();
      case INTEGER -> answer.matches("-?[0-9]+");
      case BOOLEAN -> answer.equals("Yes") || answer.equals("No");
      case RGB -> answer.matches("#[0-9a-fA-F]{6}");
      case CHOICE -> !answer.isBlank() && options.contains(answer);
      case DATE -> validDate(answer);
    };
    if (!valid) {
      throw new InvalidFeedbackField("answer", "Invalid interview answer for " + type + ".");
    }
  }

  private static boolean validDate(String answer) {
    try {
      return answer.length() == 10 && LocalDate.parse(answer).getYear() > 0;
    } catch (final DateTimeParseException e) {
      return false;
    }
  }
}
