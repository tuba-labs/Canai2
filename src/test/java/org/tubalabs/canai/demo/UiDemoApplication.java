package org.tubalabs.canai.demo;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.springframework.boot.SpringApplication;
import org.tubalabs.canai.CanaiApplication;

/** Starts the application against a fresh local board for manual UI testing. */
public final class UiDemoApplication {
  private UiDemoApplication() {
  }

  public static void main(String[] args) throws IOException {
    final Path runtime = Files.createTempDirectory("canai-ui-demo-");
    final SpringApplication application =
        new SpringApplication(CanaiApplication.class, UiDemoConfiguration.class);
    application.run("--spring.config.location=classpath:/web.yml", "--CANAI_RUNTIME_DIR=" + runtime,
        "--CANAI_GITHUB_APP_ID=", "--CANAI_GITHUB_APP_PRIVATE_KEY_FILE=",
        "--CANAI_CODEX_EXECUTABLE=" + runtime.resolve("disabled-codex"));
  }
}
