package org.tubalabs.canai.demo;

import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.TimeUnit;
import org.tubalabs.canai.integration.ai.AIModel;
import org.tubalabs.canai.integration.ai.EngineChoice;
import org.tubalabs.canai.integration.ai.Harness;
import org.tubalabs.canai.integration.ai.HarnessProgress;
import org.tubalabs.canai.integration.ai.HarnessRequest;
import org.tubalabs.canai.integration.ai.HarnessRequest.Access;
import org.tubalabs.canai.integration.ai.HarnessResult;
import org.tubalabs.canai.integration.ai.HarnessRun;
import org.tubalabs.canai.integration.ai.TokenCost;

/** Supplies deterministic demo replies without starting an external process. */
final class UiDemoHarness implements Harness {
  static final EngineChoice ENGINE = new EngineChoice("demo", new AIModel("fixture"), null);
  private static final String REWRITE = """
      {
        "title": "Restore the board filter after reload",
        "text": "Restore the selected filter when the board is reopened.",
        "designEngine": {"harness": "demo", "model": "fixture", "effort": null},
        "implementationEngine": {"harness": "demo", "model": "fixture", "effort": null},
        "categories": ["Board"],
        "proposedTestableGoals": ["Reload the board and check that the filter remains selected."]
      }
      """;
  private static final String CANCELLATION = """
      {
        "outcome": "canceled",
        "summary": "Demo cleanup verified that the ticket branch is absent locally and remotely.",
        "revertedCommits": [],
        "localBranch": "absent",
        "remoteBranch": "absent"
      }
      """;

  @Override
  public String id() {
    return ENGINE.harness();
  }

  @Override
  public String name() {
    return "UI demo harness";
  }

  @Override
  public boolean enabled() {
    return true;
  }

  @Override
  public List<EngineChoice> supportedChoices() {
    return List.of(ENGINE);
  }

  @Override
  public Optional<TokenCost> cost(EngineChoice engineChoice) {
    return Optional.empty();
  }

  @Override
  public HarnessRun start(HarnessRequest request) {
    if (request.thread().isPresent() || request.prompt().contains("reply (investigation-v1)")) {
      request.progress().accept(new HarnessProgress(OptionalInt.empty(), "Checking the board"));
      return new DemoRun(CompletableFuture.supplyAsync(() -> investigation(request),
          CompletableFuture.delayedExecutor(1200, TimeUnit.MILLISECONDS)));
    }
    if (request.access() == Access.REPOSITORY_CLEANUP) {
      return new DemoRun(CompletableFuture.supplyAsync(() -> result(CANCELLATION),
          CompletableFuture.delayedExecutor(750, TimeUnit.MILLISECONDS)));
    }
    request.progress().accept(new HarnessProgress(OptionalInt.empty(), "Reading the draft"));
    return new DemoRun(CompletableFuture.runAsync(
        () -> request.progress().accept(new HarnessProgress(OptionalInt.of(60), "Checking goals")),
        CompletableFuture.delayedExecutor(750, TimeUnit.MILLISECONDS)).thenApplyAsync(
            ignored -> result(REWRITE), CompletableFuture.delayedExecutor(1, TimeUnit.SECONDS)));
  }

  @Override
  public boolean supportsRepositoryCleanup() {
    return true;
  }

  private static HarnessResult investigation(HarnessRequest request) {
    final boolean fork = request.thread().isPresent() && request.thread().get().fork();
    final String message = fork ? "{\"tickets\":[" + REWRITE.strip().replaceFirst("}$",
        ", \"attachmentIds\":[], \"dependsOn\":[]}") + "]}" : """
        {"answer":"**Board filters** can remember the last selection.\\n\\n```mermaid\\nflowchart LR\\n A[Select] --> B[Save] --> C[Restore]\\n```"}
        """;
    final UUID thread = fork ? UUID.randomUUID() : request.thread()
        .map(value -> value.id()).orElseGet(UUID::randomUUID);
    return new HarnessResult(message, Optional.of(ENGINE), Optional.empty(), Optional.of(thread));
  }

  private static HarnessResult result(String message) {
    return new HarnessResult(message, Optional.of(ENGINE), Optional.empty());
  }

  @Override
  public boolean synAck() {
    return true;
  }

  private record DemoRun(CompletableFuture<HarnessResult> result) implements HarnessRun {
    @Override
    public CompletionStage<HarnessResult> completion() {
      return result;
    }

    @Override
    public void cancel() {
      result.cancel(false);
    }
  }
}
