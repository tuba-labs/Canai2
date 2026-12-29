package org.tubalabs.canai.integration.ai.codex;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.File;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.integration.ai.AgentException;
import org.tubalabs.canai.integration.ai.EngineChoice;
import org.tubalabs.canai.integration.ai.Harness;
import org.tubalabs.canai.integration.ai.HarnessRequest;
import org.tubalabs.canai.integration.ai.HarnessRequest.Access;
import org.tubalabs.canai.integration.ai.HarnessRequest.Operation;
import org.tubalabs.canai.integration.ai.HarnessRun;
import org.tubalabs.canai.integration.ai.HarnessThread;
import org.tubalabs.canai.integration.ai.McpConnection;
import org.tubalabs.canai.integration.ai.RepositoryBaseline;
import org.tubalabs.canai.integration.ai.TokenCost;
import org.tubalabs.canai.integration.ai.codex.timing.CodexTelemetry;
import org.tubalabs.canai.integration.ai.codex.timing.CodexTiming;
import org.tubalabs.canai.integration.ai.quota.HarnessQuota;

/** Records the prompt, stdout, stderr and final response for a Codex invocation. */
@Component
@RequiredArgsConstructor(access = AccessLevel.PACKAGE)
public class CodexHarness implements Harness {
  private static final String ID = "codex";
  private final CodexCli cli;
  private final ObjectMapper json;
  private final CodexModelCatalog models;
  private final CodexLauncher launcher;
  private volatile Binary withoutCompaction;

  @Autowired
  CodexHarness(CodexCli cli, ObjectMapper json, CodexModelCatalog models) {
    this(cli, json, models, CodexLauncher.system());
  }

  public static boolean usesWindowsJobs() {
    return CodexExecutable.WINDOWS;
  }

  @Override
  public boolean supportsTextOnly() {
    return true;
  }

  @Override
  public boolean supportsBoardMcp() {
    return true;
  }

  @Override
  public boolean testingUnavailable(Path runDirectory) {
    return CodexTestingOutage.confirmed(new CodexRunFiles(runDirectory).stdout(), json);
  }

  @Override
  public boolean automaticReview(Access access) {
    return CodexCli.automaticReview(access);
  }

  @Override
  public boolean supportsCompaction() {
    final Binary unsupported = withoutCompaction;
    return unsupported == null || !unsupported.equals(Binary.of(cli.appServer()));
  }

  // Remember explicit method-not-found replies only until the configured CLI changes.
  private record Binary(File file, long modified) {
    static Binary of(ProcessBuilder server) {
      final File file = new File(server.command().getFirst());
      return new Binary(file, file.lastModified());
    }
  }

  @Override
  public String id() {
    return ID;
  }

  @Override
  public String name() {
    return "OpenAI Codex";
  }

  @Override
  public boolean enabled() {
    return cli.available();
  }

  @Override
  public List<EngineChoice> supportedChoices() {
    return models.models().stream().map(model -> new EngineChoice(ID, model, null)).toList();
  }

  @Override
  public Optional<TokenCost> cost(EngineChoice engineChoice) {
    if (engineChoice.mode() == null) {
      return Optional.empty();
    }
    // Standard USD estimates per million tokens. Account allowances can differ.
    return switch (engineChoice.mode().modelName()) {
      case "gpt-6.3-astra", "gpt-6.2-astra" -> rates("8", "0.40", "40");
      case "gpt-6.2-sol", "gpt-6.1-sol" -> rates("2", "0.10", "10");
      case "gpt-6.1-terra" -> rates("1", "0.05", "5");
      case "gpt-6-luna" -> rates("0.10", "0.01", "0.50");
      default -> Optional.empty();
    };
  }

  private static Optional<TokenCost> rates(String input, String cached, String output) {
    return Optional.of(TokenCost.perMillion(new BigDecimal(input), new BigDecimal(cached),
        new BigDecimal(output)));
  }

  @Override
  public List<HarnessQuota> remainingQuota() {
    return new CodexQuotaQuery(json, launcher).read(cli.appServer());
  }

  @Override
  public Duration runTimeout() {
    return cli.runTimeout();
  }

  @Override
  public int contextWindow(EngineChoice choice) {
    return choice.mode() == null ? 128000 : models.window(choice.mode().modelName());
  }

  @Override
  public Optional<RepositoryBaseline> warm(EngineChoice choice, String map) {
    return new CodexRepository(cli, json, models.home(), launcher).warm(choice, map)
        .filter(parent -> models.window(parent.model()) >= contextWindow(choice));
  }

