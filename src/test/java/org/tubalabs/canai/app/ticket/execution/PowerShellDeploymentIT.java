package org.tubalabs.canai.app.ticket.execution;

import static org.assertj.core.api.Assertions.assertThat;

import com.sun.tools.attach.VirtualMachine;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.Arrays;
import java.util.concurrent.TimeUnit;
import java.util.jar.Attributes;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import java.util.jar.Manifest;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import javax.management.ObjectName;
import javax.management.remote.JMXConnector;
import javax.management.remote.JMXConnectorFactory;
import javax.management.remote.JMXServiceURL;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.context.event.ApplicationStartedEvent;
import org.springframework.context.ApplicationListener;
import org.springframework.context.PayloadApplicationEvent;
import org.tubalabs.canai.CanaiApplication;
import org.tubalabs.canai.app.agent.AgentServiceMBean;
import org.tubalabs.canai.app.deployment.DeploymentTick;
import org.tubalabs.canai.app.restart.DeploymentLifecycle;
import org.tubalabs.canai.app.restart.OwnershipAcquired;
import org.tubalabs.canai.board.BoardSettingsDbo;
import org.tubalabs.canai.board.investigation.InvestigationStore;
import org.tubalabs.canai.board.ticket.TicketDbo;
import org.tubalabs.canai.board.ticket.TicketDraft;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketPriority;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;
import org.tubalabs.canai.integration.ai.EngineChoice;

@Tag("manual-integration")
@EnabledOnOs(OS.WINDOWS)
class PowerShellDeploymentIT {
  @Test
  void waitsForWorkAndDeploysTheRevisionPublishedDuringDrain(@TempDir Path directory)
      throws Exception {
    exerciseLauncher(directory, false);
  }

  @Test
  @Tag("extreme")
  @EnabledIfSystemProperty(named = "canai.deployment.extreme", matches = "true")
  void slowClientSurvivesUpgradesAndRollback(@TempDir Path directory) throws Exception {
    exerciseLauncher(directory, true);
  }

  private static void exerciseLauncher(Path directory, boolean fullLifecycle) throws Exception {
    final Path jar = directory.resolve("fixture.jar");
    writeAppJar(jar);
    final Path log = directory.resolve("deployment.log");
    final ProcessBuilder launch = new ProcessBuilder("powershell.exe", "-NoProfile",
        "-NonInteractive", "-ExecutionPolicy", "Bypass", "-File",
        "src/test/powershell/deployment-drain.ps1", directory.toString());
    if (fullLifecycle) {
      launch.command().add("-FullLifecycle");
    }
    final Path runtime = directory.resolve("runtime");
    final Path checkout = Files.createDirectories(runtime.resolve("boards/fixture/checkout"));
    final TicketGitRepoStorage store = new TicketGitRepoStorage(checkout,
        date -> new TicketId("CA-261220-ABC235"), Clock.systemUTC(),
        () -> BoardSettingsDbo.builder().build());
    final EngineChoice engine = new EngineChoice("codex", null, null);
    final TicketDbo ticket = store.tickets().createTicket(new TicketDraft("Show deployment status",
        "", TicketPriority.MEDIUM, false, engine, engine));
    store.tickets().saveTicket(ticket.toBuilder().status(TicketStatus.TEST).build());
    final InvestigationStore chats = new InvestigationStore(checkout);
    launch.environment().put("CANAI_FIXTURE_INVESTIGATION",
        chats.create("Handover").id().toString());
    launch.environment().put("CANAI_RUNTIME_DIR", runtime.toString());
    launch.environment().put("CANAI_ENGINE_ENABLED", "false");
    launch.environment().put("JAVA_HOME", System.getProperty("java.home"));
    // This scenario launches many short-lived app and JMX control JVMs.
    launch.environment().merge("JAVA_TOOL_OPTIONS", "-XX:TieredStopAtLevel=1",
        (options, flag) -> options + " " + flag);
    if (!fullLifecycle) {
      // The ordinary scenario checks the handover, so bound the final browser stream drain.
      launch.environment().merge("JAVA_TOOL_OPTIONS",
          "-Dspring.lifecycle.timeout-per-shutdown-phase=2s",
          (options, flag) -> options + " " + flag);
    }
    final Process process = launch.redirectErrorStream(true).redirectOutput(log.toFile()).start();
    try {
      final boolean exited = process.waitFor(14, TimeUnit.MINUTES);
      final String output = new String(Files.readAllBytes(log), StandardCharsets.UTF_8);
      assertThat(exited).as("Launcher timed out%n%s", output).isTrue();
      assertThat(process.exitValue()).as("Launcher log%n%s", output).isZero();
      assertThat(output).contains("switchProbeGapMs", "sampledWritePauseMs", "browserRecoveryMs");
      output.lines().filter(line -> line.contains("switchProbeGapMs")
          || line.contains("Write pause")).forEach(System.out::println);
    } finally {
      if (process.isAlive()) {
        process.descendants().toList().reversed().forEach(ProcessHandle::destroyForcibly);
        process.destroyForcibly();
      }
    }
  }

