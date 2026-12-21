package org.tubalabs.canai.app.ticket.execution;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.tubalabs.canai.integration.ai.prompts.contract.PromptReply.Replacement;
import org.tubalabs.canai.integration.git.GitTicketWorkspace;
import org.tubalabs.canai.integration.git.GitTicketWorkspace.Checkout;

class RepairEditsTest {
  @TempDir
  Path directory;

  @ParameterizedTest
  @ValueSource(strings = {"../Other.java", "src/../Other.java", "src/test/App.java",
      "src/main/AppTest.java", "src/.git/config", "src/package.json", "pom.xml", "src/App.cmd"})
  void refusesTheEntirePlanBeforeWritingWhenAnEditIsOutsideScope(String path) throws IOException {
    final Path file = Files.createDirectories(directory.resolve("src")).resolve("App.java");
    Files.writeString(file, "String oldName;");
    final RepairEdits edits = new RepairEdits(checkout(), mock(GitTicketWorkspace.class));
    assertThatThrownBy(() -> edits.apply(List.of(
        new Replacement("src/App.java", "oldName", "newName"),
        new Replacement(path, "before", "after")))).isInstanceOf(RepairStopped.class);
    assertThat(file).hasContent("String oldName;");
  }

  @Test
  void rejectsAmbiguousReplacementsAndDetectsEditsDuringVerification() throws IOException {
    final Path file = Files.createDirectories(directory.resolve("src")).resolve("App.java");
    Files.writeString(file, "String a; String b;");
    final GitTicketWorkspace git = mock(GitTicketWorkspace.class);
    assertThatThrownBy(() -> new RepairEdits(checkout(), git).apply(List.of(
        new Replacement("src/App.java", "String", "Long")))).isInstanceOf(RepairStopped.class);
    final RepairEdits edits = new RepairEdits(checkout(), git);
    edits.apply(List.of(new Replacement("src/App.java", "String b", "Long b")));
    assertThat(file).hasContent("String a; Long b;");
    Files.writeString(file, "Other work");
    assertThatThrownBy(edits::verify).isInstanceOf(RepairStopped.class);
    assertThat(file).hasContent("Other work");
  }

  private Checkout checkout() {
    return new Checkout(directory, "canai/ticket", "a".repeat(40), "b".repeat(40),
        Optional.of("c".repeat(40)));
  }
}