  @Override
  public HarnessRun start(HarnessRequest original) throws AgentException {
    final HarnessRequest request = original.repositoryFork().isEmpty() ? original
        : new CodexRepository(cli, json, models.home(), launcher).prepare(original);
    if (request.access() == Access.REPOSITORY_CLEANUP) {
      throw new AgentException("The Codex adapter does not support repository cleanup.");
    }
    final String harness = request.choice().harness();
    if (harness != null && !ID.equals(harness)) {
      throw new AgentException("The selected harness is " + harness + ". Expected " + ID + ".");
    }
    try {
      final CodexRunFiles files = CodexRunFiles.prepare(request);
      if (request.operation() == Operation.DREAM) {
        CodexTextOnly.checkHome(models.home());
      }
      if (request.operation() == Operation.TEXT_ONLY) {
        CodexTextOnly.prepare(files.directory(), models.home());
        request.counters().instructionBytes(
            CodexTextOnly.INSTRUCTIONS.getBytes(StandardCharsets.UTF_8).length);
      }
      final boolean stream = (request.access() == Access.READ_ONLY
          || request.operation() == Operation.IMPLEMENTATION)
          && request.responseText().isPresent();
      // Repository preparation injects text without any model turns. Its child starts at zero.
      if (request.operation() == Operation.COMPACT || stream) {
        return server(request, files, original.thread());
      }
      return launch(request, files, original.thread());
    } catch (final IOException e) {
      throw new AgentException("Could not start Codex for run " + request.runDirectory(), e);
    }
  }

  private HarnessRun server(HarnessRequest request, CodexRunFiles files,
      Optional<HarnessThread> inherited) throws IOException {
    final CodexTiming timing = new CodexTiming(request.mcp()
        .filter(connection -> connection.leaseTimeout().isPresent())
        .map(McpConnection::resourceWaits));
    final Optional<CodexTelemetry> telemetry = request.timer()
        .flatMap(ignored -> CodexTelemetry.open(json, timing));
    try {
      final ProcessBuilder server = request.operation() == Operation.IMPLEMENTATION
          ? cli.implementationServer(request, telemetry.map(CodexTelemetry::options)
              .orElseGet(List::of))
          : telemetry
          .map(value -> cli.appServer(request.mcp(), value.options()))
          .orElseGet(() -> request.mcp().map(cli::appServer).orElseGet(cli::appServer));
      final Binary binary = Binary.of(server);
      server.directory(request.workspace().toFile())
          .redirectError(request.interactiveMcp() ? ProcessBuilder.Redirect.DISCARD
              : ProcessBuilder.Redirect.to(files.stderr().toFile()));
      final Optional<CodexMedia> media = request.media()
          .map(sink -> new CodexMedia(models.home(), sink, files.prompt()));
      final CodexTurnUsage usage = new CodexTurnUsage(inherited.isPresent());
      final CodexServerRun.Exec fallback = () -> {
        withoutCompaction = binary;
        if (request.interactiveMcp()) {
          throw new AgentException("Investigation chat requires Codex app server support.");
        }
        if (request.operation() == Operation.COMPACT) {
          throw new AgentException("This Codex version does not support native compaction.");
        }
        return launch(request, files, inherited);
      };
      final Process process = launcher.start(server, false);
      try {
        return new CodexServerRun(process, files, json, request, timing, telemetry, media, usage,
            fallback);
      } catch (final RuntimeException failure) {
        process.destroyForcibly();
        throw failure;
      }
    } catch (final IOException | RuntimeException e) {
      telemetry.ifPresent(CodexTelemetry::close);
      throw e;
    }
  }

  private CodexRun launch(HarnessRequest request, CodexRunFiles files,
      Optional<HarnessThread> inherited) throws IOException {
    final CodexUsage usage = new CodexUsage(inherited, models.home(), json);
    final CodexTiming timing = new CodexTiming(request.mcp()
        .filter(connection -> connection.leaseTimeout().isPresent())
        .map(McpConnection::resourceWaits));
    final Optional<CodexTelemetry> telemetry = CodexTelemetry.open(json, timing);
    try {
      final List<String> options = telemetry.map(CodexTelemetry::options).orElseGet(List::of);
      final ProcessBuilder command = cli.process(request, files.response(), options)
          .redirectInput(files.prompt().toFile())
          .redirectError(files.stderr().toFile());
      final Process process = launcher.start(command, request.leaveWorkOpen());
      try {
        return new CodexRun(process, files, json, timing, telemetry, request, usage);
      } catch (final RuntimeException failure) {
        process.destroyForcibly();
        throw failure;
      }
    } catch (final IOException | RuntimeException e) {
      telemetry.ifPresent(CodexTelemetry::close);
      throw e;
    }
  }

  @Override
  public boolean synAck() {
    return false;
  }
}
