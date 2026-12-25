package org.tubalabs.canai.app.ticket.execution;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.UUID;
import org.springframework.context.ApplicationContext;
import org.springframework.context.ApplicationEvent;
import org.springframework.context.ApplicationListener;
import org.springframework.context.PayloadApplicationEvent;
import org.tubalabs.canai.app.agent.AgentClient;
import org.tubalabs.canai.app.agent.AgentObservation;
import org.tubalabs.canai.app.agent.RunDetached;
import org.tubalabs.canai.app.agent.RunSubmission;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.app.restart.AdmissionOpened;
import org.tubalabs.canai.app.restart.RestartAdmission;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptRequestDbo;
import org.tubalabs.canai.integration.ai.EngineChoice;
import org.tubalabs.canai.integration.ai.HarnessRequest.Access;
import org.tubalabs.canai.integration.ai.HarnessRequest.Operation;
import org.tubalabs.canai.integration.ai.HarnessResult;
import org.tubalabs.canai.integration.ai.TokenUsage;
import org.tubalabs.canai.integration.ai.prompts.PromptType;

/** Real launcher, admission, agent JVM, Codex adapter and MCP. No Git workflow or model calls. */
record DeploymentAgentProbe(Path root) implements ApplicationListener<ApplicationEvent> {
  @Override
  public void onApplicationEvent(ApplicationEvent event) {
    if (event instanceof PayloadApplicationEvent<?> payload
        && payload.getPayload() instanceof AdmissionOpened
        && event.getSource() instanceof ApplicationContext context) {
      final RestartAdmission admission = context.getBean(RestartAdmission.class);
      if (!admission.acceptingWork()) {
        return;
      }
      if (Files.exists(root.resolve("hold-work"))) {
        holdWork(admission);
        return;
      }
      final RestartAdmission.Permit worker = admission.worker().orElseThrow();
      Thread.startVirtualThread(() -> {
        try (worker) {
          while (!Files.exists(root.resolve("trigger"))) {
            if (admission.detaching() || !admission.acceptingWork()) {
              return;
            }
            Thread.sleep(100);
          }
          if (!Files.exists(root.resolve("collected"))) {
            collect(context);
          }
        } catch (final RunDetached expected) {
          // The replacement will attach by ID.
        } catch (final Exception failure) {
          failure.printStackTrace();
        }
      });
    }
  }

  private void holdWork(RestartAdmission admission) {
    final RestartAdmission.Permit worker = admission.worker().orElseThrow();
    final RestartAdmission.Permit chat = admission.interactive(
        RestartAdmission.Operation.INVESTIGATION);
    Thread.startVirtualThread(() -> {
      try (worker; chat) {
        while (Files.exists(root.resolve("hold-work"))) {
          Thread.sleep(100);
        }
        Files.writeString(root.resolve("completed-work"), "finished",
            StandardOpenOption.CREATE_NEW);
      } catch (final Exception failure) {
        throw new IllegalStateException(failure);
      }
    });
  }

  private void collect(ApplicationContext context) throws IOException {
    final AgentClient client = context.getBean(AgentClient.class);
    final Path id = root.resolve("run-id");
    final AgentObservation run;
    if (Files.exists(id)) {
      run = client.attach(UUID.fromString(Files.readString(id)));
    } else {
      final BoardBaseDbo board = context.getBean(BoardBaseService.class).find("fixture")
          .orElseThrow();
      final TicketPromptRequestDbo request = new TicketPromptRequestDbo(
          new TicketId("CA-261220-ABC234"), UUID.randomUUID(), PromptType.IMPLEMENTATION,
          "Offline handover", new EngineChoice("codex", null, null), OffsetDateTime.now(),
          Optional.of("a".repeat(40)));
      Files.writeString(id, request.id().toString());
      run = client.submit(new RunSubmission(board, request, root.toString(),
          root.resolve("offline-run").toString(), Access.WORKSPACE_WRITE,
          Operation.PROMPT, Duration.ofMinutes(9)));
    }
    final HarnessResult result = run.collect();
    // The recorded run must span the handover, even when the new owner starts quickly.
    final long blocked = Files.getLastModifiedTime(root.resolve("finish")).toMillis()
        - Files.getLastModifiedTime(root.resolve("blocked")).toMillis();
    final long elapsed = run.measurement().orElseThrow().timing().elapsedMs();
    if (blocked <= 0 || elapsed < blocked) {
      throw new IllegalStateException("Recorded " + elapsed + " ms for a " + blocked + " ms wait");
    }
    // Codex exec reports tokens on completion. Incremental samples are optional.
    final TokenUsage expected = new TokenUsage(9, OptionalLong.of(4), 2);
    if (!client.testingTools() || !result.usage().orElseThrow().equals(expected)
        || run.finished() == null || run.startup().isEmpty()
        || run.usage().internal().getOrDefault("acquire_resource_lease", 0L) != 1
        || run.usage().internal().getOrDefault("release_resource_lease", 0L) != 1) {
      throw new IllegalStateException("Missing testing tools, timing or usage.");
    }
    Files.writeString(root.resolve("collected"), ProcessHandle.current().pid() + " "
        + result.response(), StandardOpenOption.CREATE_NEW);
    client.acknowledge(UUID.fromString(Files.readString(id)));
  }
}
