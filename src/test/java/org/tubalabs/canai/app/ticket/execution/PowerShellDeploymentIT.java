package org.tubalabs.canai.app.ticket.execution;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.concurrent.TimeUnit;
import java.util.jar.Attributes;
import java.util.jar.JarOutputStream;
import java.util.jar.Manifest;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;
import org.tubalabs.canai.CanaiApplication;

@Tag("manual-integration")
@EnabledOnOs(OS.WINDOWS)
class PowerShellDeploymentIT {
  @Test
  void waitsForWorkAndDeploysTheRevisionPublishedDuringDrain(@TempDir Path directory)
      throws Exception {
    final Path jar = directory.resolve("fixture.jar");
    writeAppJar(jar);
    final Path log = directory.resolve("deployment.log");
    final ProcessBuilder launch = new ProcessBuilder("powershell.exe", "-NoProfile",
        "-NonInteractive", "-ExecutionPolicy", "Bypass", "-File",
        "src/test/powershell/deployment-drain.ps1", directory.toString());
    launch.environment().put("CANAI_RUNTIME_DIR", directory.resolve("runtime").toString());
    launch.environment().put("CANAI_ENGINE_ENABLED", "false");
    launch.environment().put("JAVA_HOME", System.getProperty("java.home"));
    final Process process = launch.redirectErrorStream(true).redirectOutput(log.toFile()).start();
    try {
      final boolean exited = process.waitFor(2, TimeUnit.MINUTES);
      final String output = new String(Files.readAllBytes(log), StandardCharsets.UTF_8);
      assertThat(exited).as("Launcher timed out%n%s", output).isTrue();
      assertThat(process.exitValue()).as("Launcher log%n%s", output).isZero();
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
    attributes.put(Attributes.Name.MAIN_CLASS, CanaiApplication.class.getName());
    final String classpath = Arrays.stream(System.getProperty("java.class.path")
        .split(Pattern.quote(File.pathSeparator))).map(Path::of)
        .map(path -> path.toUri().toASCIIString()).collect(Collectors.joining(" "));
    attributes.put(Attributes.Name.CLASS_PATH, classpath);
    try (final JarOutputStream output = new JarOutputStream(Files.newOutputStream(jar), manifest)) {
      output.finish();
    }
  }
}
