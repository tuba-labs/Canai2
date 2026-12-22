package org.tubalabs.canai.board.ticket.input;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.tubalabs.canai.board.ticket.input.InputQuestion.Type;

class InputQuestionTest {
  @ParameterizedTest
  @CsvSource({
      "BOOLEAN, No, maybe",
      "DATE, 2024-02-29, 2025-02-29",
      "INTEGER, -12, 1e2",
      "RGB, '#Aa99ff', '#fff'",
      "TEXT, custom, ' '"
  })
  void validatesFixedPatterns(Type type, String valid, String invalid) {
    final List<String> options = type == Type.TEXT || type == Type.INTEGER
        ? List.of("1", "2") : List.of();
    final InputQuestion question = new InputQuestion("Value?", type, options);
    question.validate(valid, "");
    assertThatThrownBy(() -> question.validate(invalid, "A comment cannot bypass validation."))
        .isInstanceOf(IllegalArgumentException.class);
  }

  @ParameterizedTest
  @EnumSource(value = Type.class, mode = EnumSource.Mode.EXCLUDE, names = "TEXT")
  void otherRequiresAnExplanation(Type type) {
    final List<String> options = type == Type.CHOICE ? List.of("CSV", "JSON") : List.of();
    final InputQuestion question = new InputQuestion("Value?", type, options);
    assertThat(question.otherAnswer()).contains("Other");
    assertThatThrownBy(() -> question.validate("Other", " \n "))
        .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("comment");
    question.validate("Other", "Use the project default.");
  }

  @Test
  void keepsExistingOtherAnswersValidWithoutComments() {
    final InputQuestion choice = new InputQuestion("Format?", Type.CHOICE, List.of("CSV", "Other"));
    choice.validate("Other", "");
    new InputQuestion("Format?").validate("Other", "");
    final String alternative = choice.otherAnswer().orElseThrow();
    assertThat(alternative).isNotIn(choice.options());
    assertThatThrownBy(() -> choice.validate(alternative, ""))
        .isInstanceOf(IllegalArgumentException.class);
    choice.validate(alternative, "Plain text");
  }
}
