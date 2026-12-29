package org.tubalabs.canai.integration.ai.codex;

import static java.nio.charset.StandardCharsets.UTF_8;
import static java.nio.file.StandardOpenOption.APPEND;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.RETURNS_SELF;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.tubalabs.canai.integration.ai.EngineChoice;
import org.tubalabs.canai.integration.ai.HarnessRequest;
import org.tubalabs.canai.integration.ai.HarnessResult;
import org.tubalabs.canai.integration.ai.HarnessRun;
import org.tubalabs.canai.integration.ai.HarnessThread;
import org.tubalabs.canai.integration.ai.TokenUsage;

class CodexUsageTest {
  private final ObjectMapper json = new ObjectMapper();
  private final UUID parent = UUID.randomUUID();
  private final UUID child = UUID.randomUUID();
  @TempDir
  Path home;

  @Test
  void datePartitionedSessionUsesItsLatestCompleteCountAfterALargeTranscript()
      throws Exception {
    final UUID saved = UUID.fromString("019fa000-0000-7000-8000-000000000000");
    final String date = Instant.ofEpochMilli(saved.getMostSignificantBits() >>> 16)
        .atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("uuuu/MM/dd"));
    final Path path = Files.createDirectories(home.resolve("sessions").resolve(date))
        .resolve("rollout-" + saved + ".jsonl");
    Files.writeString(path, """
        {"type":"session_meta","payload":{"id":"%s"}}
        {"type":"response_item","payload":{"text":"%s"}}
        """.formatted(saved, "x".repeat(4200000)) + turn(tokens(100, 30, 8)));
    assertThat(CodexRollout.snapshot(home, json, saved).orElseThrow().total())
        .isEqualTo(new TokenUsage(100, OptionalLong.of(30), 8));
    Files.writeString(path, """
        {"type":"event_msg","payload":{"type":"task_started","turn_id":"next"}}
        """, APPEND);
    assertThat(CodexRollout.snapshot(home, json, saved)).isEmpty();
  }

  @Test
  void independentReviewsChargeOnlyProcessingAfterTheSameDraft() throws Exception {
    session(parent, null, tokens(22529837, 22043084, 45668));
    final String original = Files.readString(file(parent));
    final String total = tokens(22779911, 22043084, 45798);
    final HarnessResult review = run(parent, child, total, total);
    assertThat(review.usage()).contains(new TokenUsage(250074, OptionalLong.of(0), 130));
    final String sibling = tokens(22530137, 22043164, 45688);
    assertThat(run(parent, UUID.randomUUID(), sibling, sibling).usage())
        .contains(new TokenUsage(300, OptionalLong.of(80), 20));
    assertThat(Files.readString(file(parent))).isEqualTo(original);
  }

  @Test
  void nestedReviewUsesTheConversionsCumulativeTotalThenResumesAtItsOwnBoundary()
      throws Exception {
    session(parent, null, tokens(100, 90, 20));
    final String conversion = tokens(150, 110, 25);
    assertThat(run(parent, child, conversion, conversion).usage())
        .contains(new TokenUsage(50, OptionalLong.of(20), 5));
    final UUID review = UUID.randomUUID();
    final String nested = tokens(170, 120, 30);
    assertThat(run(child, review, nested, nested).usage())
        .contains(new TokenUsage(20, OptionalLong.of(10), 5));
    assertThat(run(review, review, tokens(178, 127, 35), tokens(8, 7, 5)).usage())
        .contains(new TokenUsage(8, OptionalLong.of(7), 5));
    final String resumed = tokens(180, 127, 36);
    assertThat(run(review, review, resumed, resumed).usage())
        .contains(new TokenUsage(2, OptionalLong.of(0), 1));
  }

  @Test
  void missingAndContradictoryMeasurementsStillReturnTheAnswer() throws Exception {
    final String end = tokens(250, 200, 35);
    assertThat(run(parent, child, end, end).usage()).isEmpty();
    session(parent, null, tokens(200, 160, 30));
    assertThat(run(parent, child, end, tokens(249, 200, 35)).usage()).isEmpty();
    assertThat(run(parent, child, tokens(10, 2, 3), tokens(10, 2, 3)).usage()).isEmpty();
    final CodexUsage captured = usage();
    Files.writeString(file(parent), turn(tokens(220, 160, 32)), APPEND);
    session(child, parent, end);
    captured.complete(json.readTree(end));
    assertThat(captured.result(Optional.of(child))).isEmpty();
    assertThat(captured.result(Optional.of(parent))).isEmpty();
    assertThat(captured.result(Optional.empty())).isEmpty();
  }

  @Test
  void aResetInTheParentCannotInflateAnOtherwisePlausibleFork() throws Exception {
    session(parent, null, tokens(200, 160, 30));
    Files.writeString(file(parent), turn(tokens(150, 100, 25)), APPEND);
    final String end = tokens(250, 180, 38);
    assertThat(run(parent, child, end, end).usage()).isEmpty();
  }

  @Test
  void growingParentCountersMustCoverTheLastModelCall() throws Exception {
    session(parent, null, tokens(200, 160, 30));
    Files.writeString(file(parent), turn(tokens(230, 175, 33), tokens(40, 15, 3)), APPEND);
    final String end = tokens(250, 180, 38);
    assertThat(run(parent, child, end, end).usage()).isEmpty();
  }

  @Test
  void aParentCacheResetLeavesOnlyTheForksCacheSplitUncertain() throws Exception {
    session(parent, null, tokens(200, 160, 30));
    Files.writeString(file(parent), turn(tokens(230, 150, 33)), APPEND);
    final String end = tokens(250, 170, 38);
    assertThat(run(parent, child, end, end).usage())
        .contains(new TokenUsage(20, OptionalLong.empty(), 5));
  }

  @Test
  void invalidCacheDoesNotDestroyKnownCountersOrInventACacheHit() throws Exception {
    session(parent, null, tokens(200, 160, 30));
    final String end = tokens(250, 158, 38);
    assertThat(run(parent, child, end, end).usage())
        .contains(new TokenUsage(50, OptionalLong.empty(), 8));
  }

  @Test
  void completionCanSupplyTheMissingCacheSplitInEitherCounterDomain() throws Exception {
    session(parent, null, tokens(200, 160, 30));
    final String end = "{\"input_tokens\":250,\"output_tokens\":38}";
    final TokenUsage expected = new TokenUsage(50, OptionalLong.of(20), 8);
    assertThat(run(parent, child, end, tokens(250, 180, 38)).usage()).contains(expected);
    assertThat(run(parent, UUID.randomUUID(), end, tokens(50, 20, 8)).usage()).contains(expected);
  }

  @Test
  void completionDisputingOnlyTheCacheSplitKeepsTheVerifiedInputAndOutput() throws Exception {
    session(parent, null, tokens(200, 160, 30));
    final String end = tokens(250, 180, 38);
    final TokenUsage expected = new TokenUsage(50, OptionalLong.empty(), 8);
    assertThat(run(parent, child, end, tokens(250, 185, 38)).usage()).contains(expected);
    assertThat(run(parent, UUID.randomUUID(), end, tokens(50, 25, 8)).usage()).contains(expected);
  }

  @Test
  void parentCompletionMustCloseTheMeasuredTurn() throws Exception {
    session(parent, null, tokens(200, 160, 30));
    Files.writeString(file(parent), Files.readString(file(parent))
        .replace("\"task_complete\",\"turn_id\":\"task\"",
            "\"task_complete\",\"turn_id\":\"other\""));
    final String end = tokens(250, 180, 38);
    assertThat(run(parent, child, end, end).usage()).isEmpty();
  }

  @Test
  void noBorrowingFromAnotherSessionOrFromBeforeAMissingLastTurn() throws Exception {
    session(parent, null, tokens(20, 10, 4));
    final String end = tokens(30, 15, 8);
    session(child, parent, end);
    final CodexUsage captured = usage();
    captured.complete(json.readTree(end));
    Files.writeString(file(child), Files.readString(file(child))
        .replace(parent.toString(), UUID.randomUUID().toString()));
    assertThat(captured.result(Optional.of(child))).isEmpty();
    Files.writeString(file(parent), turn("{}"), APPEND);
    session(child, parent, end);
    final CodexUsage missing = usage();
    missing.complete(json.readTree(end));
    assertThat(missing.result(Optional.of(child))).isEmpty();
  }

  private CodexUsage usage() {
    return new CodexUsage(Optional.of(new HarnessThread(parent, true)), home, json);
  }

  private HarnessResult run(UUID from, UUID id, String total, String reported) throws Exception {
    final Path directory = home.resolve(UUID.randomUUID().toString());
    final HarnessRequest request = new HarnessRequest(new EngineChoice("codex", null, null),
        "offline", home, directory).toBuilder()
        .thread(Optional.of(new HarnessThread(from, !from.equals(id)))).build();
    final Path response = directory.resolve("response.txt");
    final CodexCli cli = mock(CodexCli.class);
    final ProcessBuilder builder = mock(ProcessBuilder.class, RETURNS_SELF);
    when(cli.process(eq(request), eq(response), anyList())).thenReturn(builder);
    when(builder.start()).thenAnswer(invocation -> {
      if (id.equals(from)) {
        Files.writeString(file(id), turn(total), APPEND);
      } else {
        session(id, from, total);
      }
      Files.writeString(response, "answer");
      final String stdout = """
          {"type":"thread.started","thread_id":"%s"}
          {"type":"turn.completed","usage":%s}
          """.formatted(id, reported);
      final Process process = mock(Process.class);
      when(process.getInputStream()).thenReturn(new ByteArrayInputStream(stdout.getBytes(UTF_8)));
      when(process.onExit()).thenReturn(CompletableFuture.completedFuture(process));
      return process;
    });
    final CodexModelCatalog models = new CodexModelCatalog(json, home.toString(), "");
    final HarnessRun run = new CodexHarness(cli, json, models, CodexLauncher.forPlatform(false))
        .start(request);
    final HarnessResult result = HarnessRun.await(run, Duration.ofSeconds(5));
    assertThat(result.response()).isEqualTo("answer");
    assertThat(result.threadId()).contains(id);
    assertThat(request.counters().snapshot().samples()).isEmpty();
    return result;
  }

  private Path file(UUID id) throws IOException {
    return Files.createDirectories(home.resolve("sessions/2026/12/23"))
        .resolve("rollout-2026-12-23T23-53-29-" + id + ".jsonl");
  }

  private void session(UUID id, UUID from, String total) throws IOException {
    final String base = from == null ? "" : """
        ,"forked_from_id":"%s","history_base":{"thread_id":"%s","end_byte_offset":%d}\
        """.formatted(from, from, Files.exists(file(from)) ? Files.size(file(from)) : 0);
    Files.writeString(file(id), """
        {"type":"session_meta","payload":{"id":"%s"%s}}
        """.formatted(id, base) + turn(total));
  }

  private static String turn(String total) {
    return turn(total, "null");
  }

  private static String turn(String total, String last) {
    return """
        {"type":"event_msg","payload":{"type":"task_started","turn_id":"task"}}
        {"type":"event_msg","payload":{"type":"token_count","info":{\
        "total_token_usage":%s,"last_token_usage":%s}}}
        {"type":"event_msg","payload":{"type":"task_complete","turn_id":"task"}}
        """.formatted(total, last);
  }

  private static String tokens(long input, long cached, long output) {
    return """
        {"input_tokens":%d,"cached_input_tokens":%d,"output_tokens":%d}\
        """.formatted(input, cached, output);
  }
}
