package org.tubalabs.canai.app.board.data;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class BoardDataImportTest {
  @TempDir
  Path directory;

  @Test
  void importsExactDataAndDoesNotRestoreStaleRecords() throws IOException {
    final Path source = Files.createDirectory(directory.resolve("source"));
    final Path data = Files.createDirectory(directory.resolve("board"));
    final BoardDataImport migration = new BoardDataImport(source, data);
    final String ticket = ".canai/tickets/CA-261218-EZYU3R/";
    final String archived = ".canai/tickets_done/2026-12/CA-261218-NNRK65/";
    Files.createDirectories(source.resolve(ticket + "attachments"));
    Files.createDirectories(source.resolve(archived + "prompts"));
    final byte[] bytes = new byte[] {0, 2, 13, 10, -1};
    Files.write(source.resolve(ticket + "attachments/file"), bytes);
    Files.writeString(source.resolve(archived + "prompts/prompt.md"), "a\r\n");
    Files.writeString(source.resolve(".canai/active-release.yml"), "saved");
    migration.tickets();
    assertThat(Files.readAllBytes(data.resolve(ticket + "attachments/file"))).isEqualTo(bytes);
    assertThat(Files.readString(data.resolve(archived + "prompts/prompt.md"))).isEqualTo("a\r\n");
    assertThat(data.resolve(".canai/active-release.yml")).hasContent("saved");
    Files.delete(data.resolve(ticket + "attachments/file"));
    migration.tickets();
    assertThat(data.resolve(ticket + "attachments/file")).doesNotExist();
    assertThat(source.resolve(ticket + "attachments/file")).exists();
  }

  @Test
  void conflictingCopiesAndInterruptedWritesBlockImportWithoutDataLoss() throws IOException {
    final Path source = Files.createDirectory(directory.resolve("source"));
    final Path data = Files.createDirectory(directory.resolve("board"));
    final String ticket = ".canai/tickets/CA-261218-EZYU3R/";
    final Path a = Files.createDirectories(source.resolve(ticket)).resolve("description.md");
    final Path b = Files.createDirectories(data.resolve(ticket)).resolve("description.md");
    Files.writeString(a, "old");
    Files.writeString(b, "new");
    final BoardDataImport migration = new BoardDataImport(source, data);
    assertThatThrownBy(migration::tickets).hasMessageContaining("Conflicting");
    assertThat(a).hasContent("old");
    assertThat(b).hasContent("new");
    Files.createDirectories(source.resolve(".canai/.ticket-work/CA-261218-EZYU3R"));
    assertThatThrownBy(migration::tickets).hasMessageContaining("recover");
  }
}
