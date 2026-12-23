package org.tubalabs.canai.app.maintenance;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Locale;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.app.codebase.CodebaseExecutable;
import org.tubalabs.canai.app.runtime.CanaiRuntimeDirectory;

/** Only release assets pinned here can be installed. MCP bundles are ZIP archives. */
@Component
@RequiredArgsConstructor
class CodebaseDistribution {
  private static final String BASE = "https://github.com/DeusData/codebase-memory-mcp/"
      + "releases/download/v" + CodebaseExecutable.VERSION + "/codebase-memory-mcp-";
  private final CanaiRuntimeDirectory runtime;

  CodebaseArchive archive() {
    return new CodebaseArchive(runtime.path(), sha256(), this::download);
  }

  static String asset() {
    final String arch = switch (System.getProperty("os.arch")) {
      case "amd64", "x86_64" -> "amd64";
      case "aarch64", "arm64" -> "arm64";
      default -> throw new IllegalArgumentException("Unsupported CPU.");
    };
    final String os = System.getProperty("os.name").toLowerCase(Locale.ROOT);
    if (os.startsWith("windows")) {
      return "windows-" + arch + ".zip";
    }
    if (os.startsWith("mac")) {
      return "darwin-" + arch + ".mcpb";
    }
    if (os.equals("linux")) {
      return "linux-" + arch + "-portable.mcpb";
    }
    throw new IllegalArgumentException("Unsupported platform.");
  }

  static String sha256() {
    return switch (asset()) {
      case "windows-amd64.zip" ->
          "8b73424bf60e94f74ab8a87476d69f999c6285400ef9e3e42cf391e7ad5f5f1e";
      case "windows-arm64.zip" ->
          "5408391ec265530c1bd7c6f50a7f913ab9db9aafdc69ad8a2968c65d20377a27";
      case "linux-amd64-portable.mcpb" ->
          "60ede36a096f2b22a4d7fe6937619bdfc0f7ea9d26a12efa6461cdfbdad0d7a3";
      case "linux-arm64-portable.mcpb" ->
          "859935b49e7dc5ea1a3fb87f3ee74822b25f43f774aa4d1f16ccd577de16efc5";
      case "darwin-amd64.mcpb" ->
          "14b0faccb27749d94b2343c063ddacc58e9acda7887cb1734ecbf2bbb3cd062d";
      case "darwin-arm64.mcpb" ->
          "c4ccf94893fc510452de153e0bc786f597c784e5ed792f4d20dbccfad468200d";
      default -> throw new IllegalArgumentException("Unsupported package.");
    };
  }

  static String description() {
    return "Install Codebase Memory " + CodebaseExecutable.VERSION
        + " with bundled CBM Lens. No separate packages or dependencies to install."
        + "\nSource " + BASE + asset() + "\nSHA-256 " + sha256()
        + "\nReuse the verified archive or download it over HTTPS and cache it locally."
        + "\nCreate directories as needed. Stage and run the executable with --version"
        + " in the target directory, then install it and compare the installed bytes."
        + "\nPATH, agent configuration and automatic indexing stay unchanged.";
  }

  private byte[] download() throws IOException {
    final HttpRequest request = HttpRequest.newBuilder(URI.create(BASE + asset()))
        .timeout(Duration.ofMinutes(3)).build();
    try (final HttpClient client = HttpClient.newBuilder()
        .followRedirects(HttpClient.Redirect.NORMAL).build()) {
      final HttpResponse<InputStream> response =
          client.send(request, HttpResponse.BodyHandlers.ofInputStream());
      try (final InputStream input = response.body()) {
        if (response.statusCode() != 200) {
          throw new IOException("Codebase Memory release unavailable.");
        }
        return input.readNBytes(CodebaseArchive.LIMIT);
      }
    } catch (final InterruptedException interrupted) {
      Thread.currentThread().interrupt();
      throw new IOException("Download interrupted.", interrupted);
    }
  }
}
