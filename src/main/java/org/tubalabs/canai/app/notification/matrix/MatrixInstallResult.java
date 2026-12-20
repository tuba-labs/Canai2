package org.tubalabs.canai.app.notification.matrix;

import com.fasterxml.jackson.databind.JsonNode;
import org.tubalabs.canai.integration.notification.matrix.session.MatrixRuntimeCheck;

/** Only locally authored descriptions can reach the shared status endpoint. */
record MatrixInstallResult(boolean ready, String message) {
  static final MatrixInstallResult FAILED = failure(
      "Installation failed. Check Codex access and retry to repeat the local checks.");
  static final MatrixInstallResult STORAGE = failure(
      "Cannot prepare or save dependencies. Check private Matrix and temporary directory "
          + "permissions, available space and that both locations are outside Git.");
  static final MatrixInstallResult PLATFORM = failure(
      "No managed Node.js release for this platform. Provide Node.js 24+ and npm on the "
          + "service PATH or use a supported operating system and CPU.");

  static MatrixInstallResult failure(String message) {
    return new MatrixInstallResult(false, message);
  }

  static MatrixInstallResult checked(MatrixRuntimeCheck check) {
    return switch (check) {
      case READY -> new MatrixInstallResult(true,
          "Node.js, npm, Matrix SDK 0.8.0 and its native binary verified for all boards.");
      case SDK_FILES -> failure("SDK verification failed. Check that the npm package and GitHub "
          + "release asset downloads are complete and unmodified, then retry.");
      case NODE_ARCHIVE -> failure("Node.js archive verification failed. Check access to "
          + "nodejs.org and retry without a download cache or filtering proxy.");
      case NODE_EXTRACTION -> failure("Node.js extraction failed. Check system tar, directory "
          + "permissions and free space, then retry.");
      case NODE_TOOLS -> failure("Node.js or npm check failed. Check local execution permissions, "
          + "platform support and the service PATH, then retry.");
      case NATIVE_LOAD -> failure("Native SDK load failed. Check CPU and system library "
          + "compatibility and allow native execution in the runtime directory.");
    };
  }

  static MatrixInstallResult diagnostic(JsonNode reply) {
    if (!reply.path("status").asText().equals("failed")) {
      return FAILED;
    }
    final String operation = switch (reply.path("operation").asText()) {
      case "node" -> "Node.js setup";
      case "npm" -> "npm setup";
      case "sdk" -> "Matrix SDK installation";
      case "native" -> "Native binary download";
      case "load" -> "Native SDK load";
      default -> "Installation";
    };
    final String action = switch (reply.path("cause").asText()) {
      case "sandbox" -> "Check Codex permission profile support and Windows MXC availability.";
      case "network" -> "Check proxy and download access to nodejs.org, npm and GitHub.";
      case "tls" -> "Check certificate trust and the download proxy for the Canai service.";
      case "permissions" -> "Allow Codex sandbox commands and temporary file execution.";
      case "space" -> "Free space on the temporary and runtime volumes.";
      case "platform", "incompatible" -> "Check operating system, CPU and library compatibility.";
      case "integrity" -> "Check for incomplete or modified release downloads.";
      case "extract" -> "Check archive tools and temporary directory access.";
      default -> "Check Codex sandbox support and access to official downloads.";
    };
    return failure(operation + " failed. " + action + " Then retry.");
  }
}
