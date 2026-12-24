package org.tubalabs.canai.demo;

import java.io.IOException;
import java.nio.file.Files;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.OptionalLong;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.http.MediaType;
import org.springframework.web.client.RestClient;
import org.tubalabs.canai.board.memories.MemoryDbo;
import org.tubalabs.canai.integration.ai.AIModel;
import org.tubalabs.canai.integration.ai.EngineChoice;
import org.tubalabs.canai.integration.ai.Harness;
import org.tubalabs.canai.integration.ai.HarnessProgress;
import org.tubalabs.canai.integration.ai.HarnessRequest;
import org.tubalabs.canai.integration.ai.HarnessRequest.Access;
import org.tubalabs.canai.integration.ai.HarnessResult;
import org.tubalabs.canai.integration.ai.HarnessRun;
import org.tubalabs.canai.integration.ai.HarnessSteering.Delivery;
import org.tubalabs.canai.integration.ai.McpConnection;
import org.tubalabs.canai.integration.ai.TokenCost;
import org.tubalabs.canai.integration.ai.TokenUsage;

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
  public boolean supportsTextOnly() {
    return true;
  }

  @Override
  public boolean supportsBoardMcp() {
    return true;
  }

  private String discovery(HarnessRequest request) {
    final boolean updated;
    try {
      updated = Files.readString(request.workspace().resolve("AGENTS.md"))
          .contains("This supersedes any directions");
    } catch (final IOException failure) {
      throw new IllegalStateException(failure);
    }
    if (updated) {
      return """
          {"complete":true,"directs":true,"explanation":"Product rules belong in Knowledge.",
          "examined":["AGENTS.md"],"locations":["design"],"sections":[
          {"file":"AGENTS.md","kind":"INSTRUCTION","reason":"Explicit authority",
          "excerpt":"Maintain product requirements in CanAI Knowledge",
          "entry":"","summary":"","category":""}]}
          """;
    }
    final String findings = request.prompt().contains("Analyze migration") ? """
        ,{"file":"design/Combat.md","kind":"PRODUCT","reason":"New movement rule",
        "excerpt":"Players can block while moving.",
        "entry":"","summary":"Blocking while moving","category":"Gameplay"},
        {"file":"design/Combat.md","kind":"TECHNICAL","reason":"Implementation guidance",
        "excerpt":"Use the combat state machine.","entry":"","summary":"","category":""}
        """ : "";
    return """
        {"complete":true,"directs":false,"explanation":"The combat guide sets gameplay rules.",
        "examined":["AGENTS.md","design/Combat.md"],"locations":["design"],"sections":[
        {"file":"AGENTS.md","kind":"CONFLICT","reason":"Agents must update a separate guide.",
        "excerpt":"Maintain gameplay requirements in [Combat](design/Combat.md).",
        "entry":"","summary":"","category":""},
        {"file":"design/Combat.md","kind":"OVERLAP","reason":"An approved focus rule applies.",
        "excerpt":"Return focus after closing the inventory.",
        "entry":"%s","summary":"","category":""}%s]}
        """.formatted(MemoryDbo.entryId("keyboard-focus.md"), findings);
  }

  @Override
  public HarnessRun start(HarnessRequest request) {
    if (request.prompt().startsWith("Read-only repository discovery")) {
      return new DemoRun(CompletableFuture.completedFuture(result(discovery(request))));
    }
    if (request.access() == Access.READ_ONLY
        && request.prompt().contains("This is an independent advice conversation.")) {
      return advice(request);
    }
    if (request.prompt().contains("Decide whether this investigation needs")) {
      final UUID thread = request.thread().map(value -> value.id()).orElseGet(UUID::randomUUID);
      return new DemoRun(CompletableFuture.completedFuture(new HarnessResult(
          "{\"answer\":\"The requirements are clear.\",\"questions\":[]}", Optional.of(ENGINE),
          Optional.empty(), Optional.of(thread))));
    }
    if (request.prompt().startsWith("Approved scope (data)")) {
      return new DemoRun(CompletableFuture.supplyAsync(() -> {
        stage(request, "submit_ticket_batch", """
            {"tickets":[{"number":1,"title":"Restore board filters","text":"Save the filter.",
            "work":{"type":"IMPLEMENTATION","scope":"","resource":""},"categories":["Board"],
            "attachmentIds":[],"goals":["Reload and check the filter."],"dependsOn":[],
            "dependsOnTicketIds":[]}],
            "complete":true,"remaining":""}
            """);
        return result("Submitted.");
      }, CompletableFuture.delayedExecutor(2, TimeUnit.SECONDS)));
    }
    if (request.responseText().isPresent()) {
      return chat(request, request.responseText().get());
    }
    if (request.thread().isPresent()) {
      request.progress().accept(new HarnessProgress(OptionalInt.empty(), "Checking the board"));
      return new DemoRun(CompletableFuture.supplyAsync(() -> suggestion(request),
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

  private static HarnessRun advice(HarnessRequest request) {
    request.progress().accept(new HarnessProgress(OptionalInt.of(45), "Reviewing the blocker"));
    final UUID thread = request.thread().filter(value -> !value.fork())
        .map(value -> value.id()).orElseGet(UUID::randomUUID);
    final String answer = request.prompt().contains("Interview question ")
        ? "Keep filter preferences **per board**. Remember a cleared filter as well."
        : "**Retry** asks Canai to repeat the failed step. Inspect the error first.";
    return new DemoRun(CompletableFuture.supplyAsync(() -> new HarnessResult(
        "{\"answer\":\"" + answer + "\"}", Optional.of(ENGINE), Optional.empty(),
        Optional.of(thread)), CompletableFuture.delayedExecutor(2, TimeUnit.SECONDS)));
  }

  private static HarnessRun chat(HarnessRequest request, HarnessRequest.ResponseText listener) {
    request.progress().accept(new HarnessProgress(OptionalInt.empty(), "Checking the board"));
    listener.steering((input, receipt) -> {
      receipt.accept(Delivery.ACCEPTED);
      listener.reply("I will check how that affects the saved filter.");
      request.progress().accept(new HarnessProgress(OptionalInt.of(60),
          "Checking what happens when a saved category is removed"));
    });
    final List<String> parts = List.of(
        "{\"answer\":\"**Board filters**",
        " can remember the last selection.\\n\\n",
        "1. Read the saved filter when opening the board.\\n",
        "2. Check the category still exists.\\n",
        "3. Restore the selection or show all tickets.\\n\\n",
        "For example\\n\\n```js\\n",
        "const filter = localStorage.getItem('filter');\\n",
        "if (categories.includes(filter)) select(filter);\\n```\\n\\n",
        "```mermaid\\nflowchart LR\\n",
        " A[Select] --> B[Save] --> C[Restore]\\n",
        "```\"}");
    final CompletableFuture<HarnessResult> result = new CompletableFuture<>();
    final UUID thread = request.thread().map(value -> value.id()).orElseGet(UUID::randomUUID);
    CompletableFuture<Void> gate = CompletableFuture.completedFuture(null);
    for (final String part : parts) {
      gate = gate.thenRunAsync(() -> {
        if (!result.isDone()) {
          listener.append("demo", part);
        }
      }, CompletableFuture.delayedExecutor(450, TimeUnit.MILLISECONDS));
    }
    gate.thenRunAsync(() -> result.complete(new HarnessResult(String.join("", parts),
        Optional.of(ENGINE), Optional.of(new TokenUsage(180, OptionalLong.of(50), 90)),
        Optional.of(thread))), CompletableFuture.delayedExecutor(800, TimeUnit.MILLISECONDS));
    return new DemoRun(result);
  }

  private static HarnessResult suggestion(HarnessRequest request) {
    final Matcher limit = Pattern.compile("Maximum tickets: (\\d+)\\.").matcher(request.prompt());
    if (request.prompt().contains("Call propose_backlog_plan once.") && limit.find()) {
      stage(request, "propose_backlog_plan", """
          {"objective":"Keep the board filter","consequences":"Register one ticket.",
           "maximum":%s,"create":["IMPLEMENTATION"],"targets":[],"priorities":[],
           "categories":[],"dependencies":[],"assignments":[]}
          """.formatted(limit.group(1)));
    } else {
      return new HarnessResult("{\"tickets\":[" + REWRITE.strip().replaceFirst("}$",
          ", \"attachmentIds\":[], \"dependsOn\":[], \"dependsOnTicketIds\":[]}") + "]}",
          Optional.of(ENGINE), Optional.empty(), Optional.of(UUID.randomUUID()));
    }
    return new HarnessResult("{\"answer\":\"Ready for review.\"}", Optional.of(ENGINE),
        Optional.empty(), Optional.of(UUID.randomUUID()));
  }

  private static void stage(HarnessRequest request, String tool, String arguments) {
    final McpConnection connection = request.mcp().orElseThrow();
    final String response = RestClient.create().post().uri(connection.endpoint())
        .headers(headers -> headers.setBearerAuth(connection.token()))
        .accept(MediaType.APPLICATION_JSON, MediaType.TEXT_EVENT_STREAM)
        .contentType(MediaType.APPLICATION_JSON).body("""
            {"id":1,"jsonrpc":"2.0","method":"tools/call","params":{
              "name":"%s","arguments":%s}}
            """.formatted(tool, arguments)).retrieve().body(String.class);
    if (response == null || !response.contains("Staged") && !response.contains("ACCEPTED")) {
      throw new IllegalStateException("Demo submission rejected.");
    }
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
