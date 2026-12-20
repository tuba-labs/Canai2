package org.tubalabs.canai.app.restart;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.tubalabs.canai.app.restart.RestartAdmission.Operation;
import org.tubalabs.canai.app.restart.RestartAdmission.Permit;
import org.tubalabs.canai.app.runtime.CanaiRuntimeDirectory;
import org.tubalabs.canai.app.settings.YamlSettingsStore;
import org.tubalabs.canai.tools.RepositoryYaml;

class WorkSettingsServiceTest {
  private final RestartAdmission admission = new RestartAdmission();
  private final YamlSettingsStore yaml = new YamlSettingsStore(RepositoryYaml.builder().build());

  @ParameterizedTest
  @ValueSource(booleans = {true, false})
  void appliesStartPolicyOnlyOnFirstOwnership(boolean enableOnStart, @TempDir Path home)
      throws Exception {
    final CanaiRuntimeDirectory runtime = new CanaiRuntimeDirectory(home.toString(), "");
    final WorkSettingsService settings = new WorkSettingsService(runtime, yaml, admission);
    settings.start();
    assertThat(admission.acceptingWork()).isTrue();
    final WorkSettingsDbo pause = new WorkSettingsDbo(true, enableOnStart, "Maintenance");
    try (final Permit worker = admission.worker().orElseThrow()) {
      settings.save(pause);
      assertThat(admission.worker()).isEmpty();
      assertThat(admission.status().workers()).isOne();
      try (final Permit write = admission.write().orElseThrow();
           final Permit ai = admission.interactive(Operation.ADVICE)) {
        assertThat(admission.status().reason()).isEqualTo("Maintenance");
      }
    }
    admission.prepare();
    admission.request();
    admission.seal();
    settings.start();
    admission.open();
    assertThat(admission.worker()).isEmpty();

    final RestartAdmission replacement = new RestartAdmission();
    replacement.starting();
    new WorkSettingsService(runtime, yaml, replacement).start();
    assertThat(replacement.worker()).isEmpty();
    replacement.open();
    assertThat(replacement.acceptingWork()).isEqualTo(enableOnStart);
    assertThat(replacement.workSettings()).isEqualTo(pause.toBuilder()
        .paused(!enableOnStart).build());
  }

  @Test
  void cannotOverrideDeploymentOrApplyAnUnsavedChange(@TempDir Path home) throws Exception {
    final CanaiRuntimeDirectory runtime = new CanaiRuntimeDirectory(home.toString(), "");
    final WorkSettingsService settings = new WorkSettingsService(runtime, yaml, admission);
    admission.prepare();
    settings.save(WorkSettingsDbo.DEFAULT);
    assertThat(admission.worker()).isEmpty();
    admission.open();
    assertThat(admission.acceptingWork()).isTrue();
    Files.delete(runtime.path().resolve("work-settings.yml"));
    Files.createDirectory(runtime.path().resolve("work-settings.yml"));
    assertThatThrownBy(() -> settings.save(new WorkSettingsDbo(true, false, "")))
        .isInstanceOf(IOException.class);
    assertThat(admission.acceptingWork()).isTrue();
  }
}