  private static void writeAppJar(Path jar) throws IOException {
    final Manifest manifest = new Manifest();
    final Attributes attributes = manifest.getMainAttributes();
    attributes.put(Attributes.Name.MANIFEST_VERSION, "1.0");
    attributes.put(Attributes.Name.MAIN_CLASS, Fixture.class.getName());
    final String classpath = Arrays.stream(System.getProperty("java.class.path")
        .split(Pattern.quote(File.pathSeparator))).map(Path::of)
        .map(path -> path.toUri().toASCIIString()).collect(Collectors.joining(" "));
    attributes.put(Attributes.Name.CLASS_PATH, classpath);
    try (final JarOutputStream output = new JarOutputStream(Files.newOutputStream(jar), manifest)) {
      for (final Class<?> type : new Class<?>[] {DeploymentLifecycle.class, AgentServiceMBean.class}) {
        final String entry = type.getName().replace('.', '/') + ".class";
        output.putNextEntry(new JarEntry(entry));
        try (final InputStream bytes = type.getResourceAsStream("/" + entry)) {
          bytes.transferTo(output);
        }
        output.closeEntry();
      }
    }
  }

  public static class Fixture {
    public static void main(String[] args) throws Exception {
      if ("--agent-service".equals(args[0])) {
        if (Files.exists(Path.of("../legacy"))) {
          LegacyAgentFixture.serve();
          return;
        }
        CanaiApplication.main(args);
        return;
      }
      if ("issue".equals(args[0])) {
        final VirtualMachine machine = VirtualMachine.attach(args[1]);
        try {
          final JMXServiceURL url = new JMXServiceURL(machine.startLocalManagementAgent());
          try (final JMXConnector client = JMXConnectorFactory.connect(url)) {
            System.out.print(client.getMBeanServerConnection().invoke(
                new ObjectName("org.tubalabs.canai:type=BoardMcp"), "issue",
                new Object[] {"fixture"}, new String[] {String.class.getName()}));
          }
        } finally {
          machine.detach();
        }
        return;
      }
      final Path root = Path.of(System.getenv("CANAI_RUNTIME_DIR")).getParent();
      final SpringApplication app = new SpringApplication(CanaiApplication.class);
      app.addInitializers(new DeploymentTick(root.resolve("deployment-tick")));
      app.addListeners((ApplicationListener<ApplicationStartedEvent>) event -> {
        try {
          while (Files.exists(root.resolve("warming"))) {
            Thread.sleep(50);
          }
        } catch (final InterruptedException e) {
          Thread.currentThread().interrupt();
          throw new IllegalStateException(e);
        }
        if (Files.exists(root.resolve("fail-ready"))) {
          throw new IllegalStateException("Deliberate readiness failure");
        }
      });
      app.addListeners(event -> {
        if (event instanceof PayloadApplicationEvent<?> payload
            && payload.getPayload() instanceof OwnershipAcquired
            && root.resolve("fail-activation").toFile().delete()) {
          throw new IllegalStateException("Deliberate activation failure");
        }
      });
      app.addListeners(new DeploymentAgentProbe(root));
      app.run(args);
    }
  }
}
