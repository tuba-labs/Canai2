package org.tubalabs.canai.integration.ai.codex;

import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.tubalabs.canai.integration.ai.HarnessRequest;

/** A fresh package workspace. Ordinary workspace-write would also allow reading private files. */
final class CodexSdkSandbox {
  private static final Set<String> PROCESS = Set.of("PATH", "SYSTEMROOT", "WINDIR", "PATHEXT",
      "COMSPEC", "HOME", "USERPROFILE", "LOCALAPPDATA", "APPDATA", "TEMP", "TMP", "TMPDIR",
      "CODEX_HOME", "CODEX_API_KEY", "OPENAI_API_KEY");

  private CodexSdkSandbox() {
  }

  static List<String> options(HarnessRequest request) {
    final String tools = request.nodeTools().map(node -> read(node.executable())
        + read(node.npmCli().getParent().getParent())).orElse("");
    final String home = literal(request.workspace());
    // Never combine a permission profile with --sandbox (which would override the profile).
    // Legacy elevated Windows sandboxes require root reads. MXC supports this narrow profile.
    return List.of("--ephemeral", "--ignore-user-config", "--ignore-rules", "--strict-config",
        "-c", "approval_policy='never'", "-c", "default_permissions='matrix'",
        "-c", "permissions.matrix.filesystem={':minimal'='read',':workspace_roots'='write'"
            + tools + "}",
        "-c", "features.network_proxy=true", "-c", "permissions.matrix.network.enabled=true",
        "-c", "permissions.matrix.network.domains={'nodejs.org'='allow','www.nodejs.org'='allow',"
            + "'registry.npmjs.org'='allow','registry.npmjs.com'='allow','api.github.com'='allow',"
            + "'github.com'='allow','release-assets.githubusercontent.com'='allow',"
            + "'objects.githubusercontent.com'='allow',"
            + "'github-releases.githubusercontent.com'='allow'}",
        "-c", "windows.sandbox='mxc'", "-c", "web_search='disabled'",
        "-c", "features.apps=false", "-c", "features.hooks=false",
        "-c", "features.multi_agent=false", "-c", "features.memories=false",
        "-c", "project_doc_max_bytes=0", "-c", "mcp_servers={}",
        "-c", "shell_environment_policy.include_only=['PATH','SYSTEMROOT','WINDIR','PATHEXT',"
            + "'COMSPEC','NPM_CONFIG_CACHE','CANAI_NODE','CANAI_NPM_CLI','TMP','TEMP','TMPDIR']",
        "-c", "shell_environment_policy.set={HOME=" + home + ",USERPROFILE=" + home
            + ",APPDATA=" + home + ",LOCALAPPDATA=" + home + "}");
  }

  private static String read(Path path) {
    return "," + literal(path) + "='read'";
  }

  private static String literal(Path path) {
    final String value = path.toAbsolutePath().toString();
    if (value.contains("'") || value.chars().anyMatch(Character::isISOControl)) {
      throw new IllegalArgumentException("Invalid sandbox path.");
    }
    return "'" + value + "'";
  }

  static void isolate(ProcessBuilder builder, HarnessRequest request) {
    final Map<String, String> environment = builder.environment();
    environment.keySet().removeIf(name -> !PROCESS.contains(name.toUpperCase(Locale.ROOT)));
    final Path workspace = request.workspace().toAbsolutePath();
    environment.put("NPM_CONFIG_CACHE", workspace.resolve(".npm").toString());
    for (final String key : List.of("TEMP", "TMP", "TMPDIR")) {
      environment.put(key, workspace.toString());
    }
    request.nodeTools().ifPresent(tools -> {
      environment.put("CANAI_NODE", tools.executable().toString());
      environment.put("CANAI_NPM_CLI", tools.npmCli().toString());
    });
  }
}
