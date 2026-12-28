package org.tubalabs.canai.app.maintenance;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import org.tubalabs.canai.board.ticket.Maintenance.Scope;
import org.tubalabs.canai.integration.ai.prompts.contract.PromptReply.MaintenancePlan;
import org.tubalabs.canai.integration.path.BlenderRelease;

/** The model can explain a capability but cannot add targets, flags or providers. */
public record MaintenanceOperation(Scope scope, Path target, String fingerprint) {
  public String name() {
    return switch (scope) {
      case READ_ONLY -> "INSPECT";
      case REPOSITORY -> "CHECKSUM";
      case LOCAL_FILESYSTEM -> "DELETE_FILE";
      case CODEBASE_MEMORY -> "INSTALL_CODEBASE_MEMORY";
      case BLENDER -> "INSTALL_BLENDER";
      case HOST, ADMINISTRATOR -> "INSTALL_MAVEN";
    };
  }

  Path staging() {
    final String key = MaintenanceTarget.digest(fingerprint.getBytes(StandardCharsets.UTF_8));
    return target.resolveSibling(".maintenance-" + key.substring(0, 20));
  }

  public String observation() {
    return "Target " + state(target)
        + (scope == Scope.LOCAL_FILESYSTEM ? ". Staging file " + state(staging()) : "");
  }

  private static String state(Path path) {
    if (Files.exists(path, LinkOption.NOFOLLOW_LINKS)) {
      return "present";
    }
    return Files.notExists(path, LinkOption.NOFOLLOW_LINKS) ? "absent" : "unknown";
  }

  public String describe() {
    final String action = switch (scope) {
      case READ_ONLY -> "Read-only inspection. No files will change.";
      case REPOSITORY -> "Calculate and compare the repository file's SHA-256 digest.";
      case LOCAL_FILESYSTEM -> "Move to " + staging() + ", recheck identity, "
          + "permanently delete this file and verify absence.";
      case CODEBASE_MEMORY -> CodebaseDistribution.description();
      case BLENDER -> "Install Blender " + BlenderRelease.VERSION + " for the current user."
          + "\nDownload and check the archive in a temporary folder under the home directory."
          + "\nExtract into a new directory, verify the launcher and remove temporary files."
          + " PATH stays unchanged.";
      case HOST, ADMINISTRATOR -> "Install Apache Maven 3.9.11 for "
          + (scope == Scope.HOST ? "the current user." : "all users.")
          + "\nSource " + MavenDistribution.URL + "\nSHA-256 " + MavenDistribution.SHA256
          + "\nExtract to a new directory and verify installed bytes. PATH stays unchanged.";
    };
    final String identity = switch (scope) {
      case CODEBASE_MEMORY -> "Release cache ";
      case BLENDER -> "Source ";
      default -> "File identity ";
    };
    return "Operation " + name() + " · " + scope + "\n" + action + "\nTarget " + target
        + "\nAccess " + (scope == Scope.ADMINISTRATOR
            ? "Administrator. Requires existing machine installation rights. No automatic elevation."
            : "Current user. No elevation.")
        + (fingerprint.isEmpty() ? "" : "\n" + identity + fingerprint);
  }

  public String review(MaintenancePlan plan) {
    if (!plan.operation().equals(name())) {
      throw new IllegalArgumentException("Plan exceeds the ticket scope.");
    }
    return describe() + "\n\nInspection\n" + plan.inspection()
        + "\n\nExpected effects\n" + plan.effects() + "\n\nVerification\n" + plan.verification();
  }
}
