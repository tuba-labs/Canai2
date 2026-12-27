package org.tubalabs.canai.app.deployment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.tubalabs.canai.app.agent.AgentClient;
import org.tubalabs.canai.app.deployment.AgentInstallation.Target;
import org.tubalabs.canai.app.restart.RestartAdmission;

class AgentUpgradeTest {
  private final AgentClient client = mock(AgentClient.class);
  private final AgentInstallation installation = mock(AgentInstallation.class);
  private final UpgradeLauncher launcher = mock(UpgradeLauncher.class);
  private final TestDeployment deployment = mock(TestDeployment.class);
  private final RestartAdmission admission = new RestartAdmission();
  private final UUID owner = admission.status().instance();
  private final long pid = ProcessHandle.current().pid();
  private final AgentUpgrade upgrade = new AgentUpgrade(Optional.of(client), pid, installation,
      launcher, deployment, admission);

  @BeforeEach
  void install(@TempDir Path directory) throws IOException {
    when(installation.state()).thenReturn(directory);
    when(deployment.reserveUpgrade()).thenAnswer(invocation -> admission.reserveUpgrade());
  }

  @Test
  void checksInvestigationPermissionsSeparatelyFromTicketSupport() {
    when(client.canLaunch()).thenReturn(true);
    when(client.supportsInteractiveMcp()).thenReturn(true);
    when(client.supportsCommandApprovals()).thenReturn(false, true);

    final AgentUpgrade.Status limited = upgrade.status();
    assertThat(limited.label()).isEqualTo("Agent outdated");
    assertThat(limited.message()).contains("investigation chat");
    assertThat(limited.available()).isTrue();
    final AgentUpgrade.Status ready = upgrade.status();
    assertThat(ready.label()).isEqualTo("Agent compatible");
    assertThat(ready.message()).isEmpty();
  }

  @Test
  void onlyOneUpgradeAndNoSuccessFromTheSubmissionOrEvenAZeroExit() throws Exception {
    final Target target = mock(Target.class);
    when(installation.verify(pid)).thenReturn(target);
    final CompletableFuture<Integer> job = new CompletableFuture<>();
    when(launcher.start(target)).thenReturn(job);
    assertThat(upgrade.status().label()).isEqualTo("Agent outdated");
    assertThat(upgrade.request(UUID.randomUUID()).available()).isFalse();
    assertThat(upgrade.request(owner).pending()).isTrue();
    assertThat(admission.worker()).isEmpty();
    assertThat(upgrade.request(owner).available()).isFalse();
    verify(launcher).start(target);
    job.complete(0);
    assertThat(upgrade.status().message()).contains("failed", "upgrade-*.err");
    assertThat(admission.acceptingWork()).isTrue();
  }

  @Test
  void refusesBusyOrMismatchedInstallationsAndDistinguishesCheckFailure() throws Exception {
    when(deployment.busy()).thenReturn(true, false);
    assertThat(upgrade.request(owner).available()).isFalse();
    when(installation.verify(pid)).thenThrow(new IOException());
    assertThat(upgrade.request(owner).message()).contains("origin", "testing branch");
    when(client.canLaunch()).thenThrow(new IllegalStateException());
    assertThat(upgrade.request(owner).label()).isEqualTo("Agent check failed");
    assertThat(admission.acceptingWork()).isTrue();
    verifyNoInteractions(launcher);
  }
}
