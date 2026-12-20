package org.tubalabs.canai.integration.notification.matrix.session;

import static java.nio.file.LinkOption.NOFOLLOW_LINKS;
import static java.nio.file.StandardCopyOption.ATOMIC_MOVE;
import static java.nio.file.StandardCopyOption.REPLACE_EXISTING;
import static java.nio.file.StandardOpenOption.SYNC;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import lombok.RequiredArgsConstructor;

@RequiredArgsConstructor
final class MatrixPrivateFiles {
  private final MatrixStorage storage;
  private final ObjectMapper json;

  boolean exists(Path file) throws IOException {
    if (Files.notExists(file, NOFOLLOW_LINKS)) {
      return false;
    }
    storage.checkFile(file);
    return true;
  }

  byte[] read(Path file) throws IOException {
    storage.checkFile(file);
    try (final InputStream input = Files.newInputStream(file, NOFOLLOW_LINKS)) {
      return input.readAllBytes();
    }
  }

  <T> T load(Path file, Class<T> type) throws IOException {
    try {
      final T data = json.readerFor(type).with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
          .with(JsonParser.Feature.STRICT_DUPLICATE_DETECTION)
          .readValue(read(file));
      if (data != null) {
        return data;
      }
    } catch (final JsonProcessingException invalid) {
      // Private JSON values must never be included in diagnostics.
    }
    throw new IOException("Invalid private Matrix state.");
  }

  void save(Path file, Object data) throws IOException {
    publish(file, json.writeValueAsBytes(data));
  }

  void publish(Path file, byte[] data) throws IOException {
    exists(file);
    final Path temp = Files.createTempFile(file.getParent(), ".matrix-", ".tmp");
    try {
      storage.checkFile(temp);
      Files.write(temp, data, NOFOLLOW_LINKS, SYNC);
      Files.move(temp, file, ATOMIC_MOVE, REPLACE_EXISTING);
    } finally {
      Files.deleteIfExists(temp);
    }
  }
}
