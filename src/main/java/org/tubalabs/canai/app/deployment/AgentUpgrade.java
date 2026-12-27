package org.tubalabs.canai.app.deployment;

import java.io.IOException;
import java.nio.file.Files;
import java.util.Optional;
import java.util.UUID;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.tubalabs.canai.app.agent.AgentClient;
import org.tubalabs.canai.app.deployment.AgentInstallation.RunningDbo;
import org.tubalabs.canai.app.deployment.AgentInstallation.Target;
import org.tubalabs.canai.app.restart.RestartAdmission;
import org.tubalabs.canai.app.restart.RestartAdmission.Permit;

@Service
@Slf4j
public class AgentUpgrade {
  private static final String INVALID = "Check the launcher files, running receipts, origin and "
      + "testing branch. Reinstall the launcher with the same settings if needed.";
  private static final String FAILED = "Upgrade failed. Check upgrade-*.err and upgrade-*.log "
      + "in the launcher folder before retrying.";
  private final Optional<AgentClient> client;
  private final long pid;
  private final AgentInstallation installation;
  private final UpgradeLauncher launcher;
  private final TestDeployment deployments;
  private final RestartAdmission admission;
  private boolean pending;
  private String message = "";

  public AgentUpgrade(Optional<AgentClient> client, @Value("${canai.agent.pid:0}") long pid,
      AgentInstallation installation, UpgradeLauncher launcher, TestDeployment deployments,
      RestartAdmission admission) {
    this.client = client;
    this.pid = pid;
    this.installation = installation;
    this.launcher = launcher;
    this.deployments = deployments;
    this.admission = admission;
  }

  public synchronized Status status() {
    if (client.isEmpty()) {
      return new Status("", "", false, false);
    }
    if (ProcessHandle.of(pid).filter(ProcessHandle::isAlive).isEmpty()) {
      return unavailable("Agent unavailable", "Check the agent process and agent-errors.log.");
    }
    final boolean canLaunch;
    final boolean compatible;
    try {
      final AgentClient agent = client.orElseThrow();
      canLaunch = agent.canLaunch();
      compatible = canLaunch && agent.supportsInteractiveMcp() && agent.supportsCommandApprovals();
    } catch (final RuntimeException failure) {
      return unavailable("Agent check failed", "Check the local JMX connection and agent logs.");
    }
    final String label = compatible ? "Agent compatible" : "Agent outdated";
    try {
      final RunningDbo app = installation.running(pid);
      final String progress = progress(app, compatible);
      if (!pending && deployments.busy()) {
        return unavailable(label, "Another deployment is underway.");
      }
      final String detail = progress.isEmpty() && canLaunch && !compatible
          ? "Upgrade the agent for investigation chat approvals, including shell commands."
              + " Ticket work can continue."
          : progress;
      return new Status(label, detail, !pending, pending);
    } catch (final IOException | RuntimeException failure) {
      return unavailable(label, INVALID);
    }
  }

  private String progress(RunningDbo app, boolean compatible) throws IOException {
    if (!message.isEmpty()) {
      return message;
    }
    if (Files.isRegularFile(installation.state().resolve("upgrade.json"))) {
      final UpgradeDbo result = installation.read("upgrade.json", UpgradeDbo.class);
      if (!pending && "verified".equals(result.phase()) && app.instance().equals(result.instance())
          && app.commit().equals(result.commit()) && pid == result.agent() && compatible) {
        return "Upgrade verified at " + app.commit().substring(0, 10) + ".";
      }
      if (!pending && "failed".equals(result.phase())) {
        return FAILED;
      }
      if (app.instance().equals(result.instance())) {
        return switch (result.phase()) {
          case "draining" -> "Waiting for active work on all boards to finish.";
          case "building" -> "Building Canai and the agent from the testing branch.";
          default -> pending ? "Upgrade requested. Checking the running installation."
              : "Upgrade unconfirmed. Check the launcher logs.";
        };
      }
    }
    return pending ? "Upgrade requested. Checking the running installation." : "";
  }

  public synchronized Status request(UUID owner) {
    final Status current = status();
    if (!current.available()) {
      return current;
    }
    if (!owner.equals(admission.status().instance())) {
      return unavailable(current.label(), "Canai changed. Review the new status before upgrading.");
    }
    final Target target;
    try {
      target = installation.verify(pid);
    } catch (final IOException | RuntimeException invalid) {
      log.warn("Could not verify agent installation", invalid);
      return unavailable(current.label(), INVALID);
    }
    final Optional<Permit> reservation = deployments.reserveUpgrade();
    if (reservation.isEmpty()) {
      return unavailable(current.label(), "Another deployment is underway.");
    }
    final Permit permit = reservation.orElseThrow();
    pending = true;
    message = "";
    try {
      launcher.start(target).whenComplete((exit, error) -> finished(permit, exit, error));
    } catch (final IOException | RuntimeException failure) {
      finished(permit, null, failure);
    }
    return status();
  }

  // A successful full stop ends this JVM. Only a verified replacement can announce success.
  private synchronized void finished(Permit permit, Integer exit, Throwable failure) {
    permit.close();
    pending = false;
    if (failure != null) {
      log.warn("Could not launch agent upgrade", failure);
    }
    message = Integer.valueOf(2).equals(exit) ? "Another deployment is underway." : FAILED;
  }

  private Status unavailable(String label, String reason) {
    return new Status(label, reason, false, pending);
  }

  private record UpgradeDbo(String phase, UUID instance, String commit, long agent) {
  }

  public record Status(String label, String message, boolean available, boolean pending) {
  }
}
