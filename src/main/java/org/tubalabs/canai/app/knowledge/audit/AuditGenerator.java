package org.tubalabs.canai.app.knowledge.audit;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.IntConsumer;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.util.FileSystemUtils;
import org.tubalabs.canai.app.board.data.BoardMemoryManager;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.app.runtime.CanaiRuntimeDirectory;
import org.tubalabs.canai.app.settings.BoardSettingsManager;
import org.tubalabs.canai.board.knowledge.KnowledgeVersion;
import org.tubalabs.canai.board.knowledge.audit.AuditEntry;
import org.tubalabs.canai.board.knowledge.audit.AuditFinding;
import org.tubalabs.canai.integration.ai.EngineChoice;
import org.tubalabs.canai.integration.git.DreamEvidence;
import org.tubalabs.canai.integration.git.GitInvestigation;

@Component
@RequiredArgsConstructor
final class AuditGenerator {
  static final int BATCH = 12;
  private static final ObjectMapper JSON = new ObjectMapper();
  private final BoardBaseService boards;
  private final BoardSettingsManager settings;
  private final BoardMemoryManager memories;
  private final GitInvestigation git;
  private final DreamEvidence evidence;
  private final AuditAgent agent;
  private final CanaiRuntimeDirectory runtime;

  record Plan(UUID id, KnowledgeVersion version, String branch, int limit, EngineChoice engine,
              Map<UUID, AuditEntry> entries) {
  }

  Plan prepare(BoardBaseDbo board) throws IOException {
    memories.requireEnabled(board);
    final KnowledgeVersion version = memories.current(board);
    final Map<UUID, AuditEntry> entries = AuditEntry.entries(version.snapshot());
    if (entries.isEmpty()) {
      throw new IllegalArgumentException("Add an approved product or a Lesson first.");
    }
    final String branch = settings.loadBranches(board).testingBranch()
        .orElseThrow(() -> new IllegalArgumentException("Choose a testing branch first."));
    return new Plan(UUID.randomUUID(), version, branch,
        settings.loadTicketDefaults(board).factLimit(), agent.engine(board), entries);
  }

  AuditRunDbo generate(BoardBaseDbo board, AuditStore store, Plan plan, IntConsumer progress)
      throws IOException {
    final Path source = boards.sourceCheckoutDirectory(board);
    final String commit = git.refresh(source, boards.remote(board), plan.branch());
    final AuditRunDbo report = new AuditRunDbo(plan.id(), Instant.now(), commit,
        plan.version().revision(), plan.limit());
    final Path workspace = Files.createDirectories(runtime.runs().resolve(board.id())
        .resolve("knowledge-audit").resolve(plan.id().toString()).resolve("workspace"));
    try {
      final Path reference = Files.createDirectory(workspace.resolve("reference"));
      evidence.reference(source, commit, reference);
      final List<AuditEntry> entries = plan.entries().values().stream()
          .sorted(Comparator.comparing(AuditEntry::category).thenComparing(AuditEntry::summary)
              .thenComparing(AuditEntry::id)).toList();
      JSON.writeValue(workspace.resolve("catalog.json").toFile(), entries);
      final AuditEvidence citations = new AuditEvidence(reference);
      for (int start = 0; start < entries.size(); start += BATCH) {
        memories.requireEnabled(board);
        final int end = Math.min(entries.size(), start + BATCH);
        final List<UUID> ids = entries.subList(start, end).stream().map(AuditEntry::id).toList();
        final List<AuditFinding> findings = agent.review(board, report, plan.engine(), workspace,
            ids);
        for (final AuditReviewDbo row : citations.validate(plan.id(), ids,
            plan.entries().keySet(), findings)) {
          store.save(row);
        }
        progress.accept(end);
      }
      return report;
    } finally {
      FileSystemUtils.deleteRecursively(workspace);
    }
  }
}
