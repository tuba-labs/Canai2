package org.tubalabs.canai.app.investigation;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;

class AnswerPreviewTest {
  @Test
  void decodesEveryBoundaryIncludingInsideEscapesAndSurrogatePairs() {
    final String json = """
        \t{ "ans\\u0077er" : "## \\"Hello\\"\\\\\\/\\n\\r\\b\\f\\t\\u00e9\\ud83d\\ude03🌍\
        \\n```java\\nint x;\\n```" }
        """;
    final String answer = "## \"Hello\"\\/\n\r\b\f\té😃🌍\n```java\nint x;\n```";
    final AnswerPreview incremental = new AnswerPreview();
    for (int split = 0; split <= json.length(); split++) {
      final AnswerPreview preview = new AnswerPreview();
      preview.append(json.substring(0, split));
      assertThat(answer).startsWith(preview.answer());
      assertThat(preview.answer()).isEqualTo(incremental.answer());
      if (split < json.length()) {
        incremental.append(json.substring(split, split + 1));
      }
      preview.append(json.substring(split));
      assertThat(preview.answer()).isEqualTo(answer);
    }
  }

  @Test
  void publishesOnlyDecodedCharactersWhileTheAnswerIsOpen() {
    final AnswerPreview preview = new AnswerPreview();
    assertThat(preview.append("{\"answer\":\"Hello\\n\\ud83d")).isTrue();
    assertThat(preview.answer()).isEqualTo("Hello\n");
    assertThat(preview.append("\\ud")).isFalse();
    assertThat(preview.append("e03")).isTrue();
    assertThat(preview.answer()).isEqualTo("Hello\n😃");
    assertThat(preview.append("\"}")).isFalse();
    assertThat(preview.append(" {}")).isTrue();
    assertThat(preview.answer()).isEmpty();
  }

  @Test
  void preservesOnlyTheAnswerWhileACategoryChangeStreams() {
    final AnswerPreview preview = new AnswerPreview();
    preview.append("{\"answer\":\"Done\", \"category");
    preview.append("Change\":{\"action\":\"DELETE\",\"reason\":\"Unused\"}}");
    assertThat(preview.answer()).isEqualTo("Done");
  }

  @Test
  void keepsTheAnswerVisibleWithoutPreviewingFileContents() {
    final AnswerPreview preview = new AnswerPreview();
    preview.append("{\"answer\":\"Attached\", \"fil");
    preview.append("es\":[{\"name\":\"notes.txt\",");
    preview.append("\"text\":\"private file contents\"}]}");
    assertThat(preview.answer()).isEqualTo("Attached");
  }

  @Test
  void suppressesOtherShapesMalformedStringsAndAmbiguousReplies() {
    for (final String json : List.of("{\"progress\":null,\"message\":\"test\"}",
        "{\"wrapper\":{\"answer\":\"wrong\"}}", "{\"answer\":\"a\",\"answer\":\"b\"}",
        "{\"answer\":\"Done\",\"saveRequest\":{}}",
        "{\"answer\":42}", "{\"answer\":\"x\\u0X", "{\"answer\":\"x\\z",
        "{\"answer\":\"x\\ud800!\"", "{\"answer\":\"x\\udfff", "{\"answer\":\"a\nb\"}")) {
      final AnswerPreview preview = new AnswerPreview();
      preview.append(json);
      assertThat(preview.answer()).as(json).isEmpty();
      preview.append("{\"answer\":\"unrelated\"}");
      assertThat(preview.answer()).as(json).isEmpty();
    }
  }
}
