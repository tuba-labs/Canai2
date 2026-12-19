package org.tubalabs.canai.app.settings;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectReader;
import com.fasterxml.jackson.dataformat.yaml.YAMLMapper;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Objects;
import java.util.Optional;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;

@Component
public final class YamlSettingsStore {
  private final YAMLMapper yaml;
  private final ObjectReader settingsReader;

  public YamlSettingsStore(@Qualifier("yamlMapper") YAMLMapper yaml) {
    this.yaml = yaml;
    settingsReader = yaml.reader()
        .without(DeserializationFeature.ACCEPT_FLOAT_AS_INT)
        .with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);
  }

  public <T> Optional<T> load(Path file, Class<T> type) throws IOException {
    try (final InputStream input = Files.newInputStream(file, LinkOption.NOFOLLOW_LINKS)) {
      final T settings = settingsReader.forType(type).readValue(input);
      if (settings == null) {
        throw new IOException("Expected a YAML settings mapping.");
      }
      return Optional.of(settings);
    } catch (final NoSuchFileException e) {
      return Optional.empty();
    } catch (final IOException e) {
      throw new IOException("Could not read settings from " + file, e);
    }
  }

  public void save(Path file, Object settings) throws IOException {
    if (Files.isSymbolicLink(file)) {
      throw new IOException("The settings file must be a regular file at " + file);
    }
    final byte[] contents = yaml.writeValueAsBytes(Objects.requireNonNull(settings));
    final Path directory = Files.createDirectories(file.getParent());
    final Path temporary = Files.createTempFile(directory, ".settings-", ".tmp");
    try {
      Files.write(temporary, contents);
      try {
        Files.move(temporary, file, StandardCopyOption.ATOMIC_MOVE,
            StandardCopyOption.REPLACE_EXISTING);
      } catch (final AtomicMoveNotSupportedException e) {
        Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING);
      }
    } finally {
      Files.deleteIfExists(temporary);
    }
  }
}
