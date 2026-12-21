package org.tubalabs.canai.integration.ai.codex;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import org.junit.jupiter.api.Test;
import org.tubalabs.canai.integration.ai.RunCounters;

class CodexToolsTest {
  @Test
  void usesServerForCanaiAndNeverInfersSkillsFromCommands() throws IOException {
    final RunCounters counters = new RunCounters();
    final RunCounters server = new RunCounters();
    counters.connect(server);
    server.internal("get_ticket", false);
    final CodexTools tools = new CodexTools(counters);
    final ObjectMapper mapper = new ObjectMapper();
    tools.completed(mapper.readTree("""
        {"id":"1","type":"mcpToolCall","server":"canai","tool":"get_ticket"}
        """));
    for (int i = 0; i < 2; i++) {
      tools.completed(mapper.readTree("""
          {"id":"2","type":"command_execution","command":"read SKILL.md","exit_code":1}
          """));
    }
    tools.completed(mapper.readTree("""
        {"id":"3","type":"mcp_tool_call","server":"docs","tool":"search"}
        """));
    assertThat(counters.snapshot().tools()).hasSize(3).containsEntry("Shell", 1L)
        .containsEntry("canai.get_ticket", 1L).containsEntry("docs.search", 1L);
    assertThat(counters.snapshot().internal()).containsOnlyKeys("get_ticket");
    assertThat(counters.snapshot().skills()).isEmpty();
    assertThat(counters.snapshot().toolFailures()).isEqualTo(2);
  }
}
