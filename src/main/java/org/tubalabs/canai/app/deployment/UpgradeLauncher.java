package org.tubalabs.canai.app.deployment;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.app.deployment.AgentInstallation.Target;

/** Run this release's controller against the existing state and lock, even for legacy hooks. */
@Component
class UpgradeLauncher {
  CompletableFuture<Integer> start(Target target) throws IOException {
    final Path directory = Files.createTempDirectory(target.state(), "upgrade-");
    for (final String file : List.of("restart-test.ps1", "canai-process.ps1",
        "canai-proxy.ps1", "canai-releases.ps1", "StopCanai.java")) {
      try (final InputStream source = new ClassPathResource("launcher/" + file).getInputStream()) {
        Files.copy(source, directory.resolve(file));
      }
    }
    return DeploymentLauncher.launch(target.state(), "upgrade", List.of("-File",
        directory.resolve("restart-test.ps1").toString(), "-Action", "upgrade-agent",
        "-Owner", target.app().instance().toString(), "-Source", target.source().toString(),
        "-StateDirectory", target.state().toString(), "-Branch", target.branch(),
        "-Port", Integer.toString(target.app().publicPort()), "-ExpectedOrigin", target.origin()));
  }
}
