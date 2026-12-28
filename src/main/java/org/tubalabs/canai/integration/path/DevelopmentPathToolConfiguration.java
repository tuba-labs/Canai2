package org.tubalabs.canai.integration.path;

import java.util.List;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.beans.factory.support.BeanDefinitionBuilder;
import org.springframework.beans.factory.support.BeanDefinitionRegistryPostProcessor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
class DevelopmentPathToolConfiguration {
  private static final List<String> COMMANDS = List.of(
      "java", "javac", "mvn", "gradle",
      "node", "npm", "npx", "pnpm", "yarn", "bun", "deno",
      "python", "python3", "py", "pip", "pip3", "uv", "poetry",
      "go", "dotnet", "cargo", "rustc",
      "make", "cmake", "ninja", "gcc", "g++", "clang", "clang++",
      "docker", "podman", "kubectl",
      "rg", "jq", "gh", "curl", "wget",
      "ffmpeg", "ffprobe",
      "sh", "bash", "pwsh", "powershell", "tar", "zip", "unzip");

  @Bean
  static BeanDefinitionRegistryPostProcessor developmentPathToolRegistrar() {
    return registry -> {
      for (final String command : COMMANDS) {
        final BeanDefinition tool = BeanDefinitionBuilder
            .genericBeanDefinition(CommandPathTool.class)
            .addConstructorArgValue(command)
            .addConstructorArgValue(false)
            .addConstructorArgReference("executablePath")
            .getBeanDefinition();
        registry.registerBeanDefinition(command + "PathTool", tool);
      }
    };
  }
}
