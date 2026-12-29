package org.tubalabs.canai.integration.ai.codex;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.RETURNS_SELF;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.io.OutputStream;
import java.io.StringReader;
import java.io.StringWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.UUID;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.tubalabs.canai.integration.ai.AIEffort;
import org.tubalabs.canai.integration.ai.AIModel;
import org.tubalabs.canai.integration.ai.AgentException;
import org.tubalabs.canai.integration.ai.ContextUsage;
import org.tubalabs.canai.integration.ai.EngineChoice;
import org.tubalabs.canai.integration.ai.ForkUnavailableException;
import org.tubalabs.canai.integration.ai.HarnessRequest;
import org.tubalabs.canai.integration.ai.HarnessResult;
import org.tubalabs.canai.integration.ai.HarnessRun;
import org.tubalabs.canai.integration.ai.HarnessSteering;
import org.tubalabs.canai.integration.ai.HarnessSteering.Delivery;
import org.tubalabs.canai.integration.ai.HarnessThread;
import org.tubalabs.canai.integration.ai.TokenUsage;
import org.tubalabs.canai.integration.ai.ToolApproval;

class CodexServerRunTest {
  private static final UUID THREAD = UUID.fromString(FixtureServer.THREAD);
  private final ObjectMapper json = new ObjectMapper();
  private final CodexCli cli = mock(CodexCli.class);
  private ProcessBuilder scripted;
  private final CodexHarness harness = new CodexHarness(cli, json, mock(CodexModelCatalog.class),
      (command, leave) -> command == scripted ? command.start()
          : CodexLauncher.system().start(command, leave));
  private final List<String> deltas = new CopyOnWriteArrayList<>();
  private final List<String> progress = new CopyOnWriteArrayList<>();
  @TempDir
  Path root;
  private HarnessRequest request;
  private Path response;
  private final CompletableFuture<HarnessSteering> input = new CompletableFuture<>();
  private final List<String> replies = new CopyOnWriteArrayList<>();
  private final List<ToolApproval> approved = new CopyOnWriteArrayList<>();
  private final CompletableFuture<ToolApproval.Decision> commands = new CompletableFuture<>();
  private final StringWriter sent = new StringWriter();

  private HarnessRun start(String mode, Optional<UUID> thread) throws Exception {
    final EngineChoice choice = new EngineChoice("codex", new AIModel("fixture"),
        AIEffort.EXTRA_HIGH);
    request = new HarnessRequest(choice, "Follow up\né", root, root.resolve("logs"),
        HarnessRequest.Access.READ_ONLY, update -> progress.add(update.message()),
        thread.map(id -> new HarnessThread(id, mode.startsWith("server-fork"))),
        Optional.of(new HarnessRequest.ResponseText() {
          @Override
          public boolean interactiveMcp() {
            return "server-mcp".equals(mode) || interactiveCommands();
          }

          @Override
          public boolean interactiveCommands() {
            return "server-commands".equals(mode);
          }

          @Override
          public void approvals(List<ToolApproval> pending, ToolApproval.Decision decision) {
            if (!pending.isEmpty()) {
              final ToolApproval prompt = pending.getFirst();
              approved.add(prompt);
              if (interactiveCommands()) {
                commands.complete(decision);
                return;
              }
              assertThat(decision.respond(prompt.id(), approved.size() != 2)).isTrue();
              assertThat(decision.respond(prompt.id(), true)).isFalse();
            }
          }

          @Override
          public void append(String id, String delta) {
            deltas.add(id + ":" + delta);
          }

          @Override
          public void steering(HarnessSteering steering) {
            input.complete(steering);
          }

          @Override
          public void reply(String text) {
            replies.add(text);
          }
        }));
    if (mode.equals("server-write-steer")) {
      request = request.toBuilder().workspace(root.resolve("workspace"))
          .access(HarnessRequest.Access.WORKSPACE_WRITE)
          .operation(HarnessRequest.Operation.IMPLEMENTATION).build();
      Files.createDirectory(request.workspace());
    }
    response = request.runDirectory().resolve("response.txt");
    final ProcessBuilder command = server(mode);
    when(cli.appServer()).thenReturn(command);
    when(cli.implementationServer(eq(request), anyList())).thenReturn(command);
    when(cli.process(eq(request), eq(response), anyList()))
        .thenReturn(FixtureCodex.command("complete", response));
    return harness.start(request);
  }

