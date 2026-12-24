package org.tubalabs.canai.app.settings;

import static org.tubalabs.canai.board.configuration.ConfigurationFiles.APPEARANCE;
import static org.tubalabs.canai.board.configuration.ConfigurationFiles.BASELINES;
import static org.tubalabs.canai.board.configuration.ConfigurationFiles.PROMPTS;
import static org.tubalabs.canai.board.configuration.ConfigurationFiles.SETTINGS;

import java.io.IOException;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.settings.appearance.BoardAppearanceDbo;
import org.tubalabs.canai.board.BoardSettingsDbo;
import org.tubalabs.canai.board.configuration.ConfigurationFiles;
import org.tubalabs.canai.board.configuration.ConfigurationReceiptDbo;
import org.tubalabs.canai.integration.ai.prompts.template.PromptOverrideDbo;
import org.tubalabs.canai.integration.ai.prompts.template.PromptOverrides;

/** Readers see one accepted generation, even during recovery or review of a fetched change. */
public final class BoardConfiguration implements PromptOverrides {
  private static final String INVALID = "Invalid board configuration. Check board-settings.yml, "
      + "appearance.yml and prompt pairs against .configuration.json. Back up both copies, "
      + "correct the board files, then reopen Board settings.";
  private final BoardBaseDbo board;
  private final ConfigurationFiles files;
  private final ConfigurationCodec codec;
  private ConfigurationReceiptDbo saved;
  private Optional<BoardSettingsDbo> settings;
  private BoardAppearanceDbo appearance;

  BoardConfiguration(BoardBaseDbo board, ConfigurationFiles files, ConfigurationReceiptDbo saved,
      ConfigurationCodec codec) throws IOException {
    this.board = board;
    this.files = files;
    this.codec = codec;
    // Prefer the data checkout. A new checkout cannot supply its own trust receipt.
    try {
      files.requireFinished();
      final Map<String, String> current = files.read(false);
      if (current.equals(saved.accepted())) {
        load(saved.toBuilder().accepted(current).build());
        return;
      }
      codec.incoming(board, current);
    } catch (final IOException | IllegalArgumentException invalid) {
      // Review and synchronization report invalid or interrupted changes without activating them.
    }
    load(saved);
  }

  private void load(ConfigurationReceiptDbo receipt) throws IOException {
    final Optional<BoardSettingsDbo> values = codec.settings(receipt.accepted());
    appearance = codec.appearance(receipt.accepted());
    settings = values;
    saved = receipt;
  }

  BoardBaseDbo board() {
    return board;
  }

  synchronized Optional<BoardSettingsDbo> settings() {
    return settings;
  }

  public synchronized BoardAppearanceDbo appearance() {
    return appearance;
  }

  synchronized void save(BoardSettingsDbo values, Optional<BoardAppearanceDbo> style)
      throws IOException {
    final Map<String, String> changed = new HashMap<>(saved.accepted());
    changed.put(SETTINGS, codec.settingsText(values));
    if (style.isPresent()) {
      changed.put(APPEARANCE, codec.appearanceText(style.get()));
    }
    install(changed);
  }

  public synchronized void saveAppearance(BoardAppearanceDbo style) throws IOException {
    final Map<String, String> changed = new HashMap<>(saved.accepted());
    changed.put(APPEARANCE, codec.appearanceText(style));
    install(changed);
  }

  private void install(Map<String, String> changed) throws IOException {
    requireCurrent();
    if (!changed.equals(saved.accepted())) {
      codec.validate(board, changed);
      final ConfigurationReceiptDbo next = saved.toBuilder().accepted(changed).edited(true).build();
      files.install(saved.accepted(), next);
      load(next);
    }
  }

  public synchronized boolean disclosureRequired() {
    return saved.edited() && !saved.disclosedTo().equals(board.gitPath());
  }

  public synchronized ConfigurationReview review() throws IOException {
    Map<String, String> incoming = Map.of();
    String problem = "";
    try {
      files.requireFinished();
      incoming = files.read(false);
      if (!incoming.equals(saved.accepted())) {
        codec.incoming(board, incoming);
      }
    } catch (final IllegalArgumentException | IOException e) {
      problem = ConfigurationFiles.RECOVERY.equals(e.getMessage()) ? e.getMessage() : INVALID;
    }
    return ConfigurationReview.compare(saved, incoming, disclosureRequired(), problem);
  }

  public synchronized void requireCurrent() throws IOException {
    final ConfigurationReview review = review();
    if (!review.problem().isEmpty()) {
      throw new IOException(review.problem());
    }
    if (!review.changes().isEmpty() || files.receipt().filter(saved::equals).isEmpty()) {
      throw new IOException(ConfigurationFiles.REVIEW);
    }
  }

  synchronized void confirm(String revision, boolean accept) throws IOException {
    files.requireFinished();
    final Map<String, String> incoming = files.read(false);
    if (accept) {
      codec.incoming(board, incoming);
    }
    final ConfigurationReview review = ConfigurationReview.compare(saved, incoming,
        disclosureRequired(), "");
    if (files.receipt().filter(saved::equals).isEmpty() || !review.revision().equals(revision)
        || accept == review.changes().isEmpty() || (!accept && !disclosureRequired())) {
      throw new IllegalArgumentException("Configuration changed. Review the current files again.");
    }
    final ConfigurationReceiptDbo next = accept
        ? saved.toBuilder().accepted(incoming).build()
        : saved.toBuilder().disclosedTo(board.gitPath()).build();
    files.remember(next);
    load(next);
  }

  @Override
  public synchronized boolean directoryExists() {
    return saved.accepted().keySet().stream().anyMatch(name -> name.startsWith(PROMPTS));
  }

  @Override
  public synchronized Optional<String> text(String name) {
    return Optional.ofNullable(saved.accepted().get(PROMPTS + name));
  }

  @Override
  public synchronized Optional<PromptOverrideDbo> inspect(String name, String bundled) {
    return text(name).map(text ->
        new PromptOverrideDbo(text, saved.accepted().get(BASELINES + name)));
  }

  @Override
  public synchronized void save(String name, PromptOverrideDbo override) throws IOException {
    final Map<String, String> changed = new HashMap<>(saved.accepted());
    changed.put(PROMPTS + name, override.text());
    changed.put(BASELINES + name, override.reviewedDefault());
    install(changed);
  }

  @Override
  public synchronized void acknowledge(String name, String bundled) throws IOException {
    save(name, new PromptOverrideDbo(text(name).orElseThrow(), bundled));
  }

  @Override
  public synchronized void reset(String name) throws IOException {
    final Map<String, String> changed = new HashMap<>(saved.accepted());
    changed.remove(PROMPTS + name);
    changed.remove(BASELINES + name);
    install(changed);
  }
}
