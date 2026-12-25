package org.tubalabs.canai.app.board.registration;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import org.tubalabs.canai.app.runtime.CanaiRuntimeDirectory;
import org.tubalabs.canai.board.configuration.ConfigurationFiles;
import org.tubalabs.canai.board.investigation.InvestigationStore;
import org.tubalabs.canai.board.knowledge.usage.KnowledgeStatistics;
import org.tubalabs.canai.board.ticket.TicketFields;
import org.tubalabs.canai.board.ticket.persistence.files.TicketMigration;
import org.tubalabs.canai.board.ticket.template.TemplateSnapshot;
import org.tubalabs.canai.tools.RepositoryFiles;
import org.tubalabs.canai.tools.RepositoryYaml;

/** Offline preflight. No workers, registration imports, Git operations or configuration writes. */
public final class WorkflowVerification {
  private WorkflowVerification() {
  }

  public static void main(String[] args) throws IOException {
    if (args.length != 1 || args[0].isBlank()) {
      throw new IllegalArgumentException("Expected a Canai runtime directory.");
    }
    final CanaiRuntimeDirectory runtime = new CanaiRuntimeDirectory("", args[0]);
    final BoardBaseStore boards = new BoardBaseStore(runtime, RepositoryYaml.builder().build());
    final RepositoryFiles files = new RepositoryFiles(boards.directory());
    final List<BoardBaseDbo> registered = boards.list();
    if (registered.isEmpty()) {
      throw new IOException("No registered boards in " + boards.directory());
    }
    for (final BoardBaseDbo board : registered) {
      try {
        verify(files, boards.checkoutDirectory(board), boards.boardCheckoutDirectory(board));
      } catch (final IOException | RuntimeException failure) {
        throw new IOException("Cannot verify board " + board.id(), failure);
      }
    }
  }

  private static void verify(RepositoryFiles files, Path source, Path data) throws IOException {
    final ConfigurationFiles config = new ConfigurationFiles(data);
    config.requireFinished();
    config.receipt();
    new TicketMigration(data).run("verify");
    new KnowledgeStatistics(data).verify();
    new InvestigationStore(source).verify();
    new InvestigationStore(source.getParent(), true).verify();
    for (final Path path : files.entries(source.resolveSibling("ticket-templates"))) {
      if (!path.getFileName().toString().startsWith(".")) {
        final String id = path.getFileName().toString();
        TicketFields.uuid(id);
        files.requireDirectory(path);
        // Deleting a template removes the header and leaves the identity directory.
        if (files.entries(path).stream().allMatch(entry -> entry.endsWith(".tmp"))) {
          continue;
        }
        final TemplateSnapshot snapshot = new TemplateSnapshot(files, path);
        if (!snapshot.read().fields().id().toString().equals(id)) {
          throw new IOException("Invalid template identity at " + path);
        }
      }
    }
  }
}
