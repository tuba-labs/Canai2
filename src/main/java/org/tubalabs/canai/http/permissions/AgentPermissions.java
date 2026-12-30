package org.tubalabs.canai.http.permissions;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.settings.BoardSettingsManager;
import org.tubalabs.canai.board.BoardSettingsDbo;
import org.tubalabs.canai.integration.ai.EngineChoice;
import org.tubalabs.canai.integration.ai.Harness;
import org.tubalabs.canai.integration.ai.HarnessRegistry;
import org.tubalabs.canai.integration.ai.prompts.PromptType;

/** Resolve settings without preparing a workspace, opening a tool connection or reading prompts. */
@Component
@RequiredArgsConstructor
public final class AgentPermissions {
  private final BoardSettingsManager settings;
  private final HarnessRegistry harnesses;

  public PermissionGuide describe(PromptType type, BoardBaseDbo board) {
    if (type == PromptType.CATEGORY_CHECK || type == PromptType.RELEASE_CANDIDATE) {
      return PermissionGuide.unavailable("No current workflow launches this template.");
    }
    try {
      final BoardSettingsDbo defaults = board == null
          ? settings.loadAppDefaults() : settings.loadTicketDefaults(board);
      final ActivityHarness activity = new ActivityHarness(type, defaults);
      final Optional<Harness> selected = activity.suggested().map(EngineChoice::harness)
          .flatMap(harnesses::find);
      final Optional<Permission> local = new LocalApproval(settings).describe(type, board);
      if (selected.isEmpty()) {
        return unavailable("No registered harness selected.", "", local);
      }
      final Harness harness = selected.orElseThrow();
      final Optional<String> reason = activity.unavailable(harness);
      if (reason.isPresent()) {
        return unavailable(reason.orElseThrow(), harness.name(), local);
      }
      final List<Permission> agent = new AgentAccess(type, harness).describe();
      final WorkflowAccess workflow = new WorkflowAccess(type, type != PromptType.FACT_REWRITE
          && type != PromptType.FACT_SPLIT
          && type != PromptType.KNOWLEDGE_AUDIT
          && type.connectsBoard(harness, type.access(), type.operation()));
      final List<Permission> rows = new ArrayList<>();
      local.ifPresent(rows::add);
      rows.addAll(workflow.describe());
      final String summary = (harness.enabled() ? "" : "Execution unavailable. Configured for ")
          + agent.getFirst().value()
          + (harness.automaticReview(type.access()) ? " · Automatic review" : "")
          + (workflow.testing() ? " · Git push to testing" : "")
          + local.map(row -> " · " + row.value()).orElse("");
      return new PermissionGuide(harness.name(), summary, agent, List.copyOf(rows),
          workflow.leases());
    } catch (final IOException | IllegalArgumentException e) {
      return PermissionGuide.unavailable("Cannot read settings. Check the saved configuration.");
    }
  }

  private static PermissionGuide unavailable(String reason, String name,
      Optional<Permission> local) {
    return new PermissionGuide(name, "Execution unavailable. " + reason, List.of(),
        local.stream().toList(), false);
  }
}
