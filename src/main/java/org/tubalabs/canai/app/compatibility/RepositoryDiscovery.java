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
import org.tubalabs.canai.app.runtime.CanaiRuntimeDirectory;
import org.tubalabs.canai.app.usage.Attempt;
import org.tubalabs.canai.integration.ai.Harness;
import org.tubalabs.canai.integration.ai.HarnessRegistry;
import org.tubalabs.canai.integration.ai.HarnessRequest;
import org.tubalabs.canai.integration.git.GitDocuments;
import org.tubalabs.canai.integration.git.GitDocuments.Tree;
import org.tubalabs.canai.integration.git.GitSkills.Target;
import org.tubalabs.canai.tools.RepositoryFiles;

@Component
@RequiredArgsConstructor
final class RepositoryDiscovery {
  private final HarnessRegistry harnesses;
  private final CanaiRuntimeDirectory runtime;
  private final HarnessRunManager runs;
  private final GitDocuments git;

  ReviewEvidence inspect(Inputs inputs, Target target, Tree tree, String knowledge,
      boolean migration) throws IOException {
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
    final String reply;
    try {
      reply = runs.converse(inputs.board(), harness, request, () -> {}, ignored -> {},
          Optional.of(knowledge), Attempt.interactive(inputs.board().id(), id, inputs.engine(),
              purpose, List.of())).response();
    } catch (final RuntimeException failure) {
      throw ReviewFailure.engine(failure);
    }
    try {
      return ReviewEvidence.verify(reply, git, target, tree, inputs.entries(), migration);
    } catch (final IOException | IllegalArgumentException | NullPointerException failure) {
      throw new ReviewFailure("Incomplete design response or invalid citations. Check Git and "
          + "Knowledge tool access and run again.", failure);
    }
  }
}
