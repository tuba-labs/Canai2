package org.tubalabs.canai.integration.ai.codex;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.OptionalInt;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.tubalabs.canai.integration.ai.HarnessProgress;
import org.tubalabs.canai.integration.ai.activity.ActivityInterval;
import org.tubalabs.canai.integration.ai.activity.ActivityInterval.Source;
import org.tubalabs.canai.integration.ai.activity.AgentActivity;
import org.tubalabs.canai.integration.ai.activity.WhipReaction;
import org.tubalabs.canai.integration.ai.codex.timing.CodexTiming;

class CodexProgressTest {
  private final ObjectMapper json = new ObjectMapper();
  private final List<HarnessProgress> updates = new ArrayList<>();
  private final CodexProgress progress = new CodexProgress(updates::add);

  @TempDir
  Path directory;

  @Test
  void capturesTheProviderThreadFromTheFirstStartEvent() throws IOException {
    final UUID id = UUID.randomUUID();
    capture("""
        {"type":"thread.started","thread_id":"malformed"}
        {"type":"thread.started","thread_id":"%s"}
        {"type":"thread.started","thread_id":"%s"}
        """.formatted(id, UUID.randomUUID()));
    assertThat(progress.thread()).contains(id);
  }

  @Test
  void readsOnlyCompleteProgressEventsAndSkipsLongCommandOutput() throws IOException {
    final String event = message("{\"progress\":55}");
    capture("x".repeat(20000) + "\n" + event.substring(0, 32));
    assertThat(progress.latest()).isEmpty();
    capture(event);
    assertThat(progress.latest()).isEmpty();
    capture(event + "\r\n");
    assertThat(progress.latest()).hasValue(55);
    capture(message("{\"progress\":80}") + "\n");
    assertThat(progress.latest()).hasValue(80);
    assertThat(updates).isEmpty();
  }

  @Test
  void ignoresOtherItemsProseMalformedPercentagesAndFinalReplies() throws IOException {
    final String valid = message("{\"progress\":55}");
    capture(String.join("\n", "broken", valid.replace("agent_message", "command_execution"),
        valid.replace("item.completed", "item.started"), message("55%"),
        message("{\"progress\":\"55\"}"), message("{\"progress\":55.0}"),
        message("{\"progress\":-1}"), message("{\"progress\":100}"),
        message("{\"progress\":55,\"extra\":0}"), message("{\"progress\":1,\"progress\":55}"),
        message("{\"progress\":55} {}"), message("{\"outcome\":\"failed\",\"progress\":55}"))
        + "\n");
    assertThat(progress.latest()).isEmpty();
    assertThat(updates).isEmpty();
  }

  @Test
  void onlyForwardsBoundedEditorMessagesWithAnIntegerOrExplicitNull() throws IOException {
    final String valid = "{\"progress\":0,\"message\":\"Reading\"}";
    final String event = message(valid);
    capture(String.join("\n", "  ", message(""), message("{\"message\":\"No estimate\"}"),
        event.replace("agent_message", "command_execution"),
        event.replace("item.completed", "item.started"), " ".repeat(4096) + event,
        message(valid.replace("0", "100")), message(valid.replace("0", "0.1")),
        message(valid.replace("Reading", " ")), message(valid.replace("Reading", "x".repeat(241))),
        message(valid.replace("Reading", "two\\nlines")), message(valid + " {}"),
        message(valid.replace("0", "0,\"progress\":4")),
        message(valid.replace("0", "0,\"extra\":4")), event,
        message(valid.replace("0", "null")), message(valid.replace("0", "99")), event));
    assertThat(progress.latest()).isEmpty();
    assertThat(updates).containsExactly(new HarnessProgress(OptionalInt.of(0), "Reading"),
        new HarnessProgress(OptionalInt.empty(), "Reading"),
        new HarnessProgress(OptionalInt.of(99), "Reading"));
  }

