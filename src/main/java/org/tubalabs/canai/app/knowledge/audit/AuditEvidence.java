package org.tubalabs.canai.app.knowledge.audit;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;
import org.tubalabs.canai.board.knowledge.audit.AuditFinding;

/** Resolve citations only through the trusted numbered Git export, never an agent path. */
final class AuditEvidence {
  private final Map<String, Path> sources = new HashMap<>();

  AuditEvidence(Path reference) throws IOException {
    for (final String line : Files.readAllLines(reference.resolve("index.tsv"))) {
      final String[] parts = line.split(" = ", 2);
      if (parts.length != 2 || !parts[0].matches("[0-9]+[.]txt")) {
        throw new IOException("Invalid source index.");
      }
      sources.put(parts[1], reference.resolve(parts[0]));
    }
  }

  List<AuditReviewDbo> validate(UUID report, List<UUID> batch, Set<UUID> catalog,
      List<AuditFinding> findings) throws IOException {
    final Set<UUID> remaining = new HashSet<>(batch);
    final List<AuditReviewDbo> rows = new ArrayList<>();
    for (final AuditFinding finding : findings) {
      if (!remaining.remove(finding.entry())
          || finding.mergeInto().filter(id -> !catalog.contains(id)).isPresent()) {
        throw new IllegalArgumentException("Unknown or repeated audit target.");
      }
      rows.add(new AuditReviewDbo(report, finding, excerpt(finding), Optional.empty(),
          Optional.empty()));
    }
    if (!remaining.isEmpty()) {
      throw new IllegalArgumentException("Incomplete audit coverage.");
    }
    return rows;
  }

  private String excerpt(AuditFinding finding) throws IOException {
    if (finding.path().isEmpty()) {
      return "";
    }
    final Path source = sources.get(finding.path());
    if (source == null || finding.line() < 1) {
      throw new IllegalArgumentException("Unknown audit citation.");
    }
    try (final Stream<String> lines = Files.lines(source)) {
      final String line = lines.skip(finding.line() - 1L).findFirst()
          .orElseThrow(() -> new IllegalArgumentException("Unknown source line.")).strip();
      return line.length() > 300 ? line.substring(0, 300) + "…" : line;
    }
  }
}
