package org.tubalabs.canai.integration.ai.codex;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.BufferedWriter;
import java.io.IOException;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CancellationException;
import lombok.extern.slf4j.Slf4j;
import org.tubalabs.canai.integration.ai.AgentException;
import org.tubalabs.canai.integration.ai.EngineChoice;
import org.tubalabs.canai.integration.ai.ForkUnavailableException;
import org.tubalabs.canai.integration.ai.HarnessInteraction;
import org.tubalabs.canai.integration.ai.HarnessMedia;
import org.tubalabs.canai.integration.ai.HarnessRequest;
import org.tubalabs.canai.integration.ai.HarnessRequest.Operation;
import org.tubalabs.canai.integration.ai.HarnessResult;

/** One stdio session. Only explicit capability failures before submission permit exec fallback. */
@Slf4j
final class CodexServer {
  private final ObjectMapper json;
  private final CodexStdio rpc;
  private final HarnessRequest request;
  private final CodexTurnUsage usage;
  private final Optional<CodexMedia> media;
  private final CodexProgress progress;
  private UUID thread;
  private String turn;
  private volatile boolean cancelled;
  private boolean submitted;
  private CodexSteering steering;
  private final Optional<HarnessInteraction> interaction;
  private CodexExchange exchange;

  CodexServer(Process process, ObjectMapper json, HarnessRequest request,
      CodexTurnUsage usage, Optional<CodexMedia> media, CodexProgress progress) {
    this.progress = progress;
    this.media = media;
    this.json = json;
    rpc = new CodexStdio(process, json, request.media().map(HarnessMedia::maxBytes).orElse(0));
    this.request = request;
    this.usage = usage;
    interaction = request.responseText().filter(ignored -> request.interactiveMcp())
        .map(listener -> listener.interaction()
            .orElseGet(() -> CodexInteraction.local(listener, request.interactiveCommands())));
  }

  boolean submitted() {
    return submitted;
  }

  Optional<HarnessResult> run(BufferedWriter log) throws IOException {
    final ObjectNode init = json.createObjectNode();
    init.putObject("clientInfo").put("name", "canai").put("version", "1");
    interaction.ifPresent(value -> init.set("capabilities", value.setup().capabilities()));
    send(1, "initialize", init);
    if (reply(1).isEmpty()) {
      return Optional.empty();
    }
    rpc.write(Map.of("method", "initialized", "params", Map.of()));
    final String method = request.thread().map(saved ->
        saved.fork() ? "thread/fork" : "thread/resume").orElse("thread/start");
    send(2, method, threadParams());
    final Optional<JsonNode> result = reply(2);
    if (result.isEmpty()) {
      return Optional.empty();
    }
    thread = identity(result.get());
    log.write(json.writeValueAsString(Map.of("method", method, "threadId", thread)) + "\n");
    log.flush();
    // Once writing starts even a broken pipe leaves delivery uncertain.
    submitted = true;
    if (request.operation() == Operation.COMPACT) {
      return compact(log);
    }
    send(3, "turn/start", turnParams());
    final String id = reply(3).orElseThrow().path("turn").path("id").textValue();
    if (id == null || id.isBlank()) {
      throw new AgentException("Missing Codex turn identity.");
    }
    try (final CodexSteering input = new CodexSteering(rpc, thread, id)) {
      synchronized (this) {
        steering = input;
        started(id);
      }
      request.responseText().orElseThrow().steering(input);
      return listen(log, id, input);
    }
  }

  private Optional<HarnessResult> listen(BufferedWriter log, String id, CodexSteering input)
      throws IOException {
    final CodexServerTurn current = new CodexServerTurn(thread, id, request, rpc.reader(),
        usage, media, progress);
    final CodexExchange pending = interaction
        .map(value -> new CodexExchange(rpc, value, thread, id)).orElse(null);
    synchronized (this) {
      if (cancelled) {
        throw new CancellationException();
      }
      exchange = pending;
    }
    try (pending) {
      return events(log, id, input, current, pending);
    }
  }

  private Optional<HarnessResult> events(BufferedWriter log, String id, CodexSteering input,
      CodexServerTurn current, CodexExchange pending) throws IOException {
    while (true) {
      final JsonNode event = rpc.next(pending);
      if (pending != null) {
        pending.observe(event);
      }
      if (current.terminal(event)) {
        final String status = event.path("params").path("turn").path("status").asText();
        log.write(json.writeValueAsString(Map.of("turnId", id, "status", status)) + "\n");
        return Optional.of(current.finish(status));
      }
      input.accept(event);
      current.accept(event);
    }
  }

  private Optional<HarnessResult> compact(BufferedWriter log) throws IOException {
    final CodexCompaction current = new CodexCompaction(thread, this::started, request.progress(),
        usage);
    send(3, "thread/compact/start", Map.of("threadId", thread));
    while (!current.finished()) {
      final JsonNode event = rpc.next();
      if (event.path("id").asInt() == 3 && event.path("error").path("code").asInt() == -32601) {
        return Optional.empty();
      }
      current.accept(event);
    }
    log.write(json.writeValueAsString(Map.of("turnId", turn, "status", "completed")) + "\n");
    return Optional.of(current.result());
  }

