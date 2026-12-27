package org.tubalabs.canai.integration.ai.codex;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.tubalabs.canai.integration.ai.HarnessRequest.ResponseText;
import org.tubalabs.canai.integration.ai.ToolApproval;

class CodexCommandApprovalTest {
  private final ObjectMapper json = new ObjectMapper();
  private final CodexStdio rpc = mock(CodexStdio.class);
  private final ResponseText listener = mock(ResponseText.class);
  private final UUID thread = UUID.randomUUID();
  private final CodexApprovals pending = new CodexApprovals(rpc, listener, thread, "current");
  private final ObjectNode request = json.createObjectNode()
      .put("method", "item/commandExecution/requestApproval").put("id", "opaque-id");
  private final ObjectNode params = request.putObject("params").put("threadId", thread.toString())
      .put("turnId", "current").put("itemId", "job").put("cwd", "/work/Example Project")
      .put("command", "new-tool  --file 'one two' --empty ''").put("reason", "Check the output");

  @Test
  void arbitraryCommandUsesTheOriginalInvocationOnly() throws IOException {
    when(listener.interactiveCommands()).thenReturn(true);
    params.putObject("_meta").put("token", "do not show");
    params.putArray("proposedExecpolicyAmendment").add("new-tool");
    assertThat(pending.request(request)).isTrue();
    verifyNoInteractions(rpc);
    final ArgumentCaptor<ToolApproval.Decision> handler = ArgumentCaptor.captor();
    final ArgumentCaptor<List<ToolApproval>> prompts = ArgumentCaptor.captor();
    verify(listener).approvals(prompts.capture(), handler.capture());
    final ToolApproval prompt = prompts.getValue().getFirst();
    assertThat(prompt.command().line()).isEqualTo("new-tool  --file 'one two' --empty ''");
    assertThat(prompt.command().directory()).isEqualTo("/work/Example Project");
    assertThat(prompt.action()).isEqualTo("Check the output");
    assertThat(json.writeValueAsString(prompt)).doesNotContain("do not show", "opaque-id");
    assertThat(handler.getValue().respond(UUID.randomUUID(), true)).isFalse();
    assertThat(handler.getValue().respond(prompt.id(), true)).isTrue();
    assertThat(handler.getValue().respond(prompt.id(), false)).isFalse();
    verify(rpc).write(Map.of("id", request.get("id"), "result", Map.of("decision", "accept")));
  }

  @Test
  void requiresOptInAndTheActiveThreadAndTurn() {
    assertThat(pending.request(request)).isFalse();
    when(listener.interactiveCommands()).thenReturn(true);
    params.put("turnId", "previous");
    assertThat(pending.request(request)).isFalse();
    params.put("turnId", "current").put("threadId", "different");
    assertThat(pending.request(request)).isFalse();
    params.put("threadId", thread.toString());
    for (final String method : List.of("item/fileChange/requestApproval",
        "item/permissions/requestApproval", "execCommandApproval")) {
      assertThat(pending.request(request.put("method", method))).isFalse();
    }
    verifyNoInteractions(rpc);
  }

  @ParameterizedTest
  @ValueSource(strings = {"command", "cwd", "reason", "itemId"})
  void changedInvocationUnderAPendingIdCannotBeApproved(String field) throws IOException {
    when(listener.interactiveCommands()).thenReturn(true);
    assertThat(pending.request(request)).isTrue();
    final ArgumentCaptor<ToolApproval.Decision> handler = ArgumentCaptor.captor();
    final ArgumentCaptor<List<ToolApproval>> prompts = ArgumentCaptor.captor();
    verify(listener).approvals(prompts.capture(), handler.capture());
    final UUID id = prompts.getValue().getFirst().id();
    params.put(field, params.get(field).asText() + "-changed");
    assertThat(pending.request(request)).isTrue();
    verify(listener).approvals(eq(List.of()), any());
    assertThat(handler.getValue().respond(id, true)).isFalse();
    verify(rpc).write(Map.of("id", request.get("id"), "result", Map.of("decision", "decline")));
  }

  @ParameterizedTest
  @ValueSource(strings = {"withdrawn", "item", "stop"})
  void invalidatesOutstandingDecisions(String end) {
    when(listener.interactiveCommands()).thenReturn(true);
    assertThat(pending.request(request)).isTrue();
    final ArgumentCaptor<ToolApproval.Decision> handler = ArgumentCaptor.captor();
    final ArgumentCaptor<List<ToolApproval>> prompts = ArgumentCaptor.captor();
    verify(listener).approvals(prompts.capture(), handler.capture());
    final UUID id = prompts.getValue().getFirst().id();
    final ObjectNode event = json.createObjectNode();
    final ObjectNode scope = event.putObject("params").put("threadId", thread.toString());
    if (end.equals("withdrawn")) {
      scope.put("requestId", "opaque-id");
      pending.observe(event.put("method", "serverRequest/resolved"));
    } else if (end.equals("item")) {
      scope.put("turnId", "current").putObject("item").put("type", "commandExecution")
          .put("id", "job");
      pending.observe(event.put("method", "item/completed"));
    } else {
      pending.close();
    }
    verify(listener).approvals(eq(List.of()), any());
    assertThat(handler.getValue().respond(id, true)).isFalse();
    verifyNoInteractions(rpc);
  }

  @ParameterizedTest
  @ValueSource(strings = {"{\"command\":\"cli '--password' 'sensitive'\"}",
      "{\"command\":\"cli -H 'Authorization: Bearer sensitive'\"}",
      "{\"command\":\"fetch https://example.org/a?sig=sensitive\"}",
      "{\"command\":\"fetch https://example.org/#sensitive\"}",
      "{\"command\":\"load .env.local\"}", "{\"command\":\"cli --pass=sensitive\"}",
      "{\"command\":\"powershell -EncodedCommand sensitive\"}",
      "{\"command\":\"read ghp_sensitivedata\"}", "{\"cwd\":\"/home/private/project\"}",
      "{\"reason\":\"Check person@example.org\"}", "{\"reason\":\"token=sensitive\"}",
      "{\"command\":\"show /board/attachments/sensitive\"}", "{\"command\":\"app\\u202efile\"}",
      "{\"command\":null}", "{\"cwd\":\"\"}", "{\"itemId\":\"\"}", "{\"reason\":null}",
      "{\"kind\":\"writeStdin\"}", "{\"networkApprovalContext\":{\"host\":\"example.org\"}}",
      "{\"availableDecisions\":[\"acceptForSession\",\"cancel\"]}"})
  void neverOffersHiddenDetailsOrBroaderGrants(String fields) throws IOException {
    when(listener.interactiveCommands()).thenReturn(true);
    params.setAll((ObjectNode) json.readTree(fields));
    assertThat(pending.request(request)).isTrue();
    assertThat(pending.request(request)).isTrue();
    verify(listener, never()).approvals(any(), any());
    verify(rpc).write(Map.of("id", request.get("id"), "result", Map.of("decision", "decline")));
  }

  @Test
  void usesAnExactHomeRelativeDirectoryWithoutTheServerAccountName() {
    final String home = System.getProperty("user.home");
    params.put("cwd", home + "/boards/fixture/checkout");
    final ToolApproval prompt = CodexCommandApproval.parse(request.get("id"), params).prompt();
    assertThat(prompt.command().directory()).isEqualTo("~/boards/fixture/checkout");
  }
}
