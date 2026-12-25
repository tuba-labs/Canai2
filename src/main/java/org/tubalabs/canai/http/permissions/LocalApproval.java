package org.tubalabs.canai.http.permissions;

import static org.tubalabs.canai.http.permissions.Permission.Enforcement.CANAI;

import java.io.IOException;
import java.util.Optional;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.settings.BoardSettingsManager;
import org.tubalabs.canai.app.settings.DreamSettingsDbo;
import org.tubalabs.canai.app.settings.YoloSettingsDbo;
import org.tubalabs.canai.integration.ai.prompts.PromptType;

record LocalApproval(BoardSettingsManager settings) {
  Optional<Permission> describe(PromptType type, BoardBaseDbo board) throws IOException {
    if (type.yolo()) {
      final String state = board == null ? "Disabled by default · Planning required by default"
          : yolo(settings.yolo(board));
      return Optional.of(new Permission("YOLO on the Canai server", state, CANAI,
          "Anyone with board access can manage YOLO. Approve a read-only plan or, with"
              + " planning off, mark a ticket Ready or send an investigation message to authorize"
              + " one unrestricted attempt with the server account's privileges. Codex could"
              + " permanently delete all server data or restart the server. A plan cannot enforce"
              + " execution limits."));
    }
    if (type == PromptType.DREAMING) {
      final String state = board == null ? "Dreaming and auto-approval off by default"
          : dreaming(settings.dreaming(board));
      return Optional.of(new Permission("Local Dreaming settings", state, CANAI,
          "On demand or on schedule, the read-only agent proposes changes. Canai applies"
              + " eligible findings after review or under local auto-approval. Deletions also"
              + " require automatic approval for the entry type. Regressions need a person."));
    }
    return Optional.empty();
  }

  private static String yolo(YoloSettingsDbo policy) {
    return (policy.enabled() ? "Enabled" : "Disabled")
        + (policy.planningRequired() ? " · Planning required" : " · Planning off");
  }

  private static String dreaming(DreamSettingsDbo policy) {
    return (policy.enabled() ? "Enabled" : "Disabled")
        + " / Automatic Product approval " + policy.approval().products()
        + " / Automatic Lesson approval " + policy.approval().lessons()
        + " / Automatic deletions and merges " + policy.approval().deletions();
  }
}
