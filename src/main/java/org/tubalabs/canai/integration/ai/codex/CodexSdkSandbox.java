package org.tubalabs.canai.integration.ai.codex;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** A fresh package workspace. Ordinary workspace-write would also allow reading private files. */
final class CodexSdkSandbox {
  private static final Set<String> PROCESS = Set.of("PATH", "SYSTEMROOT", "WINDIR", "PATHEXT",
      "COMSPEC", "HOME", "USERPROFILE", "LOCALAPPDATA", "APPDATA", "TEMP", "TMP", "TMPDIR",
      "CODEX_HOME", "CODEX_API_KEY", "OPENAI_API_KEY");

  private CodexSdkSandbox() {
  }

  static List<String> options() {
    // Never combine a permission profile with --sandbox (which would override the profile).
    return List.of("--ephemeral", "--ignore-user-config", "--ignore-rules", "--strict-config",
        "-c", "approval_policy='never'", "-c", "default_permissions='matrix'",
        "-c", "permissions.matrix.filesystem={':minimal'='read',':workspace_roots'='write'}",
        "-c", "features.network_proxy=true", "-c", "permissions.matrix.network.enabled=true",
        "-c", "permissions.matrix.network.domains={'registry.npmjs.org'='allow',"
            + "'github.com'='allow','release-assets.githubusercontent.com'='allow',"
            + "'objects.githubusercontent.com'='allow'}",
        "-c", "windows.sandbox='elevated'", "-c", "web_search='disabled'",
        "-c", "features.apps=false", "-c", "features.hooks=false",
        "-c", "features.multi_agent=false", "-c", "features.memories=false",
        "-c", "project_doc_max_bytes=0", "-c", "mcp_servers={}",
        "-c", "shell_environment_policy.include_only=['PATH','SYSTEMROOT','WINDIR','PATHEXT',"
            + "'COMSPEC','NPM_CONFIG_CACHE','TMP','TEMP','TMPDIR']");
  }

  static void isolate(ProcessBuilder builder) {
    final Map<String, String> environment = builder.environment();
    environment.keySet().removeIf(name -> !PROCESS.contains(name.toUpperCase(Locale.ROOT)));
    environment.put("NPM_CONFIG_CACHE", builder.directory().toPath().resolve(".npm").toString());
  }
}
