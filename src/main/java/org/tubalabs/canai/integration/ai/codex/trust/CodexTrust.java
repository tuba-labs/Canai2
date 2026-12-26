package org.tubalabs.canai.integration.ai.codex.trust;

import static java.nio.file.StandardCopyOption.ATOMIC_MOVE;
import static java.nio.file.StandardCopyOption.REPLACE_EXISTING;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.Set;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** Publish the decision and its project entries together, outside either checkout. */
@Component
public final class CodexTrust {
  public enum State {
    ENABLED, INDEPENDENT, DISABLED, INCOMPLETE, UNAVAILABLE
  }

  private final Path config;

  public CodexTrust(@Value("${CODEX_HOME:}") String home, @Value("${user.home}") String user) {
    config = (home.isBlank() ? Path.of(user, ".codex") : Path.of(home)).resolve("config.toml");
  }

  public synchronized State state(Path source) throws IOException {
    return new TrustDocument(read(), source).state();
  }

  public void change(Path source, Set<Path> projects, boolean grant) throws IOException {
    change(source, projects, Set.of(), grant);
  }

  public synchronized void change(Path source, Set<Path> projects, Set<Path> idle, boolean grant)
      throws IOException {
    final String before = read();
    final TrustDocument document = new TrustDocument(before, source);
    final String after = grant ? document.grant(projects, idle) : document.revoke(path -> true);
    save(before, after);
  }

  public synchronized void inherit(Path source, Path workspace) throws IOException {
    update(source, document -> document.grant(Set.of(workspace), Set.of()), true);
  }

  public synchronized void idle(Path source, Path checkout, boolean parked) throws IOException {
    if (parked) {
      update(source, document -> document.grant(Set.of(), Set.of(checkout)), true);
    } else {
      update(source, document -> document.revoke(checkout::equals), false);
    }
  }

  private interface Update {
    String apply(TrustDocument document) throws IOException;
  }

  private void update(Path source, Update update, boolean granting) throws IOException {
    if (Files.isSymbolicLink(config)) {
      // Linked configurations cannot have been managed here. Leave independent setups alone.
      return;
    }
    final String before = read();
    if (!before.contains(TrustDocument.marker(source))) {
      return;
    }
    final TrustDocument document = new TrustDocument(before, source);
    if (!granting || document.state() == State.ENABLED) {
      save(before, update.apply(document));
    }
  }

  private String read() throws IOException {
    try {
      if (Files.isSymbolicLink(config)) {
        throw new IOException("Use a regular Codex configuration file.");
      }
      return Files.readString(config);
    } catch (final NoSuchFileException missing) {
      return "";
    }
  }

  private void save(String before, String after) throws IOException {
    if (before.equals(after)) {
      return;
    }
    final Path home = Files.createDirectories(config.getParent());
    final Path staged = Files.createTempFile(home, ".canai-", ".tmp");
    try {
      Files.writeString(staged, after);
      if (!read().equals(before)) {
        throw new IOException("Codex configuration changed during the update.");
      }
      Files.move(staged, config, ATOMIC_MOVE, REPLACE_EXISTING);
    } finally {
      Files.deleteIfExists(staged);
    }
  }
}
