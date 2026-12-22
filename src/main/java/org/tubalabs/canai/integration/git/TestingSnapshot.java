package org.tubalabs.canai.integration.git;

import static org.tubalabs.canai.integration.git.LocalGitCommand.run;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.tools.CanaiDirectory;

/** Export only the fetched tree. Never switch the source checkout or materialize symlinks. */
@Component
public class TestingSnapshot {
  public String fetch(Path source, GitRemote remote, String branch) {
    synchronized (GitTestingCheckout.lock(source)) {
      return new GitPublication(source, remote).fetch(branch);
    }
  }

  public String tracked(Path source, String branch) {
    return run(source, "rev-parse", "--verify", "refs/remotes/origin/" + branch + "^{commit}")
        .require("Check testing revision");
  }

  public void export(Path source, String commit, Path directory) throws IOException {
    if (!MergeRefs.validCommit(commit)) {
      throw new IOException("Invalid testing revision.");
    }
    final Path archive = Files.createTempFile(directory.getParent(), "testing-", ".zip");
    try {
      run(source, "archive", "--format=zip", "--output=" + archive, commit, "--", ".",
          ":(icase,exclude)" + CanaiDirectory.NAME, ":(icase,exclude).codebase-memory")
          .require("Export testing revision");
      if (Files.exists(directory)) {
        try (final Stream<Path> old = Files.walk(directory)) {
          for (final Path item : old.sorted(Comparator.reverseOrder()).toList()) {
            Files.delete(item);
          }
        }
      }
      Files.createDirectory(directory);
      try (final InputStream input = Files.newInputStream(archive);
           final ZipInputStream zip = new ZipInputStream(input)) {
        for (ZipEntry entry; (entry = zip.getNextEntry()) != null; ) {
          final Path file = directory.resolve(entry.getName()).normalize();
          if (!file.startsWith(directory) || file.equals(directory)) {
            throw new IOException("Invalid testing path.");
          }
          if (!entry.isDirectory()) {
            Files.createDirectories(file.getParent());
            Files.copy(zip, file);
          }
        }
      }
    } finally {
      Files.deleteIfExists(archive);
    }
  }
}
