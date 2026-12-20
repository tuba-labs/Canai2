package org.tubalabs.canai.integration.node;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** No inherited npm credentials, shell, Node options, or output in the application log. */
final class NodeCommand {
  private static final Pattern VERSION = Pattern.compile("v?(\\d+)\\.\\d+\\.\\d+.*");

  boolean compatible(Path directory, int minimum, String... command) throws IOException {
    return succeeds(builder(directory, command), minimum);
  }

  static boolean extract(Path directory, String tar, String archive) throws IOException {
    return succeeds(builder(directory, tar, "-xf", archive)
        .redirectOutput(ProcessBuilder.Redirect.DISCARD), 0);
  }

  private static ProcessBuilder builder(Path directory, String... command) {
    final ProcessBuilder builder = new ProcessBuilder(command).directory(directory.toFile())
        .redirectError(ProcessBuilder.Redirect.DISCARD);
    final Map<String, String> environment = builder.environment();
    environment.keySet().removeIf(key -> !Set.of("PATH", "SYSTEMROOT", "WINDIR")
        .contains(key.toUpperCase(Locale.ROOT)));
    environment.put("HOME", directory.toString());
    environment.put("USERPROFILE", directory.toString());
    environment.put("NPM_CONFIG_CACHE", directory.resolve(".npm").toString());
    environment.put("NPM_CONFIG_UPDATE_NOTIFIER", "false");
    environment.put("NPM_CONFIG_OFFLINE", "true");
    return builder;
  }

  private static boolean succeeds(ProcessBuilder builder, int minimum) throws IOException {
    final Process process;
    try {
      process = builder.start();
    } catch (final IOException unavailable) {
      return false;
    }
    try {
      process.getOutputStream().close();
      if (!process.waitFor(45, TimeUnit.SECONDS) || process.exitValue() != 0) {
        return false;
      }
      if (minimum == 0) {
        return true;
      }
      final String output = new String(process.getInputStream().readNBytes(128),
          StandardCharsets.UTF_8).strip();
      final Matcher version = VERSION.matcher(output);
      return version.matches() && version.group(1).length() <= 4
          && Integer.parseInt(version.group(1)) >= minimum;
    } catch (final InterruptedException interrupted) {
      Thread.currentThread().interrupt();
      throw new IOException("Interrupted local runtime check.", interrupted);
    } finally {
      if (process.isAlive()) {
        process.destroyForcibly().onExit().join();
      }
    }
  }
}