  private ProcessBuilder server(String mode) throws IOException, InterruptedException {
    final String initialized = "{\"id\":1,\"result\":{}}\n";
    final String opened = initialized + """
        {"id":42,"result":{"thread":{"id":"other"}}}
        {"id":2,"result":{"approvalPolicy":"never","sandbox":{"type":"readOnly"},\
        "thread":{"id":"%s"}}}
        """.formatted(THREAD);
    final String transcript = switch (mode) {
      case "server-fork-missing" -> initialized
          + "{\"id\":2,\"error\":{\"code\":-32602,\"message\":\"thread not found\"}}\n";
      case "server-unsupported" -> initialized + "{\"id\":2,\"error\":{\"code\":-32601}}\n";
      case "server-reject" -> opened + "{\"id\":3,\"error\":{\"code\":-32601}}\n";
      case "server-disconnect", "server-fork-disconnect", "server-mismatch" -> opened;
      case "server-fork" -> request.thread().orElseThrow().id().equals(THREAD) ? opened : null;
      default -> null;
    };
    if (transcript == null) {
      return FixtureCodex.command(mode, request.runDirectory());
    }
    final Process child = mock(Process.class);
    when(child.inputReader(UTF_8)).thenReturn(new BufferedReader(new StringReader(transcript)));
    when(child.outputWriter(UTF_8)).thenReturn(new BufferedWriter(sent));
    when(child.getOutputStream()).thenReturn(OutputStream.nullOutputStream());
    when(child.waitFor(anyLong(), eq(TimeUnit.MILLISECONDS))).thenReturn(true);
    when(child.onExit()).thenReturn(CompletableFuture.completedFuture(child));
    final ProcessBuilder server = mock(ProcessBuilder.class, RETURNS_SELF);
    when(server.command()).thenReturn(List.of("fixture"));
    scripted = server;
    when(server.start()).thenReturn(child);
    return server;
  }

  @Test
  void onlyLiveConfirmationsCanReplyAndNoApprovalToolsStaySilent() throws Exception {
    final CodexStdio rpc = mock(CodexStdio.class);
    final HarnessRequest.ResponseText listener = mock(HarnessRequest.ResponseText.class);
    final CodexExchange pending = new CodexExchange(rpc, CodexInteraction.local(listener, false),
        THREAD, "current");
    final JsonNode started = json.readTree("""
        {"method":"item/started","params":{"threadId":"%s","turnId":"current",
        "item":{"type":"mcpToolCall","id":"sync","server":"notes","tool":"add"}}}
        """.formatted(THREAD));
    pending.observe(started);
    verifyNoInteractions(rpc, listener);
    final String form = """
        {"id":55,"method":"mcpServer/elicitation/request","params":{"threadId":"%s",
        "serverName":"notes","mode":"form","message":"Save draft?",
        "requestedSchema":{"type":"object","properties":{"confirm":{"type":"boolean"}}}}}
        """.formatted(THREAD);
    assertThat(pending.request(json.readTree(form.replace("boolean", "string")))).isFalse();
    assertThat(pending.request(json.readTree(form.replace("confirm", "password")))).isFalse();
    assertThat(pending.request(json.readTree(form.replace("form", "url")))).isFalse();
    assertThat(pending.request(json.readTree(form.replace("notes", "other")))).isFalse();
    assertThat(pending.request(json.readTree(form))).isTrue();
    final ArgumentCaptor<ToolApproval.Decision> handler =
        ArgumentCaptor.forClass(ToolApproval.Decision.class);
    final ArgumentCaptor<List<ToolApproval>> prompts = ArgumentCaptor.captor();
    verify(listener).approvals(prompts.capture(), handler.capture());
    final ToolApproval prompt = prompts.getValue().getFirst();
    assertThat(prompt.tool()).isEqualTo("notes · add");
    pending.observe(json.readTree("""
        {"method":"serverRequest/resolved","params":{"threadId":"%s","requestId":55}}
        """.formatted(THREAD)));
    verify(listener).approvals(eq(List.of()), any());
    assertThat(handler.getValue().respond(prompt.id(), true)).isFalse();
    verifyNoInteractions(rpc);
    pending.close();
  }

