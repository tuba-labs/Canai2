package org.tubalabs.canai.integration.ai.codex;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import lombok.RequiredArgsConstructor;

@RequiredArgsConstructor
final class FixtureServer {
  static final String THREAD = "9570529b-e1c7-4ace-9bb1-55e2d64d8ebd";
  static final String STUDIO = "Start-Process RobloxStudioBeta.exe -ArgumentList 'Demo Place.rbxl'";
  private static final String SCOPE = "\"threadId\":\"" + THREAD + "\",\"turnId\":\"current\"";
  private final Path directory;
  private final BufferedReader input = new BufferedReader(
      new InputStreamReader(System.in, StandardCharsets.UTF_8));

  void run(String mode) throws IOException, InterruptedException {
    if (mode.equals("server-old")) {
      System.err.println("error: unrecognized subcommand 'app-server'");
      System.exit(2);
    }
    read();
    System.err.println("fixture server");
    send("{\"id\":1,\"result\":{}}");
    read();
    final String thread = read();
    if (mode.equals("server-unsupported")) {
      send("{\"id\":2,\"error\":{\"code\":-32601}}");
      return;
    }
    if (mode.equals("server-fork-missing")) {
      send("{\"id\":2,\"error\":{\"code\":-32602,\"message\":\"thread not found\"}}");
      return;
    }
    send("{\"id\":42,\"result\":{\"thread\":{\"id\":\"other\"}}}");
    final boolean commands = mode.equals("server-commands");
    final String policy = mode.equals("server-mcp") || commands
        ? "\"approvalPolicy\":{\"granular\":{\"mcp_elicitations\":true,\"rules\":" + commands
            + ",\"sandbox_approval\":" + commands
            + ",\"request_permissions\":false,\"skill_approval\":false}},"
            + "\"approvalsReviewer\":\"user\",\"sandbox\":{\"type\":\"readOnly\"},"
        : mode.equals("server-write-steer")
        ? "\"approvalPolicy\":\"on-request\",\"approvalsReviewer\":\"auto_review\","
            + "\"sandbox\":{\"type\":\"workspaceWrite\"},"
        : "\"approvalPolicy\":\"never\",\"sandbox\":{\"type\":\"readOnly\"},";
    send("{\"id\":2,\"result\":{" + policy + "\"thread\":{\"id\":\"" + THREAD + "\"}}}");
    if ((thread.contains("thread/resume") || thread.contains("thread/fork"))
        && !mode.equals("server-no-baseline")) {
      usage("historical", 200, 80, 50);
    }
    final String operation = read();
    if (mode.equals("server-disconnect") || mode.equals("server-fork-disconnect")) {
      return;
    }
    if (mode.equals("server-reject")) {
      send("{\"id\":3,\"error\":{\"code\":-32601}}");
      return;
    }
    if (operation.contains("thread/compact/start")) {
      compact(mode);
      return;
    }
    send("{\"id\":3,\"result\":{\"turn\":{\"id\":\"current\"}}}");
    send("{\"method\":\"turn/completed\",\"params\":{\"threadId\":\"" + THREAD
        + "\",\"turn\":{\"id\":\"other\",\"status\":\"failed\"}}}");
    if (mode.endsWith("-steer")) {
      steer();
    }
    if (mode.equals("server-mcp")) {
      permissions();
    }
    if (commands) {
      commands();
    }
    messages(mode);
    if (mode.equals("server-cancel") || mode.equals("server-stuck")) {
      read();
      if (mode.equals("server-stuck")) {
        FixtureCodex.waitForChild(directory);
      }
      finish("interrupted");
      return;
    }
    usage("current", 231, 90, 60);
    usage("current", 231, 90, 60);
    usage("current", 240, 92, 63);
    usage("historical", 400, 150, 100);
    finish(mode.equals("server-failed") ? "failed" : "completed");
    while (input.readLine() != null) {
      throw new IOException("Unexpected extra request");
    }
  }

