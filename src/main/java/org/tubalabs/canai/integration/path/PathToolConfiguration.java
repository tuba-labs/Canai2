package org.tubalabs.canai.integration.path;

import java.nio.file.Files;
import java.nio.file.Path;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
@RequiredArgsConstructor
class PathToolConfiguration {
  private final ExecutablePath path;

  @Bean
  PathTool gitPathTool() {
    return command("git", true);
  }

  @Bean
  PathTool sshPathTool() {
    return command("ssh", false);
  }

  @Bean
  PathTool sshKeygenPathTool() {
    return command("ssh-keygen", false);
  }

  @Bean
  PathTool claudePathTool() {
    return command("claude", false);
  }

  @Bean
  PathTool geminiPathTool() {
    return command("gemini", false);
  }

  @Bean
  PathTool copilotPathTool() {
    return command("copilot", false);
  }

  @Bean
  PathTool openCodePathTool() {
    return command("opencode", false);
  }

  @Bean
  PathTool cursorPathTool() {
    return new CommandPathTool("cursor-agent", false,
        () -> path.contains("cursor-agent") || path.contains("agent"));
  }

  @Bean
  PathTool blenderPathTool(@Value("${user.home}") String userHome) {
    final Path home = Path.of(userHome);
    return new CommandPathTool("blender", false, () -> path.contains("blender")
        || BlenderRelease.current().map(release -> release.launcher(home))
            .filter(Files::isRegularFile).filter(Files::isExecutable).isPresent());
  }

  private PathTool command(String command, boolean critical) {
    return new CommandPathTool(command, critical, path);
  }
}
