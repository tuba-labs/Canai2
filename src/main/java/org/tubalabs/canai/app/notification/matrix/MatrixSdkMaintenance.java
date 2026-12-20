package org.tubalabs.canai.app.notification.matrix;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Optional;
import java.util.concurrent.TimeoutException;
import java.util.function.BiConsumer;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.tubalabs.canai.app.ai.HarnessRunManager;
import org.tubalabs.canai.integration.ai.AgentException;
import org.tubalabs.canai.integration.ai.AgentExitException;
import org.tubalabs.canai.integration.ai.EngineChoice;
import org.tubalabs.canai.integration.ai.Harness;
import org.tubalabs.canai.integration.ai.HarnessRegistry;
import org.tubalabs.canai.integration.ai.HarnessRequest;
import org.tubalabs.canai.integration.ai.HarnessRun;
import org.tubalabs.canai.integration.node.NodeRelease;
import org.tubalabs.canai.integration.node.NodeTools;
import org.tubalabs.canai.integration.notification.matrix.session.MatrixRuntimeCheck;
import org.tubalabs.canai.integration.notification.matrix.session.MatrixSdkStorage;

@Service
@RequiredArgsConstructor
final class MatrixSdkMaintenance {
  private final HarnessRegistry harnesses;
  private final HarnessRunManager runs;
  private final MatrixSdkStorage storage;
  private final ObjectMapper json;

  MatrixInstallResult install(BiConsumer<Integer, String> progress) throws IOException {
    final Optional<Harness> codex = harnesses.find("codex").filter(Harness::enabled);
    if (codex.isEmpty()) {
      return MatrixInstallResult.failure(
          "Codex unavailable. Check its executable in App settings → Harnesses.");
    }
    try (final MatrixSdkStaging staging = new MatrixSdkStaging(storage.prepare())) {
      final Path checks = Files.createDirectory(staging.directory().resolve("checks"));
      Optional<NodeTools> tools = storage.existing(checks);
      progress.accept(8, tools.isPresent() ? "Reusing Node.js and npm…" : "Preparing Node.js…");
      String correction = "";
      for (int attempt = 0; attempt < 2; attempt++) {
        final boolean retry = attempt > 0;
        final Optional<NodeRelease> download = tools.isPresent()
            ? Optional.empty() : NodeRelease.local();
        if (tools.isEmpty() && download.isEmpty()) {
          return MatrixInstallResult.PLATFORM;
        }
        final Path run = Files.createDirectory(staging.directory().resolve("run-" + attempt));
        final Path workspace = Files.createDirectory(run.resolve("workspace"));
        final String prompt = MatrixInstallPrompt.render(download, correction);
        final JsonNode reply = stage(codex.get(), workspace, prompt, tools, progress, retry);
        final MatrixRuntimeCheck check;
        if (reply == null) {
          return MatrixInstallResult.FAILED;
        } else if (reply.path("status").asText().equals("staged")) {
          progress.accept(retry ? 99 : 88, "Checking release files, Node.js and native loading…");
          check = storage.publish(workspace, checks, tools);
        } else if (tools.isPresent() && !retry && incompatible(reply)) {
          check = MatrixRuntimeCheck.NODE_TOOLS;
        } else {
          return MatrixInstallResult.diagnostic(reply);
        }
        final MatrixInstallResult result = MatrixInstallResult.checked(check);
        if (result.ready() || retry || check == MatrixRuntimeCheck.NODE_EXTRACTION) {
          return result;
        }
        if (check == MatrixRuntimeCheck.NODE_TOOLS) {
          tools = Optional.empty();
        }
        progress.accept(90, "Retrying after a failed verification…");
        correction = "Canai verification failed. " + result.message()
            + " Diagnose and try a corrective approach in this fresh workspace.";
      }
      return MatrixInstallResult.FAILED;
    } catch (final JsonProcessingException malformed) {
      return MatrixInstallResult.failure("Installation failed. Codex returned an unreadable "
          + "result. Check the configured Codex CLI and retry.");
    } catch (final AgentException failure) {
      if (failure.getCause() instanceof TimeoutException) {
        return MatrixInstallResult.failure("Codex timed out. Check download access or increase "
            + "the Codex run timeout.");
      }
      for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
        if (cause instanceof AgentExitException exit) {
          return MatrixInstallResult.failure("Codex exited with code " + exit.exitCode()
              + ". Check CLI sign-in and support for permission profiles and the network proxy.");
        }
      }
      return MatrixInstallResult.failure("Codex could not finish. Check its sign-in, "
          + "sandbox support and service access.");
    }
  }

  private static boolean incompatible(JsonNode reply) {
    final String operation = reply.path("operation").asText();
    return reply.path("status").asText().equals("failed")
        && reply.path("cause").asText().equals("incompatible")
        && (operation.equals("node") || operation.equals("npm"));
  }

  private JsonNode stage(Harness codex, Path workspace, String prompt, Optional<NodeTools> tools,
      BiConsumer<Integer, String> progress, boolean retry) throws JsonProcessingException {
    final HarnessRequest request = new HarnessRequest(new EngineChoice("codex", null, null),
        prompt, workspace, workspace.getParent(), HarnessRequest.Access.MATRIX_SDK,
        update -> update.percent().ifPresent(percent ->
            progress.accept(retry ? 90 + Math.clamp(percent, 0, 85) / 12
                : Math.clamp(percent, 8, 85), stageName(update.message()))))
        .toBuilder().nodeTools(tools).build();
    return json.reader().with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
        .with(DeserializationFeature.FAIL_ON_READING_DUP_TREE_KEY)
        .readTree(execute(codex, request));
  }

  private static String stageName(String message) {
    return switch (message) {
      case "node" -> "Preparing Node.js…";
      case "npm" -> "Checking npm…";
      case "sdk" -> "Installing Matrix SDK 0.8.0…";
      case "native" -> "Downloading the native binary…";
      case "load" -> "Testing native loading…";
      case "repair" -> "Diagnosing and retrying installation…";
      default -> "Installing with Codex…";
    };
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
}
