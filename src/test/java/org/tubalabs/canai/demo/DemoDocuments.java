package org.tubalabs.canai.demo;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;
import org.tubalabs.canai.integration.git.GitDocuments;
import org.tubalabs.canai.integration.git.GitRemote;
import org.tubalabs.canai.integration.git.GitSkills.Target;

final class DemoDocuments implements GitDocuments {
  private Snapshot snapshot = new Snapshot("a".repeat(40),
      Map.of("AGENTS.md", "Maintain product requirements in [Shop](Shop.md).",
          "Shop.md", "Buyers can cancel before dispatch.\nKeep the transaction in ShopService."),
      Map.of());

  @Override
  public synchronized Snapshot read(Target target) {
    return snapshot;
  }

  @Override
  public synchronized String publish(Target target, Snapshot reviewed, Map<String, String> edits,
      Supplier<GitRemote> writer) {
    if (!snapshot.equals(reviewed)) {
      throw new IllegalStateException("Changed demo revision.");
    }
    final Map<String, String> files = new HashMap<>(snapshot.files());
    files.putAll(edits);
    files.values().removeIf(String::isEmpty);
    snapshot = new Snapshot(UUID.randomUUID().toString(), files, Map.of());
    return snapshot.revision();
  }
}