  private boolean implementation() {
    return request.operation() == Operation.IMPLEMENTATION;
  }

  private ObjectNode settings() {
    final ObjectNode params = json.createObjectNode().put("approvalPolicy",
        implementation() ? "on-request" : "never")
        .put("cwd", request.workspace().toAbsolutePath().toString());
    if (interaction.isPresent()) {
      params.setAll(interaction.orElseThrow().setup().settings());
    } else if (implementation()) {
      params.put("approvalsReviewer", "auto_review");
    }
    if (request.choice().mode() != null) {
      params.put("model", request.choice().mode().modelName());
    }
    return params;
  }

  private ObjectNode threadParams() {
    final ObjectNode params = settings().put("sandbox", implementation()
        ? "workspace-write" : "read-only");
    request.thread().ifPresent(saved -> params.put("threadId", saved.id().toString())
        .put("excludeTurns", true));
    return params;
  }

  private ObjectNode turnParams() {
    final ObjectNode params = settings().put("threadId", thread.toString());
    final ObjectNode policy = params.putObject("sandboxPolicy").put("networkAccess", false);
    if (implementation()) {
      policy.put("type", "workspaceWrite").putArray("writableRoots")
          .add(request.reportDirectory().orElseThrow().toAbsolutePath().toString());
    } else {
      policy.put("type", "readOnly");
    }
    params.putArray("input").addObject().put("type", "text").put("text", request.prompt());
    final EngineChoice choice = request.choice();
    if (choice.effort() != null) {
      params.put("effort", CodexCli.effort(choice.effort()));
    }
    return params;
  }

  private UUID identity(JsonNode result) {
    final String id = result.path("thread").path("id").asText();
    if (!id.matches("[0-9a-f]{8}-(?:[0-9a-f]{4}-){3}[0-9a-f]{12}")
        || id.equals("00000000-0000-0000-0000-000000000000")
        || request.thread().filter(saved ->
            saved.id().toString().equals(id) == saved.fork()).isPresent()) {
      throw new AgentException("Unexpected Codex thread identity.");
    }
    final JsonNode sandbox = result.path("sandbox");
    final boolean confirmed = implementation()
        ? "on-request".equals(result.path("approvalPolicy").textValue())
            && "auto_review".equals(result.path("approvalsReviewer").textValue())
            && "workspaceWrite".equals(sandbox.path("type").textValue())
        : readOnlyPolicy(result)
            && "readOnly".equals(sandbox.path("type").textValue());
    if (!confirmed || sandbox.path("networkAccess").asBoolean(false)) {
      throw new AgentException("Codex did not confirm the requested permissions.");
    }
    return UUID.fromString(id);
  }

  private boolean readOnlyPolicy(JsonNode result) {
    if (interaction.isEmpty()) {
      return "never".equals(result.path("approvalPolicy").textValue());
    }
    final ObjectNode expected = interaction.orElseThrow().setup().settings();
    return expected.path("approvalsReviewer").equals(result.path("approvalsReviewer"))
        && expected.path("approvalPolicy").equals(result.path("approvalPolicy"));
  }

  private Optional<JsonNode> reply(int id) throws IOException {
    while (true) {
      final JsonNode message = rpc.next();
      if (message.path("id").isIntegralNumber() && message.path("id").longValue() == id) {
        if (message.path("result").isObject()) {
          return Optional.of(message.path("result"));
        }
        if (id == 2 && request.thread().filter(saved -> saved.fork()).isPresent()
            && message.path("error").path("code").isIntegralNumber()) {
          throw new ForkUnavailableException();
        }
        if (id < 3 && message.path("error").path("code").asInt() == -32601) {
          return Optional.empty();
        }
        throw new AgentException("Codex rejected request " + id);
      }
      if (id == 3 && request.thread().isPresent()
          && "thread/tokenUsage/updated".equals(message.path("method").textValue())
          && thread.toString().equals(message.path("params").path("threadId").textValue())) {
        usage.resume(message.path("params").path("tokenUsage"));
      }
    }
  }

  private void send(int id, String method, Object params) throws IOException {
    if (cancelled) {
      throw new CancellationException();
    }
    rpc.write(Map.of("id", id, "method", method, "params", params));
  }

  private synchronized void started(String id) {
    turn = id;
    if (cancelled) {
      interruptTurn();
    }
  }

  synchronized void cancel() {
    cancelled = true;
    if (exchange != null) {
      exchange.close();
    }
    if (turn != null) {
      interruptTurn();
    }
  }

  private void interruptTurn() {
    if (steering != null) {
      steering.close();
    }
    Thread.startVirtualThread(() -> {
      try {
        rpc.write(Map.of("id", 4, "method", "turn/interrupt",
            "params", Map.of("threadId", thread, "turnId", turn)));
      } catch (final IOException e) {
        log.debug("Codex closed before interruption", e);
      }
    });
  }
}
