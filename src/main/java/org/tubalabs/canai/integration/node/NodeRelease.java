package org.tubalabs.canai.integration.node;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import java.util.Properties;
import org.springframework.core.io.ClassPathResource;

public record NodeRelease(String archive, String sha256) {
  public static Optional<NodeRelease> local() throws IOException {
    final String os = System.getProperty("os.name");
    final String arch = switch (System.getProperty("os.arch")) {
      case "aarch64", "arm64" -> "arm64";
      case "amd64", "x86_64" -> "x64";
      case "s390x" -> "s390x";
      default -> "unknown";
    };
    final String platform;
    if (os.startsWith("Windows")) {
      platform = "win-" + arch + ".zip";
    } else if (os.startsWith("Mac")) {
      platform = "darwin-" + arch + ".tar.gz";
    } else if (os.startsWith("Linux")) {
      final boolean musl = arch.equals("x64") && Files.exists(Path.of("/lib/ld-musl-x86_64.so.1"))
          && !Files.exists(Path.of("/lib64/ld-linux-x86-64.so.2"));
      platform = "linux-" + arch + (musl ? "-musl" : "") + ".tar.gz";
    } else {
      return Optional.empty();
    }
    final Properties releases = new Properties();
    try (final InputStream input =
        new ClassPathResource("matrix/node-sha256.properties").getInputStream()) {
      releases.load(input);
    }
    return releases.stringPropertyNames().stream().filter(name -> name.endsWith("-" + platform))
        .map(name -> new NodeRelease(name, releases.getProperty(name))).findFirst();
  }

  public String url() {
    return "https://nodejs.org/dist/" + archive.split("-")[1] + "/" + archive;
  }

  NodeTools tools(Path directory) {
    final boolean windows = archive.endsWith(".zip");
    final Path home = directory.resolve(archive.substring(0, archive.indexOf(windows
        ? ".zip" : ".tar.gz")));
    return new NodeTools(home.resolve(windows ? "node.exe" : "bin/node"),
        home.resolve((windows ? "" : "lib/") + "node_modules/npm/bin/npm-cli.js"));
  }
}
