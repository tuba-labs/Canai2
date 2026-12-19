package org.tubalabs.canai.board.investigation;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import lombok.RequiredArgsConstructor;

@RequiredArgsConstructor
final class PromotionReceipts {
  private final InvestigationFiles files;

  List<PromotionDbo> list(TurnDbo turn) throws IOException {
    final List<PromotionDbo> results = new ArrayList<>();
    for (final Path dir : files.children(files.turn(turn).resolve("promotions"))) {
      final PromotionDbo receipt = files.read(dir.resolve("metadata.yml"), PromotionDbo.class);
      if (!receipt.turnId().equals(turn.id())
          || !receipt.id().toString().equals(dir.getFileName().toString())) {
        throw new IOException("Invalid ticket receipt.");
      }
      results.add(receipt);
    }
    return List.copyOf(results);
  }

  void save(TurnDbo turn, PromotionDbo receipt) throws IOException {
    final Path parent = files.turn(turn).resolve("promotions");
    final Path dir = parent.resolve(receipt.id().toString());
    if (files.directory(dir)) {
      files.save(dir.resolve("metadata.yml"), receipt);
      return;
    }
    files.createDirectories(parent);
    final Path stage = Files.createTempDirectory(parent, ".publishing-");
    files.save(stage.resolve("metadata.yml"), receipt);
    Files.move(stage, dir);
  }
}
