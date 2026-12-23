package org.tubalabs.canai.board.investigation;

import java.io.IOException;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import lombok.RequiredArgsConstructor;

@RequiredArgsConstructor
final class InvestigationReferences {
  private final InvestigationFiles files;

  void stage(Path staging, UUID id, FirstContext context) throws IOException {
    files.writeText(staging.resolve("context.md"), context.text());
    for (final UUID target : context.investigations()) {
      files.save(staging.resolve("references").resolve(target.toString()).resolve("metadata.yml"),
          new InvestigationReferenceDbo(id, target));
    }
  }

  Set<UUID> targets(UUID id) throws IOException {
    final Set<UUID> targets = new HashSet<>();
    for (final Path dir : files.children(files.home(id).resolve("references"))) {
      final InvestigationReferenceDbo link = files.read(dir.resolve("metadata.yml"),
          InvestigationReferenceDbo.class);
      if (!id.equals(link.investigationId()) || id.equals(link.target())
          || !dir.getFileName().toString().equals(link.target().toString())) {
        throw new IOException("Invalid investigation reference.");
      }
      targets.add(link.target());
    }
    return Set.copyOf(targets);
  }
}
