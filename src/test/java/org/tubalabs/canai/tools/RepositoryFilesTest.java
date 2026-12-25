package org.tubalabs.canai.tools;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.google.common.jimfs.Configuration;
import com.google.common.jimfs.Jimfs;
import java.io.IOException;
import java.nio.file.FileSystem;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class RepositoryFilesTest {
  @Test
  void checksEveryParentAgainEvenWhenTheLeafIsMissing() throws IOException {
    try (final FileSystem fs = Jimfs.newFileSystem(Configuration.unix())) {
      final Path root = Files.createDirectory(fs.getPath("/board"));
      final RepositoryFiles files = new RepositoryFiles(root);
      final Path parent = root.resolve("review");
      final Path entry = parent.resolve("row/metadata.yml");
      files.writeText(entry, "original");
      assertThat(files.text(entry)).isEqualTo("original");

      final Path outside = Files.move(parent, fs.getPath("/outside"));
      Files.createSymbolicLink(parent, outside);
      assertThatThrownBy(() -> files.text(entry)).isInstanceOf(IOException.class);
      assertThatThrownBy(() -> files.writeText(parent.resolve("new/entry"), "unexpected"))
          .isInstanceOf(IOException.class);
      assertThat(Files.exists(outside.resolve("new"))).isFalse();
      assertThatThrownBy(() -> new RepositoryFiles(parent.resolve("row")))
          .isInstanceOf(IOException.class);
    }
  }

  @Test
  void distinguishesMissingParentsFromInvalidPaths(@TempDir Path root) throws IOException {
    final RepositoryFiles files = new RepositoryFiles(root);
    final Path file = Files.writeString(root.resolve("file"), "data");
    assertThat(files.regular(root.resolve("missing/deep/entry"))).isFalse();
    assertThatThrownBy(() -> files.regular(file.resolve("entry")))
        .isInstanceOf(IOException.class).hasMessageContaining("Expected a directory");
    assertThatThrownBy(() -> files.regular(root.resolve("missing/../file")))
        .isInstanceOf(IOException.class).hasMessageContaining("outside");
    assertThatThrownBy(() -> files.regular(root.resolveSibling("outside")))
        .isInstanceOf(IOException.class).hasMessageContaining("outside");
  }
}
