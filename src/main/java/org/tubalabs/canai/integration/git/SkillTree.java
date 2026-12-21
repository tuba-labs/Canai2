package org.tubalabs.canai.integration.git;

import static org.tubalabs.canai.integration.git.LocalGitCommand.exact;

import java.nio.charset.CharacterCodingException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.tubalabs.canai.integration.git.GitSkills.Change;
import org.tubalabs.canai.integration.git.GitSkills.Snapshot;

/** Traverse immutable Git trees. Never resolve a skill through a filesystem link. */
record SkillTree(Path checkout, String revision) {
  Snapshot read() {
    final Map<String, Entry> directories = directories();
    final Map<String, String> documents = new HashMap<>();
    final List<String> unavailable = new ArrayList<>();
    for (final String name : directories.keySet()) {
      try {
        file(directories, name).ifPresent(entry -> documents.put(name, content(entry)));
      } catch (final UnsafePath e) {
        unavailable.add(name);
      } catch (final GitCheckoutException e) {
        if (!(e.getCause() instanceof CharacterCodingException)) {
          throw e;
        }
        unavailable.add(name);
      }
    }
    return new Snapshot(revision, directories.keySet(), documents, unavailable);
  }

  String mode(Change change) {
    final Map<String, Entry> directories = directories();
    final String directory = change.directory();
    if (change.before().isEmpty() && find(directories, directory).isEmpty()) {
      return "100644";
    }
    final Entry entry = file(directories, directory).orElseThrow(UnsafePath::new);
    if (change.before().isEmpty() || !content(entry).equals(change.before())) {
      throw new UnsafePath();
    }
    return entry.mode();
  }

  private Map<String, Entry> directories() {
    return find(children(revision), ".agents")
        .flatMap(agents -> find(children(agents.tree()), "skills"))
        .map(skills -> children(skills.tree())).orElseGet(Map::of);
  }

  private Optional<Entry> file(Map<String, Entry> directories, String name) {
    if (!GitSkills.validDirectory(name)) {
      throw new UnsafePath();
    }
    final Entry directory = find(directories, name).orElseThrow(UnsafePath::new);
    return find(children(directory.tree()), "SKILL.md");
  }

  private String content(Entry file) {
    if (!file.mode().equals("100644") && !file.mode().equals("100755")) {
      throw new UnsafePath();
    }
    return exact(checkout, "cat-file", "blob", file.id());
  }

  private Optional<Entry> find(Map<String, Entry> entries, String name) {
    for (final String key : entries.keySet()) {
      if (!key.equals(name) && key.replaceFirst("[ .]+$", "").equalsIgnoreCase(name)) {
        throw new UnsafePath();
      }
    }
    return Optional.ofNullable(entries.get(name));
  }

  private Map<String, Entry> children(String tree) {
    final Map<String, Entry> entries = new HashMap<>();
    for (final String line : exact(checkout, "ls-tree", "-z", tree).split("\0")) {
      if (!line.isEmpty()) {
        final String[] parts = line.split("\t", 2);
        final String[] fields = parts[0].split(" ");
        entries.put(parts[1], new Entry(fields[0], fields[2]));
      }
    }
    return entries;
  }

  private record Entry(String mode, String id) {
    String tree() {
      if (!mode.equals("040000")) {
        throw new UnsafePath();
      }
      return id;
    }
  }

  static final class UnsafePath extends GitCheckoutException {
    UnsafePath() {
      super("Use regular repository skill files and directories without links or aliases.");
    }
  }
}
