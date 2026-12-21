package org.tubalabs.canai.app.restart;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.app.mcp.McpUsage;

@Tag("automated-integration")
@SpringBootTest(properties = {"canai.standby=true", "canai.engine.enabled=true"})
@AutoConfigureMockMvc
@DirtiesContext
class StandbyTest {
  @TempDir
  static Path home;

  @DynamicPropertySource
  static void runtime(DynamicPropertyRegistry settings) {
    settings.add("CANAI_RUNTIME_DIR", () -> home.resolve("runtime").toString());
  }

  @Test
  void onlyACommittedInstanceCanOpenTheLatestRegistration(@Autowired MockMvc mvc,
      @Autowired RestartAdmission admission, @Autowired DeploymentLifecycle lifecycle,
      @Autowired BoardBaseService boards, @Autowired McpUsage usage,
      @Autowired Optional<StandaloneShutdown> shutdown)
      throws Exception {
    assertThat(shutdown).isEmpty();
    assertThat(lifecycle.status()).startsWith("STANDBY ");
    mvc.perform(get("/restart/status")).andExpect(status().isOk());
    mvc.perform(get("/restart/session")).andExpect(status().isServiceUnavailable());
    mvc.perform(post("/markdown/preview")).andExpect(status().isServiceUnavailable());
    mvc.perform(get("/settings")).andExpect(status().isServiceUnavailable());
    assertThat(admission.background()).isEmpty();
    assertThat(admission.reconciliation()).isEmpty();
    assertThat(admission.worker()).isEmpty();
    assertThatThrownBy(() -> admission.interactive(RestartAdmission.Operation.REWRITE))
        .isInstanceOf(RestartPendingException.class);
    assertThat(usage.trackingStarted()).isEmpty();
    assertThat(home.resolve("runtime")).doesNotExist();

    final Path registration = Files.createDirectories(home.resolve("runtime/boards/new"));
    Files.writeString(registration.resolve("settings.yml"),
        "id: new\nname: New board\ngitPath: fixture\n");
    lifecycle.activate();
    assertThat(usage.trackingStarted()).isPresent();
    assertThat(home.resolve("runtime/mcp-usage/tracking.yml")).isRegularFile();
    assertThat(admission.write()).isEmpty();
    assertThat(admission.reconciliation()).isEmpty();
    lifecycle.commit();
    admission.reconciliation().orElseThrow().close();
    assertThat(boards.find("new").orElseThrow().name()).isEqualTo("New board");
    mvc.perform(get("/restart/session")).andExpect(status().isOk());
    mvc.perform(post("/markdown/preview").contentType("text/plain").content("ok"))
        .andExpect(status().isOk());
    lifecycle.prepare();
    lifecycle.resume();
    admission.reconciliation().orElseThrow().close();
    lifecycle.prepare();
    lifecycle.relinquish();
    assertThat(admission.reconciliation()).isEmpty();
    lifecycle.resume();
    admission.reconciliation().orElseThrow().close();
    lifecycle.prepare();
    lifecycle.relinquish();
    lifecycle.retire();
    assertThat(admission.reconciliation()).isEmpty();
  }
}
