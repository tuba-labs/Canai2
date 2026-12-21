package org.tubalabs.canai.board.ticket.input;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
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
    question.validate(valid);
    assertThatThrownBy(() -> question.validate(invalid))
        .isInstanceOf(IllegalArgumentException.class);
  }
}
