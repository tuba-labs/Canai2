package org.tubalabs.canai.board.ticket.input;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.tubalabs.canai.board.ticket.input.InputQuestion.Type;

class InterviewResultsTest {
  @Test
  void measuresOnlyExplicitDefaultsWithoutInterpretingText() {
    final InputQuestion text = new InputQuestion("Title?", Type.TEXT, List.of(), "One\nTwo");
    final InterviewResults results = InterviewResults.EMPTY
        .recordAnswer(text, "One\r\nTwo", false)
        .recordAnswer(text, "One\nTwo ", false)
        .recordAnswer(text, "", false)
        .recordAnswer(new InputQuestion("Recommend Yes"), "Yes", false)
        .recordAnswer(new InputQuestion("Title?", Type.TEXT, List.of("A")), "A", false)
        .recordAnswer(new InputQuestion("Title?", Type.TEXT, List.of(), " \n"), "B", false)
        .recordAnswer(new InputQuestion("Anything?"), InputQuestion.SKIPPED, true);
    assertThat(results).isEqualTo(new InterviewResults(1, 1, 1, 0));
    assertThat(results.comparable()).isEqualTo(2);
  }

  @Test
  void comparesTypedValuesAndSeparatesBuiltInOtherFromSuppliedChoices() {
    final InputQuestion choice = new InputQuestion("Pick", Type.CHOICE, List.of("A", "Other"),
        "Other");
    final InterviewResults results = InterviewResults.EMPTY
        .recordAnswer(choice, "Other", false)
        .recordAnswer(choice, choice.otherAnswer().orElseThrow(), false)
        .recordAnswer(choice, "A", false)
        .recordAnswer(new InputQuestion("RGB", Type.RGB, List.of(), "#aabbcc"), "#AABBCC", false)
        .recordAnswer(new InputQuestion("N", Type.INTEGER, List.of(), "003"), "3", false)
        .recordAnswer(new InputQuestion("When", Type.DATE, List.of(), "2026-08-01"),
            "2026-08-02", false);
    assertThat(results).isEqualTo(new InterviewResults(3, 2, 0, 1));
  }
}
