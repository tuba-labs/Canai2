package org.tubalabs.canai.app.agent;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Stream;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.work.TicketLeaseDbo.ChildProcess;

final class RunStore {
  private final Path root;
  private final Map<UUID, RunReceiptDbo> pending = new HashMap<>();

  RunStore(Path root) {
    this.root = root;
    try (final Stream<Path> directories = Files.list(root)) {
      directories.filter(path -> !Files.exists(path.resolve("recorded")))
          .filter(path -> Files.exists(path.resolve("receipt.json")))
          .map(RunStore::receipt).forEach(run -> pending.put(run.id(), run));
    } catch (final IOException failure) {
      throw new UncheckedIOException(failure);
    }
  }

  RunReceiptDbo reserve(RunSubmission request) throws IOException {
    final UUID id = request.id();
    final String fingerprint = fingerprint(request);
    final Path directory = root.resolve(id.toString());
    if (Files.exists(directory)) {
      final RunReceiptDbo existing = receipt(directory);
      if (!existing.fingerprint().equals(fingerprint)) {
        throw new IllegalArgumentException("Run ID already used for another request.");
      }
      return existing;
    }
    final RunReceiptDbo receipt = new RunReceiptDbo(id, request.board().id(),
        request.request().ticketId(), fingerprint, Instant.now().plus(request.timeout()));
    Files.createDirectory(directory);
    save(directory.resolve("receipt.json"), receipt);
    pending.put(id, receipt);
    return receipt;
  }

  private static String fingerprint(RunSubmission request) {
    try {
      return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
          .digest(AgentJson.encode(request).getBytes(StandardCharsets.UTF_8)));
    } catch (final NoSuchAlgorithmException impossible) {
      throw new IllegalStateException(impossible);
    }
  }

  List<RunReceiptDbo> pending() {
    return List.copyOf(pending.values());
  }

  void track(RunReceiptDbo receipt, ProcessHandle child) throws IOException {
    save(root.resolve(receipt.id().toString()).resolve("process.json"),
        ChildProcess.of(child, receipt.deadline()));
  }

  void confirmStopped(UUID id, String board, TicketId ticket) throws IOException {
    final Path directory = root.resolve(id.toString());
    final Path identity = directory.resolve("process.json");
    if (Files.exists(identity)
        && AgentJson.decode(Files.readString(identity), ChildProcess.class).alive()) {
      throw new IllegalStateException("Original harness process still alive.");
    }
    if (Files.exists(directory.resolve("recorded")) || read(id).isPresent()) {
      throw new IllegalStateException("Run already completed.");
    }
    final RunReceiptDbo receipt;
    if (!pending.containsKey(id)) {
      // The application may have reserved an exchange before its submission reached us.
      Files.createDirectories(directory);
      receipt = new RunReceiptDbo(id, board, ticket, "abandoned", Instant.now());
      save(directory.resolve("receipt.json"), receipt);
      pending.put(id, receipt);
    } else {
      receipt = pending.get(id);
      if (!receipt.board().equals(board) || !receipt.ticket().equals(ticket)) {
        throw new IllegalArgumentException("Wrong board or ticket.");
      }
    }
    complete(RunSnapshot.abandoned(id, receipt.deadline()));
  }

  private static RunReceiptDbo receipt(Path path) {
    try {
      return AgentJson.decode(Files.readString(path.resolve("receipt.json")), RunReceiptDbo.class);
    } catch (final IOException failure) {
      throw new UncheckedIOException(failure);
    }
  }

  boolean reserved(UUID id) {
    return Files.exists(root.resolve(id.toString()));
  }

  Optional<RunSnapshot> read(UUID id) throws IOException {
    final Path directory = root.resolve(id.toString());
    final Path file = directory.resolve("result.json");
    return Files.exists(file) && !Files.exists(directory.resolve("recorded"))
        ? Optional.of(AgentJson.decode(Files.readString(file), RunSnapshot.class)) : Optional.empty();
  }

  void complete(RunSnapshot result) throws IOException {
    save(root.resolve(result.id().toString()).resolve("result.json"), result);
  }

  void acknowledge(UUID id) throws IOException {
    final Path directory = root.resolve(id.toString());
    if (!Files.exists(directory.resolve("recorded"))) {
      if (!Files.exists(directory.resolve("result.json"))) {
        throw new IllegalStateException("No terminal result.");
      }
      Files.createFile(directory.resolve("recorded"));
    }
    pending.remove(id);
    Files.deleteIfExists(directory.resolve("result.json"));
  }

  private static void save(Path file, Object value) throws IOException {
    final Path staging = Files.createTempFile(file.getParent(), "saving", ".tmp");
    try {
      Files.writeString(staging, AgentJson.encode(value));
      Files.move(staging, file, StandardCopyOption.ATOMIC_MOVE);
    } finally {
      Files.deleteIfExists(staging);
    }
  }
}
