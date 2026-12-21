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
      return Optional.of(new Permission("Local YOLO settings", state, CANAI,
          "Enable YOLO locally on this board. With planning on, a person must approve the"
              + " read-only plan. With planning off, marking Ready locally authorizes execution."
              + " Each authorization covers one attempt."));
    }
    if (type == PromptType.DREAMING) {
      final String state = board == null ? "Dreaming and auto-approval off by default"
          : dreaming(settings.dreaming(board));
      return Optional.of(new Permission("Local Dreaming settings", state, CANAI,
          "During the scheduled window, the read-only agent proposes changes. Canai applies"
              + " eligible findings after review or under local auto-approval. Removing Product"
              + " knowledge and merging categories always require human approval."));
    }
    return Optional.empty();
  }

  private static String yolo(YoloSettingsDbo policy) {
    return (policy.enabled() ? "Enabled" : "Disabled")
        + (policy.planningRequired() ? " · Planning required" : " · Planning off");
  }

  private static String dreaming(DreamSettingsDbo policy) {
    return (policy.enabled() ? "Enabled" : "Disabled")
        + (policy.autoApprove() ? " · Auto-approval on" : " · Auto-approval off");
  }
}