  @Test
  void samePercentageCanSwitchActivityWithoutResettingOnStatusOrNumericUpdates()
      throws IOException {
    final CodexTiming timing = new CodexTiming();
    report(timing, 10, "{\"progress\":55,\"activity\":\"researching\"}");
    report(timing, 20, "{\"progress\":55,\"activity\":\"coding\"}");
    final long start = timing.current().orElseThrow().startedAtMs();
    report(timing, 25, "{\"progress\":55,\"activity\":\"coding\",\"status\":\"Editing tests\"}");
    report(timing, 26, "{\"progress\":56}");
    report(timing, 27, "{\"progress\":88,\"activity\":\"bogus\"}");
    report(timing, 28, "{\"progress\":99,\"activity\":\"planning\",\"raw\":\"no\"}");
    assertThat(progress.latest()).hasValue(56);
    assertThat(updates).isEmpty();
    assertThat(timing.current().orElseThrow().startedAtMs()).isEqualTo(start);
    assertThat(timing.current().orElseThrow().status()).contains("Editing tests");
    assertThat(timing.measure(30, false).intervals()).containsExactly(
        new ActivityInterval(0, 10, AgentActivity.OTHER, Source.UNREPORTED),
        new ActivityInterval(10, 20, AgentActivity.RESEARCHING, Source.REPORTED),
        new ActivityInterval(20, 30, AgentActivity.CODING, Source.REPORTED));
    report(timing, 31, "{\"progress\":56,\"activity\":\"coding\",\"status\":\"token=hidden\"}");
    assertThat(timing.current().orElseThrow().status()).isEmpty();
  }

  @Test
  void eachPairedReportHasItsOwnIdentityEvenWhenTheWorkHasNotChanged() throws IOException {
    final CodexTiming timing = new CodexTiming();
    final String paired = """
        {"progress":55,"activity":"coding","status":"Fixing the race",
         "whip":["EEP! I locked it!","My threads are tangled!","I LOCKED MYSELF OUT!"]}
        """;
    report(timing, 10, paired);
    final WhipReaction first = timing.current().orElseThrow().whip().orElseThrow();
    assertThat(first.lines()).containsExactly("EEP! I locked it!", "My threads are tangled!",
        "I LOCKED MYSELF OUT!");
    assertThat(timing.current().orElseThrow().status()).contains("Fixing the race");
    assertThat(timing.current().orElseThrow().whip()).contains(first);
    report(timing, 20, paired);
    final WhipReaction next = timing.current().orElseThrow().whip().orElseThrow();
    assertThat(next.run()).isEqualTo(first.run());
    assertThat(next.sequence()).isGreaterThan(first.sequence());
    report(timing, 30, "{\"progress\":60}");
    assertThat(timing.current().orElseThrow().whip()).isEmpty();
    assertThat(progress.latest()).hasValue(60);
    report(timing, 40, """
        {"progress":65,"message":"Fixing the race","whip":"My shoes, sire!"}
        """);
    assertThat(timing.current().orElseThrow().status()).contains("Fixing the race");
    assertThat(timing.current().orElseThrow().whip().orElseThrow().lines())
        .containsExactly("My shoes, sire!");
    assertThat(updates).isEmpty();
  }

  @Test
  void ignoresMissingOrMalformedReactionsAndKeepsTheFactualReport() throws IOException {
    final CodexTiming timing = new CodexTiming();
    for (final String value : List.of("", ",\"whip\":{}", ",\"whip\":null", ",\"whip\":23",
        ",\"whip\":\" \"", ",\"whip\":\"two\\nlines\"", ",\"whip\":\"" + "x".repeat(141) + "\"",
        ",\"whip\":[]", ",\"whip\":[\"EEP!\",23]", ",\"whip\":[\"EEP!\",null]",
        ",\"whip\":[\"a\",\"b\",\"c\",\"d\"]", ",\"whip\":[\"ok\",\"<script>\"]",
        ",\"whip\":[\"ok\",\"two\\nlines\"]", ",\"whip\":[\"" + "x".repeat(141) + "\"]")) {
      report(timing, 10, "{\"progress\":1,\"activity\":\"coding\",\"whip\":\"More ink!\"}");
      report(timing, 20, """
          {"progress":20,"activity":"coding","status":"Writing tests"%s}
          """.formatted(value));
      assertThat(progress.latest()).hasValue(20);
      assertThat(timing.current().orElseThrow().status()).contains("Writing tests");
      assertThat(timing.current().orElseThrow().whip()).isEmpty();
    }
    assertThat(updates).isEmpty();
  }

  private void report(CodexTiming timing, long time, String update) throws IOException {
    progress.accept(json.readTree(message(update)), json.reader(), timing, time);
  }

  private void capture(String log) throws IOException {
    final Path stdout = Files.createTempFile(directory, "stdout", ".jsonl");
    new CodexOutput(json, new CodexTiming(), progress).capture(
        new ByteArrayInputStream(log.getBytes(UTF_8)), stdout);
  }

  private String message(String text) throws IOException {
    return """
        {"type":"item.completed","item":{"type":"agent_message","text":%s}}"""
        .formatted(json.writeValueAsString(text));
  }
}