  @Test
  void readOnlyInspectionAndOneStudioLaunchWithoutMcpOrYolo() throws Exception {
    final HarnessRun run = start("server-commands", Optional.empty());
    try {
      final ToolApproval.Decision decide = commands.get(8, TimeUnit.SECONDS);
      assertThat(request.mcp()).isEmpty();
      final Path executions = root.resolve("logs/executions");
      assertThat(Files.readAllLines(executions)).containsExactly("git status");
      final ToolApproval first = approved.getFirst();
      assertThat(first.command()).isEqualTo(new ToolApproval.Command(FixtureServer.STUDIO,
          "C:/Demo"));
      assertThat(first.action()).contains("Launch Studio", "opens a process");
      assertThat(first.toString()).doesNotContain("private summary");
      assertThat(decide.respond(first.id(), true)).isTrue();
      await().until(() -> approved.size() == 2);
      final ToolApproval second = approved.getLast();
      assertThat(second.id()).isNotEqualTo(first.id());
      assertThat(second.command()).isEqualTo(first.command());
      assertThat(decide.respond(first.id(), true)).isFalse();
      assertThat(decide.respond(second.id(), false)).isTrue();
      assertThat(HarnessRun.await(run, Duration.ofSeconds(8)).response())
          .contains("Launch attempted once. Repeat declined. Place contents unverified.");
      assertThat(approved).hasSize(2);
      assertThat(Files.readAllLines(executions)).containsExactly("git status",
          FixtureServer.STUDIO + " @ C:/Demo");
      final List<String> requests = Files.readAllLines(root.resolve("logs/requests"));
      assertThat(requests).hasSize(7);
      for (final String line : requests.subList(2, 4)) {
        final JsonNode params = json.readTree(line).path("params");
        assertThat(params.path("approvalsReviewer").asText()).isEqualTo("user");
        assertThat(params.at("/approvalPolicy/granular")).isEqualTo(json.readTree("""
            {"sandbox_approval":true,"rules":true,"request_permissions":false,
            "skill_approval":false,"mcp_elicitations":true}
            """));
      }
      assertThat(json.readTree(requests.get(2)).at("/params/sandbox").asText())
          .isEqualTo("read-only");
      assertThat(json.readTree(requests.get(3)).at("/params/sandboxPolicy")).isEqualTo(
          json.readTree("{\"type\":\"readOnly\",\"networkAccess\":false}"));
      final String decisions = String.join(",", requests.subList(4, 7));
      assertThat(json.readTree("[" + decisions + "]")).isEqualTo(json.readTree("""
          [{"id":41,"result":{"decision":"accept"}},
           {"id":42,"result":{"decision":"decline"}},
           {"id":43,"result":{"decision":"decline"}}]
          """));
      assertThat(Files.readString(root.resolve("logs/stdout.jsonl")))
          .doesNotContain("Studio", "private summary", "C:/Demo");
    } finally {
      if (!run.completion().toCompletableFuture().isDone()) {
        run.cancel();
      }
    }
  }

