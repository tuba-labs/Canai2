package org.tubalabs.canai.app.knowledge.audit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.tubalabs.canai.board.knowledge.audit.AuditFinding;
import org.tubalabs.canai.board.knowledge.audit.AuditFinding.Action;
import org.tubalabs.canai.board.knowledge.audit.AuditFinding.Role;
import org.tubalabs.canai.board.knowledge.audit.AuditFinding.Verdict;

class AuditEvidenceTest {
  private final UUID report = UUID.randomUUID();
  private final UUID entry = UUID.randomUUID();
  private final UUID destination = UUID.randomUUID();

  @Test
  void requiresCompleteCoverageAndExtractsTheCitedLineFromTheExport(@TempDir Path root)
      throws IOException {
    Files.writeString(root.resolve("index.tsv"), "1.txt = src/filter.js\n");
    Files.writeString(root.resolve("1.txt"), "// filter\n  restore();\n");
    final AuditEvidence evidence = new AuditEvidence(root);
    final AuditFinding valid = finding("src/filter.js", 2, destination);
    final Set<UUID> entries = Set.of(entry, destination);
    assertThat(evidence.validate(report, List.of(entry), entries, List.of(valid)))
        .singleElement().extracting(AuditReviewDbo::excerpt).isEqualTo("restore();");
    assertThatThrownBy(() -> evidence.validate(report, List.of(entry, destination), entries,
        List.of(valid))).isInstanceOf(IllegalArgumentException.class);
    for (final List<AuditFinding> invalid : List.of(List.of(valid, valid),
        List.of(finding("src/filter.js", 3, destination)),
        List.of(finding("../filter.js", 1, destination)),
        List.of(finding("src/filter.js", 1, UUID.randomUUID())))) {
      assertThatThrownBy(() -> evidence.validate(report, List.of(entry), entries, invalid))
          .isInstanceOf(IllegalArgumentException.class);
    }
  }

  private AuditFinding finding(String path, int line, UUID target) {
    return new AuditFinding(entry, Action.MERGE, Role.PRODUCT, Verdict.PARTIAL,
        "Duplicate", path, line, "Merged text", Optional.of(target));
  }
}
