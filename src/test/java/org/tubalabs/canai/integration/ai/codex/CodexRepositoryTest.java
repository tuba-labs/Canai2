package org.tubalabs.canai.integration.ai.codex;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.RETURNS_SELF;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.OutputStream;
import java.io.StringReader;
import java.io.StringWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.tubalabs.canai.integration.ai.AIModel;
import org.tubalabs.canai.integration.ai.EngineChoice;
import org.tubalabs.canai.integration.ai.HarnessRequest;
import org.tubalabs.canai.integration.ai.HarnessResult;
import org.tubalabs.canai.integration.ai.HarnessRun;
import org.tubalabs.canai.integration.ai.HarnessThread;
import org.tubalabs.canai.integration.ai.RepositoryBaseline;
import org.tubalabs.canai.integration.ai.RepositoryFork;
import org.tubalabs.canai.integration.ai.TokenUsage;

class CodexRepositoryTest {
  private final CodexLauncher scripted = CodexLauncher.forPlatform(false);
  private final ObjectMapper json = new ObjectMapper();
  private final CodexCli cli = mock(CodexCli.class);
  private final EngineChoice choice = new EngineChoice("codex", new AIModel("model"), null);
  private final StringWriter requests = new StringWriter();
  @TempDir
  Path home;

  @Test
  void injectedMapHasNoPreviousModelUsageEvenThoughExecResumesItsChild() throws Exception {
    final UUID root = UUID.randomUUID();
    final UUID child = UUID.randomUUID();
    final ProcessBuilder warm = session(root, null, "map");
    final ProcessBuilder fork = session(child, root, "changes");
    when(cli.appServer(any(), anyList())).thenReturn(warm, fork);
    final RepositoryBaseline baseline = new CodexRepository(cli, json, home, scripted)
        .create(home, choice, Optional.empty(), "map");
    final Path logs = Files.createDirectory(home.resolve("logs"));
    final HarnessRequest request = new HarnessRequest(choice, "task", home, logs).toBuilder()
        .repositoryFork(Optional.of(new RepositoryFork(baseline, "changes"))).build();
    final HarnessRequest prepared = request.toBuilder().repositoryFork(Optional.empty())
        .thread(Optional.of(new HarnessThread(child, false))).build();
    final Path response = logs.resolve("response.txt");
    when(cli.process(eq(prepared), eq(response), anyList()))
        .thenReturn(FixtureCodex.command("complete", response));
    Files.createFile(logs.resolve("release"));
    final CodexModelCatalog models = new CodexModelCatalog(json, home.toString(), "");
    final HarnessResult answer = HarnessRun.await(new CodexHarness(cli, json, models, scripted)
        .start(request), Duration.ofSeconds(5));
    assertThat(answer.usage()).contains(new TokenUsage(9, OptionalLong.of(4), 2));
    assertThat(requests.toString()).doesNotContain("turn/start", "task");
  }

  @Test
  void separateChildrenReceiveOnlyUpdatesBeforeTaskSubmission() throws Exception {
    final CodexRepository repository = new CodexRepository(cli, json, home, scripted);
    final UUID root = UUID.randomUUID();
    final UUID first = UUID.randomUUID();
    final UUID second = UUID.randomUUID();
    final ProcessBuilder warm = session(root, null, "map");
    final ProcessBuilder[] forks = {session(first, root, "changes"),
        session(second, root, "changes"), session(root, root, "changes"), rejected()};
    when(cli.appServer(any(), anyList())).thenReturn(warm, forks);
    final RepositoryBaseline baseline =
        repository.create(home, choice, Optional.empty(), "map");
    final HarnessRequest request = new HarnessRequest(choice, "distinctive", home,
        home.resolve("logs")).toBuilder().repositoryFork(Optional.of(
            new RepositoryFork(baseline, "changes"))).build();
    assertThat(repository.prepare(request).thread()).contains(new HarnessThread(first, false));
    assertThat(repository.prepare(request).thread()).contains(new HarnessThread(second, false));
    assertThat(request.counters().repositoryBytes()).isEqualTo(3);
    final HarnessRequest ordinary = request.toBuilder().repositoryFork(Optional.empty()).build();
    assertThat(repository.prepare(request)).isEqualTo(ordinary);
    assertThat(request.counters().repositoryBytes()).isZero();
    assertThat(repository.prepare(request)).isEqualTo(ordinary);
    assertThat(requests.toString()).contains("thread/fork", "thread/inject_items")
        .doesNotContain("distinctive", "turn/start");
    Files.writeString(Path.of(baseline.path()), "changed");
    assertThat(repository.prepare(request)).isEqualTo(ordinary);
  }

  private ProcessBuilder rejected() throws Exception {
    return process("{\"id\":2,\"error\":{\"code\":-32602}}\n");
  }

  private ProcessBuilder session(UUID id, UUID parent, String message) throws Exception {
    final Path path = Files.createDirectories(home.resolve("sessions")).resolve("run-" + id
        + ".jsonl");
    if (Files.notExists(path)) {
      Files.writeString(path, """
          {"payload":{"role":"user","content":[{"text":"%s"}]}}
          """.formatted(message));
    }
    return process("""
        {"id":2,"result":{"approvalPolicy":"never","model":"model","cwd":%s,\
        "sandbox":{"type":"readOnly","networkAccess":false},\
        "thread":{"id":"%s","turns":[],"path":%s,"forkedFromId":%s}}}
        {"id":3,"result":{}}
        """.formatted(json.writeValueAsString(home.toString()), id,
        json.writeValueAsString(path.toString()), json.writeValueAsString(parent)));
  }

  private ProcessBuilder process(String reply) throws Exception {
    final Process child = mock(Process.class);
    when(child.inputReader(UTF_8)).thenReturn(new BufferedReader(new StringReader(
        "{\"id\":1,\"result\":{}}\n" + reply)));
    when(child.outputWriter(UTF_8)).thenReturn(new BufferedWriter(requests));
    when(child.getOutputStream()).thenReturn(OutputStream.nullOutputStream());
    when(child.waitFor(8, TimeUnit.SECONDS)).thenReturn(true);
    final ProcessBuilder builder = mock(ProcessBuilder.class, RETURNS_SELF);
    when(builder.start()).thenReturn(child);
    return builder;
  }
}