  @Test
  void scopedMcpDecisionsContinueOneReadOnlyTurn() throws Exception {
    final HarnessRun run = start("server-mcp", Optional.empty());
    assertThat(HarnessRun.await(run, Duration.ofSeconds(8)).response()).contains("final");
    assertThat(approved).extracting(ToolApproval::tool)
        .containsExactly("ElevenLabs · generate", "calendar", "ElevenLabs · generate");
    assertThat(approved.getLast().cost()).isEqualTo("3 credits");
    assertThat(approved.getLast().toString()).doesNotContain("private");
    assertThat(approved.getFirst().action()).isEqualTo("Generate one chant?");
    assertThat(approved.getFirst().cost()).isEqualTo("10 credits");
    final List<String> requests = Files.readAllLines(root.resolve("logs/requests"));
    assertThat(requests).hasSize(8);
    assertThat(json.readTree(requests.getFirst()).at("/params/capabilities/experimentalApi")
        .booleanValue()).isTrue();
    for (final String line : requests.subList(2, 4)) {
      final JsonNode params = json.readTree(line).path("params");
      assertThat(params.path("approvalsReviewer").asText()).isEqualTo("user");
      assertThat(params.at("/approvalPolicy/granular")).isEqualTo(json.readTree("""
          {"sandbox_approval":false,"rules":false,"request_permissions":false,
          "skill_approval":false,"mcp_elicitations":true}
          """));
    }
    assertThat(json.readTree(requests.get(2)).at("/params/sandbox").asText()).isEqualTo("read-only");
    assertThat(json.readTree(requests.get(3)).at("/params/sandboxPolicy")).isEqualTo(
        json.readTree("{\"type\":\"readOnly\",\"networkAccess\":false}"));
    assertThat(json.readTree(requests.get(4))).isEqualTo(json.readTree("""
        {"id":8,"result":{"answers":{"permission":{"answers":["Accept"]}}}}
        """));
    assertThat(json.readTree(requests.get(5))).isEqualTo(json.readTree("""
        {"id":"save","result":{"action":"decline"}}
        """));
    assertThat(json.readTree(requests.get(6))).isEqualTo(json.readTree("""
        {"id":"app","result":{"action":"accept","content":{}}}
        """));
    assertThat(json.readTree(requests.get(7)).has("error")).isTrue();
    assertThat(response).doesNotExist();
    assertThat(Files.readString(root.resolve("logs/stderr.log"))).isEmpty();
    assertThat(Files.readString(root.resolve("logs/stdout.jsonl"))).doesNotContain("private");
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void routesReceiptsOnOneTurnAndSeparatesRepliesFromTheAnswer(boolean write) throws Exception {
    final HarnessRun run = start(write ? "server-write-steer" : "server-steer", Optional.empty());
    final HarnessSteering steering = input.get(8, TimeUnit.SECONDS);
    for (final Delivery expected : List.of(Delivery.ACCEPTED, Delivery.UNSUPPORTED,
        Delivery.UNCONFIRMED, Delivery.REJECTED, Delivery.ACCEPTED, Delivery.UNCONFIRMED)) {
      final CompletableFuture<Delivery> receipt = new CompletableFuture<>();
      steering.send("Check the cache", receipt::complete);
      assertThat(receipt.get(8, TimeUnit.SECONDS)).isEqualTo(expected);
    }
    assertThat(HarnessRun.await(run, Duration.ofSeconds(8)).response())
        .isEqualTo("{\"answer\":\"final\"}");
    assertThat(replies).containsExactly("I will check that.");
    assertThat(progress).containsExactly("Checking callers");
    final List<String> requests = Files.readAllLines(root.resolve("logs/requests"));
    assertThat(requests).hasSize(10);
    if (write) {
      final JsonNode thread = json.readTree(requests.get(2)).path("params");
      final JsonNode turn = json.readTree(requests.get(3)).path("params");
      for (final JsonNode params : List.of(thread, turn)) {
        assertThat(params.path("approvalPolicy").asText()).isEqualTo("on-request");
        assertThat(params.path("approvalsReviewer").asText()).isEqualTo("auto_review");
        assertThat(params.path("cwd").asText()).isEqualTo(request.workspace().toString());
      }
      assertThat(thread.path("sandbox").asText()).isEqualTo("workspace-write");
      final JsonNode policy = turn.path("sandboxPolicy");
      assertThat(policy.path("type").asText()).isEqualTo("workspaceWrite");
      assertThat(policy.path("networkAccess").asBoolean(true)).isFalse();
      assertThat(policy.path("writableRoots")).hasSize(1);
      assertThat(policy.path("writableRoots").get(0).asText())
          .isEqualTo(request.reportDirectory().orElseThrow().toString());
    }
    for (final String line : requests.subList(4, 10)) {
      final JsonNode request = json.readTree(line);
      assertThat(request.path("method").asText()).isEqualTo("turn/steer");
      assertThat(request.path("params")).isEqualTo(json.readTree("""
          {"threadId":"%s","expectedTurnId":"current",
           "input":[{"type":"text","text":"Check the cache"}]}
          """.formatted(THREAD)));
    }
    final CompletableFuture<Delivery> late = new CompletableFuture<>();
    steering.send("late", late::complete);
    assertThat(late.join()).isEqualTo(Delivery.REJECTED);
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void streamsScopedMessagesAndUsesCompletedTextAndTurnUsage(boolean resume) throws Exception {
    final HarnessRun run = start("server", resume ? Optional.of(THREAD) : Optional.empty());
    final List<TokenUsage> reports = new CopyOnWriteArrayList<>();
    run.onUsage(reports::add);
    final HarnessResult result = HarnessRun.await(run, Duration.ofSeconds(8));
    assertThat(result.response()).isEqualTo("{\"answer\":\"final\"}");
    assertThat(result.threadId()).contains(THREAD);
    assertThat(result.context()).contains(new ContextUsage(12, 95000, true));
    assertThat(result.usage()).contains(resume ? new TokenUsage(40, OptionalLong.of(12), 13)
        : new TokenUsage(240, OptionalLong.of(92), 63));
    assertThat(reports).last().isEqualTo(result.usage().orElseThrow());
    assertThat(reports).isSubsetOf(result.usage().orElseThrow(),
        resume ? new TokenUsage(31, OptionalLong.of(10), 10)
            : new TokenUsage(231, OptionalLong.of(90), 60));
    assertThat(deltas).containsExactly("answer:{\"answer\":\"part", "answer:ial\"}");
    assertThat(progress).containsExactly("Checking callers");
    assertThat(response).hasContent(result.response());
    assertThat(root.resolve("logs/prompt.md")).hasContent(request.prompt());
    assertThat(root.resolve("logs/stderr.log")).hasContent("fixture server");
    assertThat(Files.readString(root.resolve("logs/stdout.jsonl"))).contains("completed")
        .doesNotContain("delta", "partial", "reasoning", "command");
    final List<String> requests = Files.readAllLines(root.resolve("logs/requests"));
    assertThat(requests).hasSize(4);
    assertThat(requests.get(0)).contains("\"initialize\"").doesNotContain("experimentalApi");
    assertThat(requests.get(1)).contains("\"initialized\"");
    assertThat(requests.get(2)).contains(resume ? "thread/resume" : "thread/start", "read-only");
    final JsonNode params = json.readTree(requests.get(2)).path("params");
    assertThat(params.path("threadId").asText()).isEqualTo(resume ? THREAD.toString() : "");
    assertThat(requests.get(3)).contains("turn/start", "readOnly", "never", "xhigh");
    final JsonNode turn = json.readTree(requests.get(3)).path("params");
    assertThat(turn.path("threadId").textValue()).isEqualTo(THREAD.toString());
    assertThat(turn.path("model").textValue()).isEqualTo("fixture");
    assertThat(turn.path("cwd").textValue()).isEqualTo(root.toString());
    assertThat(turn.path("input").get(0).path("text").textValue()).isEqualTo(request.prompt());
    assertThat(run.process().orElseThrow().isAlive()).isFalse();
  }

  private HarnessRun compact(String mode) throws Exception {
    final EngineChoice choice = new EngineChoice("codex", new AIModel("fixture"), null);
    request = HarnessRequest.compact(choice, root, root.resolve("logs"),
        update -> progress.add(update.message()), THREAD);
    final ProcessBuilder command = server(mode);
    when(cli.appServer()).thenReturn(command);
    assertThat(harness.supportsCompaction()).isTrue();
    return harness.start(request);
  }

  @ParameterizedTest
  @ValueSource(strings = {"server-compact", "server-no-estimate"})
  void separatesCompactionConsumptionFromRecomputedContext(String mode) throws Exception {
    final HarnessResult result = HarnessRun.await(compact(mode), Duration.ofSeconds(5));
    assertThat(result.threadId()).contains(THREAD);
    assertThat(result.response()).isEmpty();
    assertThat(result.usage()).contains(new TokenUsage(31, OptionalLong.of(10), 10));
    assertThat(result.context()).isEqualTo(mode.equals("server-compact")
        ? Optional.of(new ContextUsage(9362, 95000, true)) : Optional.empty());
    assertThat(progress).containsExactly("Compacting context…");
    final List<String> lines = Files.readAllLines(root.resolve("logs/requests"));
    assertThat(lines).hasSize(4);
    assertThat(lines.get(2)).contains("thread/resume", THREAD.toString(), "read-only", "never");
    assertThat(lines.get(3)).contains("thread/compact/start", THREAD.toString())
        .doesNotContain("input", "turn/start");
  }

  @ParameterizedTest
  @ValueSource(strings = {"server-old", "server-unsupported", "server-reject", "server-failed",
      "server-wrong-item"})
  void neverFallsBackOrReportsUnconfirmedCompaction(String mode) throws Exception {
    final HarnessRun run = compact(mode);
    assertThatThrownBy(() -> HarnessRun.await(run, Duration.ofSeconds(5)))
        .isInstanceOf(AgentException.class);
    verify(cli, never()).process(eq(request), eq(root.resolve("logs/response.txt")), anyList());
    assertThat(root.resolve("logs/response.txt")).doesNotExist();
    assertThat(harness.supportsCompaction()).isEqualTo(
        mode.equals("server-failed") || mode.equals("server-wrong-item"));
  }

  @Test
  void acknowledgementDoesNotCompleteCompactionAndCancellationTargetsItsTurn() throws Exception {
    final HarnessRun run = compact("server-compact-cancel");
    try {
      await().pollDelay(Duration.ZERO).pollInterval(Duration.ofMillis(10))
          .until(() -> !progress.isEmpty());
      assertThat(run.completion().toCompletableFuture()).isNotDone();
    } finally {
      run.cancel();
    }
    assertThatThrownBy(() -> run.completion().toCompletableFuture().get(8, TimeUnit.SECONDS))
        .hasRootCauseInstanceOf(CancellationException.class);
    assertThat(Files.readAllLines(root.resolve("logs/requests"))).last().asString()
        .contains("turn/interrupt", THREAD.toString(), "current");
  }

  @Test
  void forksReadOnlyAndChargesOnlyTheNewTurn() throws Exception {
    final UUID original = UUID.randomUUID();
    final HarnessRun run = start("server-fork", Optional.of(original));
    final HarnessResult result = HarnessRun.await(run, Duration.ofSeconds(8));
    assertThat(result.threadId()).contains(THREAD);
    assertThat(result.usage()).contains(new TokenUsage(40, OptionalLong.of(12), 13));
    final List<String> requests = Files.readAllLines(root.resolve("logs/requests"));
    assertThat(requests.get(2)).contains("thread/fork", original.toString(), "read-only", "never");
    assertThat(requests.get(3)).contains("turn/start", THREAD.toString(), "readOnly")
        .doesNotContain(original.toString());
  }

  @Test
  void reportsMissingForkOnlyBeforeSubmission() throws Exception {
    final HarnessRun run = start("server-fork-missing", Optional.of(UUID.randomUUID()));
    assertThatThrownBy(() -> HarnessRun.await(run, Duration.ofSeconds(5)))
        .isInstanceOf(ForkUnavailableException.class);
    assertThat(sent.toString()).contains("thread/fork").doesNotContain("turn/start");
    verify(cli, never()).process(eq(request), eq(response), anyList());
  }

  @Test
  void uncertainForkedTurnCannotFallBackToAnotherSubmission() throws Exception {
    final HarnessRun run = start("server-fork-disconnect", Optional.of(UUID.randomUUID()));
    assertThatThrownBy(() -> HarnessRun.await(run, Duration.ofSeconds(5)))
        .isExactlyInstanceOf(AgentException.class);
    assertThat(sent.toString().lines().toList())
        .filteredOn(line -> line.contains("turn/start")).hasSize(1);
    verify(cli, never()).process(eq(request), eq(response), anyList());
  }

  @Test
  void neverSubmitsToTheOriginalWhenForkReturnsTheSameIdentity() throws Exception {
    final HarnessRun run = start("server-fork", Optional.of(THREAD));
    assertThatThrownBy(() -> HarnessRun.await(run, Duration.ofSeconds(5)))
        .isExactlyInstanceOf(AgentException.class);
    assertThat(sent.toString()).contains("thread/fork").doesNotContain("turn/start");
  }

  @Test
  void infersMissingResumedBaselineOnlyFromTheFirstModelCall() throws Exception {
    final HarnessRun run = start("server-no-baseline", Optional.of(THREAD));
    assertThat(HarnessRun.await(run, Duration.ofSeconds(5)).usage())
        .contains(new TokenUsage(40, OptionalLong.of(12), 13));
  }

  @Test
  void acceptsFinalTextWithoutDeltas() throws Exception {
    final HarnessRun run = start("server-no-deltas", Optional.empty());
    assertThat(HarnessRun.await(run, Duration.ofSeconds(5)).response()).contains("final");
    assertThat(deltas).isEmpty();
    verify(cli, never()).process(eq(request), eq(response), anyList());
  }

  @ParameterizedTest
  @ValueSource(strings = {"server-unsupported", "server-old"})
  void fallsBackOnceBeforeSubmission(String mode) throws Exception {
    final HarnessRun run = start(mode, Optional.empty());
    Files.createFile(root.resolve("logs/release"));
    assertThat(HarnessRun.await(run, Duration.ofSeconds(8)).response())
        .isEqualTo("Reply to " + request.prompt());
    if (!mode.equals("server-old")) {
      assertThat(sent.toString()).contains("thread/start").doesNotContain("turn/start");
    }
    verify(cli).process(eq(request), eq(response), anyList());
    assertThat(harness.supportsCompaction()).isFalse();
  }

  @ParameterizedTest
  @ValueSource(strings = {"server-disconnect", "server-failed", "server-mismatch", "server-reject"})
  void neverResubmitsAfterFailureOrWrongThread(String mode) throws Exception {
    final boolean mismatch = mode.equals("server-mismatch");
    final Optional<UUID> thread = mismatch ? Optional.of(UUID.randomUUID()) : Optional.empty();
    final HarnessRun run = start(mode, thread);
    assertThatThrownBy(() -> HarnessRun.await(run, Duration.ofSeconds(5)))
        .isInstanceOf(AgentException.class);
    assertThat(response).doesNotExist();
    final List<String> requests = mode.equals("server-failed")
        ? Files.readAllLines(root.resolve("logs/requests")) : sent.toString().lines().toList();
    assertThat(requests)
        .filteredOn(line -> line.contains("turn/start")).hasSize(mismatch ? 0 : 1);
    verify(cli, never()).process(eq(request), eq(response), anyList());
  }

  @ParameterizedTest
  @ValueSource(strings = {"server-cancel", "server-stuck"})
  void timeoutInterruptsTheActiveTurnAndWaitsForShutdown(String mode) throws Exception {
    final HarnessRun run = start(mode, Optional.empty());
    try {
      await().pollDelay(Duration.ZERO).pollInterval(Duration.ofMillis(10))
          .until(() -> deltas.size() == 2);
      assertThat(response).doesNotExist();
      assertThatThrownBy(() -> HarnessRun.await(run, Duration.ofMillis(10)))
          .isInstanceOf(AgentException.class).hasMessageContaining("timed out");
    } finally {
      run.cancel();
      run.cancel();
    }
    assertThatThrownBy(() -> run.completion().toCompletableFuture().get(8, TimeUnit.SECONDS))
        .hasRootCauseInstanceOf(CancellationException.class);
    assertThat(run.process().orElseThrow().isAlive()).isFalse();
    assertThat(Files.readAllLines(root.resolve("logs/requests"))).hasSize(5)
        .last().asString().contains("turn/interrupt", THREAD.toString(), "current");
    if (mode.equals("server-stuck")) {
      final long child = Long.parseLong(Files.readAllLines(root.resolve("logs/pids")).get(1));
      assertThat(ProcessHandle.of(child).map(ProcessHandle::isAlive).orElse(false)).isFalse();
    }
    verify(cli, never()).process(eq(request), eq(response), anyList());
  }
}
