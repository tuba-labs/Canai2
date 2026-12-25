package org.tubalabs.canai.integration.ai.codex;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import lombok.extern.slf4j.Slf4j;
import org.tubalabs.canai.integration.ai.AgentException;
import org.tubalabs.canai.integration.ai.EngineChoice;
import org.tubalabs.canai.integration.ai.HarnessRequest;
import org.tubalabs.canai.integration.ai.HarnessThread;
import org.tubalabs.canai.integration.ai.RepositoryBaseline;
import org.tubalabs.canai.integration.ai.RepositoryFork;

@Slf4j
record CodexRepository(CodexCli cli, ObjectMapper json, Path home) {
  Optional<RepositoryBaseline> warm(EngineChoice choice, String map) {
    try {
      CodexTextOnly.checkHome(home);
      final Path empty = Files.createTempDirectory("repository-map-");
      try {
        return Optional.of(create(empty, choice, Optional.empty(), map));
      } finally {
        Files.deleteIfExists(empty);
      }
    } catch (final IOException | RuntimeException unavailable) {
      log.debug("Codex repository preparation unavailable.", unavailable);
      return Optional.empty();
    }
  }

  HarnessRequest prepare(HarnessRequest request) {
    final RepositoryFork fork = request.repositoryFork().orElseThrow();
    final HarnessRequest ordinary = request.toBuilder().repositoryFork(Optional.empty()).build();
    try {
      final RepositoryBaseline parent = fork.baseline();
      verify(parent);
      final RepositoryBaseline child = create(request.workspace().toAbsolutePath().normalize(),
          request.choice(), Optional.of(parent), fork.update());
      final byte[] data = verify(parent);
      final int bytes = lastMessage(data).getBytes(StandardCharsets.UTF_8).length;
      request.counters().repositoryBytes(bytes);
      return ordinary.toBuilder().thread(Optional.of(new HarnessThread(child.id(), false))).build();
    } catch (final IOException | RuntimeException unavailable) {
      if (Thread.currentThread().isInterrupted()) {
        throw new AgentException("Repository setup interrupted.", unavailable);
      }
      request.counters().repositoryBytes(0);
      log.debug("Repository fork unavailable.", unavailable);
      return ordinary;
    }
  }

  RepositoryBaseline create(Path cwd, EngineChoice choice,
      Optional<RepositoryBaseline> parent, String text) throws IOException {
    final ProcessBuilder builder = cli.appServer(Optional.empty(), List.of(
        "-c", "project_doc_max_bytes=0", "-c", "skills.include_instructions=false",
        "-c", "mcp_servers={}", "--disable", "hooks", "--disable", "memories",
        "--disable", "plugins", "--disable", "apps"));
    final Process process = builder.directory(cwd.toFile())
        .redirectError(ProcessBuilder.Redirect.DISCARD).start();
    final JsonNode result;
    final Thread deadline = Thread.startVirtualThread(() -> {
      try {
        if (!process.waitFor(8, TimeUnit.SECONDS)) {
          CodexRun.stopProcessTree(process.toHandle());
        }
      } catch (final InterruptedException stopped) {
        Thread.currentThread().interrupt();
      }
    });
    try {
      result = new RepositorySession(process, json).create(cwd, choice, parent, text);
      process.getOutputStream().close();
      if (process.waitFor() != 0) {
        throw new IOException("Repository setup did not finish.");
      }
    } catch (final InterruptedException interrupted) {
      Thread.currentThread().interrupt();
      throw new IOException("Repository setup interrupted.", interrupted);
    } finally {
      deadline.interrupt();
      if (process.isAlive()) {
        CodexRun.stopProcessTree(process.toHandle());
      }
    }
    final JsonNode thread = result.get("thread");
    final UUID id = UUID.fromString(thread.path("id").asText());
    final Path path = Path.of(thread.path("path").asText());
    final byte[] data = read(path, id);
    final String last = new String(data, StandardCharsets.UTF_8).stripTrailing();
    final JsonNode item = json.readTree(last.substring(last.lastIndexOf('\n') + 1)).path("payload");
    if (!"user".equals(item.path("role").asText())
        || !text.equals(item.path("content").path(0).path("text").asText())) {
      throw new IOException("Missing repository message.");
    }
    return new RepositoryBaseline(id, path.toString(), digest(data), result.get("model").asText());
  }

  private String lastMessage(byte[] data) throws IOException {
    final String last = new String(data, StandardCharsets.UTF_8).stripTrailing();
    return json.readTree(last.substring(last.lastIndexOf('\n') + 1)).path("payload")
        .path("content").path(0).required("text").textValue();
  }

  private byte[] verify(RepositoryBaseline parent) throws IOException {
    final byte[] bytes = read(Path.of(parent.path()), parent.id());
    if (!parent.digest().equals(digest(bytes))) {
      throw new IOException("Repository conversation changed.");
    }
    return bytes;
  }

  private byte[] read(Path path, UUID id) throws IOException {
    if (!path.toRealPath().startsWith(home.resolve("sessions").toRealPath())
        || !path.getFileName().toString().endsWith("-" + id + ".jsonl")
        || Files.size(path) > 4000000) {
      throw new IOException("Invalid repository conversation.");
    }
    return Files.readAllBytes(path);
  }

  private static String digest(byte[] data) {
    try {
      return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(data));
    } catch (final NoSuchAlgorithmException impossible) {
      throw new IllegalStateException(impossible);
    }
  }
}
