package org.tubalabs.canai.integration.git;

import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;

public interface GitSkills {
  Snapshot read(Target target);

  Publication publish(Target target, Change change, Supplier<GitRemote> writer);

  record Target(Path checkout, GitRemote remote, String branch) {
    public Target {
      if (!GitRefNames.validBranch(branch)
          || branch.toLowerCase(Locale.ROOT).startsWith("canai/")) {
        throw new IllegalArgumentException("Choose a source testing branch.");
      }
    }
  }

  record Snapshot(String revision, Set<String> occupied, Map<String, String> documents,
                  List<String> unreadable) {
  }

  record Change(String revision, String directory, String before, String after) {
    public Change {
      if (!validDirectory(directory)) {
        throw new IllegalArgumentException("Choose a single repository skill directory.");
      }
    }

    public String path() {
      return ".agents/skills/" + directory + "/SKILL.md";
    }
  }

  record Publication(String commit, boolean refreshed) {
  }

  static boolean validDirectory(String name) {
    return name.matches("[a-zA-Z0-9_-][a-zA-Z0-9_. -]*")
        && !name.endsWith(" ") && !name.endsWith(".")
        && !name.matches("(?i)(con|prn|aux|nul|com[1-9]|lpt[1-9])(\\..*)?");
  }
}