  private void commands() throws IOException {
    final String inspection = "\"item\":{\"type\":\"commandExecution\",\"id\":\"inspect\","
        + "\"command\":\"git status\",\"cwd\":\"C:/Demo\"}";
    event("item/started", SCOPE, inspection);
    event("item/completed", SCOPE, inspection);
    final Path executions = directory.resolve("executions");
    Files.writeString(executions, "git status\n");
    for (final int id : new int[]{41, 42, 43}) {
      final String request = """
          {"method":"item/commandExecution/requestApproval","id":%d,"params":{%s,\
          "itemId":"item%d","command":"%s","cwd":"C:/Demo","kind":"command",\
          "reason":"Launch Studio to check the place. This opens a process.",\
          "commandActions":[{"type":"unknown","command":"private summary"}],\
          "availableDecisions":["accept","acceptForSession","cancel"],\
          "proposedExecpolicyAmendment":["Start-Process"]}}
          """.formatted(id, SCOPE, id, STUDIO).strip();
      send(request);
      send(request);
      final String decision = read();
      if (decision.contains("\"decision\":\"accept\"")) {
        Files.writeString(executions, STUDIO + " @ C:/Demo\n", StandardOpenOption.APPEND);
      } else if (!decision.contains("\"decision\":\"decline\"")) {
        throw new IOException("Expected one decision, without a session or prefix grant");
      }
      event("item/completed", SCOPE, "\"item\":{\"type\":\"commandExecution\",\"id\":\"item"
          + id + "\"}");
    }
  }

  private void permissions() throws IOException {
    event("item/started", SCOPE, "\"item\":{\"type\":\"mcpToolCall\",\"id\":\"sound\","
        + "\"server\":\"ElevenLabs\",\"tool\":\"generate\"}");
    final String connector = """
        {"method":"item/tool/requestUserInput","id":8,"params":{%s,"itemId":"sound",\
        "questions":[{"id":"permission","question":"Generate one chant?","cost":"10 credits",\
        "options":[{"label":"Accept"},{"label":"Decline"},{"label":"Cancel"}]}]}}
        """.formatted(SCOPE).strip();
    send(connector);
    send(connector);
    if (!read().contains("\"Accept\"")) {
      throw new IOException("Expected one approval");
    }
    send("""
        {"method":"mcpServer/elicitation/request","id":"save","params":{%s,"mode":"form",\
        "serverName":"calendar","message":"Add an appointment?",\
        "requestedSchema":{"type":"object","properties":{}}}}
        """.formatted(SCOPE).strip());
    if (!read().contains("\"decline\"")) {
      throw new IOException("Calendar action must not run");
    }
    send("""
        {"method":"mcpServer/elicitation/request","id":"app","params":{%s,"mode":"form",\
        "serverName":"codex_apps","message":"Generate one chant?",\
        "_meta":{"connector_name":"ElevenLabs","tool_name":"generate","persist":"session",\
        "tool_params":{"credits":3,"token":"private"}},\
        "requestedSchema":{"type":"object","properties":{}}}}
        """.formatted(SCOPE).strip());
    read();
    send("{\"method\":\"item/commandExecution/requestApproval\",\"id\":9,\"params\":{"
        + SCOPE + "}}");
    read();
    System.err.println("https://audio.example/file?sig=private");
  }

  private void compact(String mode) throws IOException {
    final String start = "\"turn\":{\"id\":\"current\",\"status\":\"inProgress\"}";
    final String marker = "\"item\":{\"id\":\"compact\",\"type\":\"contextCompaction\"}";
    send("{\"id\":3,\"result\":{}}");
    event("turn/started", SCOPE.replace(THREAD, "other"), start);
    event("turn/started", SCOPE, start);
    event("item/started", SCOPE, marker);
    usage("current", 231, 90, 60);
    if (mode.equals("server-compact-cancel")) {
      read();
      finish("interrupted");
      return;
    }
    final String estimate = "\"tokenUsage\":{\"modelContextWindow\":95000,"
        + "\"last\":{\"inputTokens\":0,\"outputTokens\":0,\"totalTokens\":9362}}";
    event("thread/tokenUsage/updated", SCOPE.replace("current", "old"), estimate);
    event("thread/tokenUsage/updated", SCOPE.replace(THREAD, "other"), estimate);
    if (mode.equals("server-compact")) {
      event("thread/tokenUsage/updated", SCOPE, estimate);
    }
    event("item/completed", SCOPE, mode.equals("server-wrong-item")
        ? marker.replace("compact", "other") : marker);
    event("turn/completed", SCOPE, "\"turn\":{\"id\":\"other\",\"status\":\"failed\"}");
    finish(mode.equals("server-failed") ? "failed" : "completed");
  }

