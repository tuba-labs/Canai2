package org.tubalabs.canai.http;

import jakarta.servlet.http.HttpServletRequest;
import java.util.Set;

final class BoardMutation {
  private BoardMutation() {
  }

  // Match controller mappings, never user-supplied ticket IDs or URL substrings.
  // Mixed-result batches and deliveries record their own accepted changes.
  static boolean matches(String path, HttpServletRequest request) {
    return switch (path) {
      case "/problems/prompts/{key}" -> Set.of("ignore", "warmup")
          .contains(request.getParameter("action"));
      case "/settings/jobs/review/{key}" -> Boolean.parseBoolean(request.getParameter("approve"));
      case "/dreams/{run}/{review}" -> !"INVESTIGATE".equals(request.getParameter("choice"));
      case "/tickets", "/tickets/quick", "/tickets/categories", "/tickets/release-candidate",
          "/ticket-templates", "/ticket-templates/install", "/ticket-templates/delete",
          "/setup", "/setup/discovery", "/dreams/run" -> true;
      case "/settings", "/settings/hooks", "/settings/jobs/knowledge", "/settings/context",
          "/settings/prompt-warning", "/settings/codebase", "/settings/configuration",
          "/settings/appearance", "/settings/health", "/settings/health/run",
          "/settings/permissions/yolo", "/settings/dreaming", "/settings/caching",
          "/settings/prompts", "/settings/youtube/client", "/settings/youtube/enable",
          "/settings/youtube/disable", "/settings/notifications", "/settings/notifications/bots",
          "/settings/notifications/publishing", "/settings/notifications/homepage",
          "/settings/notifications/homepage/replace", "/settings/notifications/matrix",
          "/settings/notifications/matrix/devices/{destination}" -> true;
      case "/knowledge", "/knowledge/new", "/knowledge/audit", "/knowledge/audit/decide",
          "/knowledge/categories", "/knowledge/categories/create", "/knowledge/categories/rename",
          "/knowledge/categories/discover", "/knowledge/merges/manual", "/knowledge/merges/discover",
          "/knowledge/merges/{proposal}/{choice:approve|reject}", "/knowledge/skills/confirm",
          "/knowledge/category-removal/{action:move|delete}", "/knowledge/entries/{entry}/delete",
          "/knowledge/lessons/{lesson}/{action:save|delete}",
          "/knowledge/proposals/{proposal}/{action:accept|reject|remove|replace|create}" -> true;
      default -> ticket(path) || investigation(path);
    };
  }

  private static boolean ticket(String path) {
    final String prefix = "/tickets/{ticketId}/";
    return path.startsWith(prefix) && switch (path.substring(prefix.length())) {
      case "edit", "see", "refresh", "delete", "actions/{action}", "input/{roundId}",
          "input/{roundId}/questions/{questionId}", "goals/first", "goals/{goalId}/verdict",
          "failed-test/{decision:fix|revert}", "comments", "ai-tests/{choice}", "subtasks",
          "invalid-reply/{exchangeId}/{decision:retry|archive}", "cancel", "cancel/retry",
          "execution-error/{exchangeId}/repair", "execution-error/{exchangeId}/rework",
          "execution-error/{exchangeId}/retry", "yolo/ready", "yolo/review", "yolo/accept",
          "maintenance/review", "feature/accept", "review/accept", "health/accept",
          "maintenance/accept", "candidate", "release-candidate/edit",
          "release-candidate/{decision:start|accept|abandon|retry}" -> true;
      default -> false;
    };
  }

  private static boolean investigation(String path) {
    final String prefix = "/investigations/{key}/";
    return path.startsWith(prefix) && switch (path.substring(prefix.length())) {
      case "steer", "messages", "review", "end-interview", "draft", "compact", "retry", "stop",
          "update", "trash", "creation/{turn}", "category", "knowledge/decision", "knowledge",
          "reject-suggestion", "undo-rejection", "promote" -> true;
      default -> false;
    };
  }
}
