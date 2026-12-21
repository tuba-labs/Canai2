package org.tubalabs.canai.integration.git;

import static org.tubalabs.canai.integration.git.LocalGitCommand.run;

import java.nio.file.Path;
import java.util.List;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.tools.CanaiDirectory;

@Component
final class GitDreamEvidence implements DreamEvidence {
  private static final String ARCHIVE = CanaiDirectory.NAME + "/tickets_done/";

  @Override
  public String head(Path board) {
    return run(board, "rev-parse", "--verify", "HEAD").require("Read board history");
  }

  @Override
  public List<String> archives(Path board, String base, String head) {
    if (!MergeRefs.validCommit(head) || !base.isEmpty() && !MergeRefs.validCommit(base)) {
      throw new IllegalArgumentException("Invalid board history revision.");
    }
    if (base.equals(head)) {
      return List.of();
    }
    final String names = base.isEmpty()
        ? run(board, "ls-tree", "-r", "--name-only", head, "--", ARCHIVE)
            .require("List completed tickets")
        : run(board, "diff", "--name-only", "--no-renames", "--diff-filter=AM", base, head,
            "--", ARCHIVE).require("Compare completed tickets");
    return names.lines().filter(path -> path.startsWith(ARCHIVE))
        .map(path -> path.substring(ARCHIVE.length()).split("/", 3))
        .filter(parts -> parts.length == 3 && parts[0].matches("[0-9]{4}-[0-9]{2}")
            && parts[1].matches("CA-[0-9]{6}-[A-Z2-9]{6}"))
        .map(parts -> ARCHIVE + parts[0] + "/" + parts[1]).distinct().sorted().toList();
  }

  @Override
  public boolean file(Path source, String testing, String path) {
    return MergeRefs.validCommit(testing) && !path.isBlank() && !path.contains(":")
        && !path.startsWith("/") && !path.contains("..") && !path.contains("\\")
        && !path.startsWith(CanaiDirectory.NAME + "/")
        && run(source, "cat-file", "-t", testing + ":" + path).output().equals("blob");
  }
}