  private void steer() throws IOException {
    for (final String outcome : new String[] {
        "\"result\":{\"turnId\":\"current\"}", "\"error\":{\"code\":-32601}",
        "\"result\":{\"turnId\":\"other\"}", "\"error\":{\"code\":-32602}",
        "\"result\":{\"turnId\":\"current\"}"}) {
      final String request = read();
      final int start = request.indexOf("\"id\":\"") + 6;
      final String id = request.substring(start, start + 36);
      send("{\"id\":\"ignored\",\"result\":{\"turnId\":\"current\"}}");
      send("{\"id\":\"" + id + "\"," + outcome + "}");
    }
    item("started", "reply", "commentary", "");
    item("completed", "reply", "commentary", "{\\\"reply\\\":\\\"I will check that.\\\"}");
    read(); // no receipt before completion
  }

  private void messages(String mode) {
    item("started", "answer", "final_answer", "");
    item("started", "comment", "commentary", "");
    delta(SCOPE, "comment", "commentary");
    item("completed", "comment", "commentary",
        "{\\\"progress\\\":null,\\\"message\\\":\\\"Checking callers\\\"}");
    item("completed", "unrelated", "final_answer", "unrelated");
    event("item/reasoning/textDelta", SCOPE, "\"delta\":\"reasoning\"");
    event("item/commandExecution/outputDelta", SCOPE, "\"delta\":\"command\"");
    delta(SCOPE.replace(THREAD, "other"), "answer", "other thread");
    delta(SCOPE.replace("current", "old"), "answer", "old turn");
    delta(SCOPE, "other", "other item");
    if (!mode.equals("server-no-deltas")) {
      delta(SCOPE, "answer", "{\\\"answer\\\":\\\"part");
      delta(SCOPE, "answer", "ial\\\"}");
    }
    final String answer = mode.equals("server-commands")
        ? "Launch attempted once. Repeat declined. Place contents unverified." : "final";
    item("completed", "answer", "final_answer", "{\\\"answer\\\":\\\"" + answer + "\\\"}");
    item("started", "update", "", "");
    item("completed", "update", "", "{\\\"progress\\\":95}");
    delta(SCOPE, "answer", "late");
  }

  private void item(String method, String id, String phase, String text) {
    event("item/" + method, SCOPE, "\"item\":{\"type\":\"agentMessage\",\"id\":\"" + id
        + "\",\"phase\":\"" + phase + "\",\"text\":\"" + text + "\"}");
  }

  private void delta(String scope, String id, String text) {
    event("item/agentMessage/delta", scope, "\"itemId\":\"" + id + "\",\"delta\":\"" + text + "\"");
  }

  private void usage(String turn, int input, int cached, int output) {
    final String last = input == 240
        ? "\"inputTokens\":9,\"cachedInputTokens\":2,\"outputTokens\":3,\"totalTokens\":12"
        : "\"inputTokens\":31,\"cachedInputTokens\":10,\"outputTokens\":10,\"totalTokens\":41";
    event("thread/tokenUsage/updated", SCOPE.replace("current", turn),
        "\"tokenUsage\":{\"modelContextWindow\":95000,\"last\":{" + last
            + "},\"total\":{\"inputTokens\":" + input + ",\"cachedInputTokens\":" + cached
            + ",\"outputTokens\":" + output + "}}");
  }

  private void finish(String status) {
    event("turn/completed", SCOPE, "\"turn\":{\"id\":\"current\",\"status\":\"" + status + "\"}");
  }

  private void event(String method, String scope, String fields) {
    send("{\"method\":\"" + method + "\",\"params\":{" + scope + "," + fields + "}}");
  }

  private void send(String line) {
    System.out.println(line);
  }

  private String read() throws IOException {
    final String line = input.readLine();
    Files.writeString(directory.resolve("requests"), line + "\n", StandardOpenOption.CREATE,
        StandardOpenOption.APPEND);
    return line;
  }
}
