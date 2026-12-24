package org.tubalabs.canai.integration.ai.codex;

import com.fasterxml.jackson.databind.JsonNode;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.Base64;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import lombok.extern.slf4j.Slf4j;
import org.tubalabs.canai.integration.ai.HarnessMedia;
import org.tubalabs.canai.tools.RepositoryFiles;

/** Consumes only completed items already matched to the submitted thread and turn. */
@Slf4j
final class CodexMedia {
  private final Path home;
  private final HarnessMedia sink;
  private final Path prompt;
  private final Set<String> seen = new HashSet<>();

  CodexMedia(Path home, HarnessMedia sink, Path prompt) {
    this.prompt = prompt;
    this.home = home;
    this.sink = sink;
  }

  void completed(UUID thread, JsonNode item) {
    final String id = item.path("id").asText("");
    if (!"completed".equals(item.path("status").asText()) || item.hasNonNull("failure")
        || item.hasNonNull("error") || id.isBlank()) {
      return;
    }
    switch (item.path("type").asText()) {
      case "imageGeneration" -> {
        if (seen.add(id)) {
          image(thread, item.path("savedPath").asText(""));
        }
      }
      case "mcpToolCall" -> {
        final JsonNode result = item.path("result");
        if (!result.path("isError").asBoolean() && result.path("content").isArray()
            && seen.add(id)) {
          result.path("content").forEach(this::block);
        }
      }
      default -> { }
    }
  }

  private void image(UUID thread, String saved) {
    try {
      final Path file = Path.of(saved);
      final Path directory = home.toAbsolutePath().normalize().resolve("generated_images")
          .resolve(thread.toString());
      if (!directory.equals(file.getParent())) {
        return;
      }
      final RepositoryFiles files = new RepositoryFiles(home);
      final BasicFileAttributes attrs = files.fileAttributes(file);
      // Compare filesystem times to avoid sub-millisecond skew against the JVM clock.
      if (attrs.creationTime().compareTo(Files.getLastModifiedTime(prompt)) < 0
          || attrs.size() > sink.maxBytes()
          || file.getFileSystem().supportedFileAttributeViews().contains("unix")
          && !Files.getAttribute(file, "unix:nlink", LinkOption.NOFOLLOW_LINKS).equals(1)) {
        return;
      }
      try (final InputStream input = files.input(file)) {
        sink.accept("image/png", input);
      }
    } catch (final IOException | RuntimeException unavailable) {
      log.debug("Could not collect generated image", unavailable);
    }
  }

  // Only protocol content blocks carry bytes. Never follow URIs or parse tool text/arguments.
  private void block(JsonNode block) {
    final boolean image = "image".equals(block.path("type").asText());
    if (!image && !"resource".equals(block.path("type").asText())) {
      return;
    }
    final JsonNode payload = image ? block : block.path("resource");
    final String type = payload.path("mimeType").asText("");
    final String encoded = payload.path(image ? "data" : "blob").textValue();
    if (encoded == null || encoded.length() > (sink.maxBytes() + 2L) / 3 * 4
        || !(type.startsWith("image/") || !image && type.startsWith("video/"))) {
      return;
    }
    try (final InputStream bytes = Base64.getDecoder().wrap(
        new ByteArrayInputStream(encoded.getBytes(StandardCharsets.US_ASCII)))) {
      sink.accept(type, bytes);
    } catch (final IOException | RuntimeException unavailable) {
      log.debug("Could not collect tool media", unavailable);
    }
  }
}
