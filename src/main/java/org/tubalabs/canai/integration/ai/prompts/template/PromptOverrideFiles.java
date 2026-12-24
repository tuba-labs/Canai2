package org.tubalabs.canai.integration.ai.prompts.template;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.tubalabs.canai.tools.RepositoryFiles;

@RequiredArgsConstructor
final class PromptOverrideFiles implements PromptOverrides {
  private final Path root;
  private final Path directory;

  Path path(String filename) {
    return directory.resolve(filename);
  }

  @Override
  public boolean directoryExists() throws IOException {
    return files().directory(directory);
  }

  @Override
  public Optional<String> text(String filename) throws IOException {
    return read(files(), path(filename));
  }

  @Override
  public Optional<PromptOverrideDbo> inspect(String filename, String bundled) throws IOException {
    final RepositoryFiles files = files();
    final Optional<String> text = read(files, path(filename));
    if (text.isEmpty()) {
      return Optional.empty();
    }
    final Path baseline = baseline(filename);
    final Optional<String> previous = read(files, baseline);
    final String override = text.orElseThrow();
    if (previous.isEmpty() || (PromptReview.sameText(override, bundled)
        && !PromptReview.sameText(previous.orElseThrow(), bundled))) {
      // A plain Markdown override has no known history until its first comparison.
      files.writeText(baseline, bundled);
      return Optional.of(new PromptOverrideDbo(override, bundled));
    }
    return Optional.of(new PromptOverrideDbo(override, previous.orElseThrow()));
  }

  @Override
  public void save(String filename, PromptOverrideDbo override) throws IOException {
    final RepositoryFiles files = files();
    final Path file = path(filename);
    final Path baseline = baseline(filename);
    if (files.regular(file)) {
      files.regular(baseline);
      // A failed edit must never acknowledge an update before publishing the user's text.
      files.writeText(file, override.text());
      files.writeText(baseline, override.reviewedDefault());
    } else {
      // An interrupted creation can leave only a baseline, which readers ignore.
      files.writeText(baseline, override.reviewedDefault());
      files.writeText(file, override.text());
    }
  }

  @Override
  public void acknowledge(String filename, String bundled) throws IOException {
    files().writeText(baseline(filename), bundled);
  }

  @Override
  public void reset(String filename) throws IOException {
    final RepositoryFiles files = files();
    final Path file = path(filename);
    final Path baseline = baseline(filename);
    final boolean hasBaseline = files.regular(baseline);
    if (files.regular(file)) {
      Files.deleteIfExists(file);
    }
    if (hasBaseline) {
      Files.deleteIfExists(baseline);
    }
  }

  private Path baseline(String filename) {
    return directory.resolve(".baselines").resolve(filename);
  }

  private static Optional<String> read(RepositoryFiles files, Path file) throws IOException {
    try {
      return Optional.of(files.text(file));
    } catch (final NoSuchFileException missing) {
      return Optional.empty();
    }
  }

  private RepositoryFiles files() throws IOException {
    Path anchor = root;
    while (Files.notExists(anchor, LinkOption.NOFOLLOW_LINKS)) {
      anchor = anchor.getParent();
    }
    return new RepositoryFiles(anchor);
  }
}
