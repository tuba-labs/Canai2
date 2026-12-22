package org.tubalabs.canai.app.compatibility;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.app.ai.HarnessRunManager;
import org.tubalabs.canai.app.compatibility.InstructionReview.Inputs;
import org.tubalabs.canai.app.restart.RestartAdmission;
import org.tubalabs.canai.app.restart.RestartAdmission.Permit;
import org.tubalabs.canai.app.restart.RestartPendingException;
import org.tubalabs.canai.app.runtime.CanaiRuntimeDirectory;
import org.tubalabs.canai.app.usage.Attempt;
import org.tubalabs.canai.integration.ai.Harness;
import org.tubalabs.canai.integration.ai.HarnessRegistry;
import org.tubalabs.canai.integration.ai.HarnessRequest;
import org.tubalabs.canai.integration.ai.HarnessRun;
import org.tubalabs.canai.integration.git.GitDocuments;
import org.tubalabs.canai.integration.git.GitDocuments.Tree;
import org.tubalabs.canai.integration.git.GitSkills.Target;
import org.tubalabs.canai.tools.RepositoryFiles;

@Component
@RequiredArgsConstructor
public final class RepositoryDiscovery {
  enum Mode {
    SCHEDULED, MANUAL, MIGRATION
  }

  private final RestartAdmission admission;
  private final HarnessRegistry harnesses;
  private final CanaiRuntimeDirectory runtime;
  private final HarnessRunManager runs;
  private final GitDocuments git;

  ReviewEvidence inspect(Inputs inputs, Target target, Tree tree, String knowledge,
      Mode mode) throws IOException {
    final boolean migration = mode == Mode.MIGRATION;
    final Harness harness = harnesses.find(inputs.engine().harness()).filter(Harness::enabled)
        .orElseThrow(() -> new ReviewFailure("Enable the board's design engine or select "
            + "another one in Board settings."));
    if (!harness.supportsBoardMcp()) {
      throw new ReviewFailure("Choose a design engine with read-only Git and Canai MCP access.");
    }
    final UUID id = UUID.randomUUID();
    final Path directory = runtime.runs().resolve(inputs.board().id()).resolve("instructions")
        .resolve(id.toString());
    new RepositoryFiles(runtime.path()).createDirectories(directory);
    final Path workspace = directory.resolve("repository");
    git.prepare(target, tree.revision(), workspace);
    final String purpose = migration ? "KNOWLEDGE_MIGRATION" : "INSTRUCTION_COMPATIBILITY";
    final HarnessRequest request = new HarnessRequest(inputs.engine(),
        DiscoveryPrompt.render(tree.revision(), knowledge, migration), workspace, directory,
        HarnessRequest.Access.READ_ONLY);
    final Attempt attempt = Attempt.interactive(inputs.board().id(), id, inputs.engine(),
        purpose, List.of());
    final String reply;
    // Only scheduled AI work can yield during restart. Let Git and manual reviews finish.
    try (final Permit ignored = mode == Mode.SCHEDULED ? admission.interruptibleBackground()
        : null) {
      reply = ask(inputs, harness, request, knowledge, attempt);
    } catch (final RestartPendingException restart) {
      throw restart;
    } catch (final RuntimeException failure) {
      if (mode == Mode.SCHEDULED && Thread.currentThread().isInterrupted()) {
        throw new RestartPendingException(failure);
      }
      throw ReviewFailure.engine(failure);
    }
    try {
      return ReviewEvidence.verify(reply, git, target, tree, inputs.entries(), migration);
    } catch (final IOException | IllegalArgumentException | NullPointerException failure) {
      throw new ReviewFailure("Incomplete design response or invalid citations. Check Git and "
          + "Knowledge tool access and run again.", failure);
    }
  }

  private String ask(Inputs inputs, Harness harness, HarnessRequest request, String knowledge,
      Attempt attempt) {
    final HarnessRun run = runs.startConversation(inputs.board(), harness, request,
        Optional.of(knowledge), attempt);
    try {
      return HarnessRun.await(run, harness.runTimeout()).response();
    } catch (final RuntimeException failure) {
      runs.cancel(run);
      throw failure;
    }
  }
}
