package org.tubalabs.canai.app.notification.matrix;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Optional;
import java.util.concurrent.TimeoutException;
import java.util.function.IntConsumer;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.tubalabs.canai.app.ai.HarnessRunManager;
import org.tubalabs.canai.integration.ai.AgentException;
import org.tubalabs.canai.integration.ai.EngineChoice;
import org.tubalabs.canai.integration.ai.Harness;
import org.tubalabs.canai.integration.ai.HarnessRegistry;
import org.tubalabs.canai.integration.ai.HarnessRequest;
import org.tubalabs.canai.integration.ai.HarnessRun;
import org.tubalabs.canai.integration.notification.matrix.session.MatrixSdkStorage;

@Service
@RequiredArgsConstructor
final class MatrixSdkMaintenance {
  private static final String PROMPT = """
      Install @matrix-org/matrix-sdk-crypto-nodejs@0.8.0 including its matching native
      binary in this empty staging workspace for the shared Matrix runtime. Use local
      npm install --prefix . --save-exact --no-audit --no-fund with the pinned package.
      Allow its download-lib.js postinstall. Check the installed version and native load.
      Diagnose failures and retry within this workspace only. Use only registry.npmjs.org
      and official matrix-org/matrix-rust-sdk-crypto-nodejs v0.8.0 GitHub release assets.
      Keep all temporary files and caches here. Never modify the package files, use Git,
      escalate, change global configuration, access private files or print environment
      variables. Canai promotes only verified release files. Do not publish them yourself.
      Send intermediate JSON updates like {"progress":45,"message":"installing"} with
      integer percent from 0 to 99. No other commentary. Finish with exactly one word:
      INSTALLED, DOWNLOAD_FAILED, NODE_UNAVAILABLE, UNSUPPORTED or FAILED.
      """;

  private final HarnessRegistry harnesses;
  private final HarnessRunManager runs;
  private final MatrixSdkStorage storage;

  Result install(IntConsumer progress) throws IOException {
    final Optional<Harness> codex = harnesses.find("codex").filter(Harness::enabled);
    if (codex.isEmpty()) {
      return Result.UNAVAILABLE;
    }
    try (final MatrixSdkStaging staging = new MatrixSdkStaging(storage.prepare())) {
      final Path workspace = staging.createWorkspace();
      final HarnessRequest request = new HarnessRequest(new EngineChoice("codex", null, null),
          PROMPT, workspace, staging.directory(), HarnessRequest.Access.MATRIX_SDK,
          update -> update.percent().ifPresent(progress));
      final String reply = execute(codex.get(), request);
      return switch (reply.strip()) {
        case "INSTALLED" -> {
          progress.accept(100);
          yield storage.publish(workspace) ? Result.READY : Result.VERIFICATION;
        }
        case "DOWNLOAD_FAILED" -> Result.DOWNLOAD;
        case "NODE_UNAVAILABLE" -> Result.NODE;
        case "UNSUPPORTED" -> Result.PLATFORM;
        default -> Result.FAILED;
      };
    } catch (final AgentException failure) {
      return failure.getCause() instanceof TimeoutException ? Result.TIMEOUT : Result.CODEX;
    }
  }

  private String execute(Harness codex, HarnessRequest request) {
    final Duration timeout = codex.runTimeout();
    final HarnessRun run = runs.start(codex, request);
    try {
      return HarnessRun.await(run, timeout).response();
    } catch (final AgentException failure) {
      runs.cancel(run);
      run.completion().handle((reply, error) -> null).toCompletableFuture().join();
      throw failure;
    }
  }

  @RequiredArgsConstructor
  @Getter
  enum Result {
    READY("Matrix SDK 0.8.0 and its native binary verified for all boards."),
    UNAVAILABLE("Codex unavailable. Check its executable in App settings → Harnesses."),
    CODEX("Codex could not finish. Check its sign-in, sandbox support and service access."),
    TIMEOUT("Codex timed out. Check download access or increase the Codex run timeout."),
    NODE("Check that Node.js 24 or newer and npm are on the service PATH."),
    DOWNLOAD("Download failed. Check access to the npm registry and GitHub release assets."),
    PLATFORM("Check that the SDK provides a native binary for this operating system and CPU."),
    FAILED("Installation failed. Check Node.js, npm and download access, then try again."),
    VERIFICATION("SDK verification failed. Check the native download and Node.js 24+ support."),
    STORAGE("Check private Matrix storage permissions and the service temporary directory.");

    private final String message;
  }
}
