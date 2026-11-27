package org.tubalabs.canai.integration.path;

import lombok.RequiredArgsConstructor;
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

  private PathTool command(String command, boolean critical) {
    return new CommandPathTool(command, critical, path);
  }
}
