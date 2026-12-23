package org.tubalabs.canai.integration.git;

import java.util.Locale;
import org.tubalabs.canai.tools.CanaiDirectory;

/** A regular file at a pinned tree. Never expose links, agent configuration or board data. */
public record DreamFile(String path, String blob) {
  public static boolean eligible(String path) {
    final String lower = path.toLowerCase(Locale.ROOT);
    final String name = lower.substring(lower.lastIndexOf('/') + 1);
    return !lower.startsWith(CanaiDirectory.NAME + "/")
        && !lower.startsWith(".codex/") && !lower.startsWith(".agents/")
        && !name.matches("agents(?:\\.override)?\\.md[. ]*")
        && !name.matches(".*\\.(png|jpg|jpeg|gif|ico|webp|woff2?|ttf|pdf|zip|jar|exe|dll|mp4|webm)")
        && !name.matches("\\.env(?:\\..*)?|.*\\.(pem|p12|key)")
        && !path.isBlank() && !path.contains("\\") && !path.contains(":")
        && path.chars().noneMatch(Character::isISOControl);
  }
}
