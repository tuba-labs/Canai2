package org.tubalabs.canai.http.permissions;

import static org.tubalabs.canai.http.permissions.Permission.Enforcement.CANAI;
import static org.tubalabs.canai.http.permissions.Permission.Enforcement.REVIEW;
import static org.tubalabs.canai.http.permissions.Permission.Enforcement.SANDBOX;

import java.util.ArrayList;
import java.util.List;
import org.tubalabs.canai.integration.ai.Harness;
import org.tubalabs.canai.integration.ai.HarnessRequest.Operation;
import org.tubalabs.canai.integration.ai.prompts.PromptType;

record AgentAccess(PromptType type, Harness harness) {
  List<Permission> describe() {
    if (type.operation() == Operation.TEXT_ONLY) {
      return List.of(
          new Permission("Input", "Isolated text only", CANAI,
              "Canai supplies the text in a fresh, empty workspace to keep project files and"
                  + " previous conversations out of the decision."),
          new Permission("Files", "Empty workspace only", SANDBOX,
              "Read-only access to the empty directory excludes repository and other host files."),
          new Permission("Commands and network", "No tools or web search", SANDBOX,
              "The harness disables shell commands and external tools so the model uses only"
                  + " the supplied evidence. The model request still goes to the provider."),
          new Permission("Approvals", "No escalation", SANDBOX,
              "The agent cannot request broader access during this turn."));
    }
    return switch (type.access()) {
      case WORKSPACE_WRITE -> write();
      case READ_ONLY -> read();
      case YOLO -> List.of(
          new Permission("Files and commands", "Unrestricted execution", SANDBOX,
              "Codex runs without a sandbox on the Canai server. With sufficient server account"
                  + " privileges it can permanently delete all server data or restart the server."),
          new Permission("Network and approvals", "No routine permission prompts", SANDBOX,
              "Codex bypasses approvals. It can use the server account’s network"
                  + " access, send data and act on malicious instructions from a website."));
      case REPOSITORY_CLEANUP -> List.of(
          new Permission("Repository", "Ticket branch cleanup", SANDBOX,
              "The cleanup harness can remove unpublished work. Its runtime controls file,"
                  + " command, network and approval limits."));
    };
  }

  private List<Permission> read() {
    final boolean streaming = type == PromptType.INVESTIGATION || type == PromptType.ADVICE
        || type == PromptType.INVESTIGATION_INTERVIEW;
    final boolean chat = type == PromptType.INVESTIGATION && "codex".equals(harness.id());
    return List.of(
        new Permission("Files", chat ? "Read-only by default" : "Read-only", SANDBOX,
            "The agent can inspect files to inform its answer. Read-only blocks writes but"
                + " can allow reads outside the repository, including personal files."),
        new Permission("Commands", "Read-only inspection", SANDBOX, chat
            ? "Permitted inspections run without asking. In ordinary chat, Codex can request"
                + " one command outside the sandbox without enabling YOLO. It can change files,"
                + " launch processes or send data with the Canai server account’s permissions."
            : "Shell commands can search files and inspect history within the sandbox."
                + " Read-only does not disable commands."),
        new Permission("Network", "Restricted by the harness", SANDBOX,
            (streaming ? "Codex blocks network access for sandboxed shell commands. " : "")
                + "For command-line runs, network limits follow the harness configuration."
                + " These limits do not isolate the model provider or connected tools."),
        chat
            ? new Permission("Approvals", "One command or MCP action at a time", CANAI,
                "Anyone with board access, including remote users, can choose Allow once or"
                    + " Decline in chat. The first decision wins. Approval covers one run of"
                    + " the displayed command, arguments and working directory. Repeating it"
                    + " needs fresh approval. MCP actions can spend credits or use connected"
                    + " accounts. Stopping or finishing clears pending requests.")
            : new Permission("Approvals", "No interactive approval", SANDBOX,
                "To keep the run unattended, Codex rejects requests that need a person."
                    + " Other harnesses apply their own approval policy."));
  }

  private List<Permission> write() {
    final List<Permission> rows = new ArrayList<>();
    rows.add(new Permission("Files", "Workspace write", SANDBOX,
        "The agent can edit the isolated checkout to prepare and verify changes. Reads can"
            + " extend outside the repository. Other writable locations depend on the runtime."));
    if (type.operation().hasReportDirectory()) {
      rows.add(new Permission("Additional directory", "Writable report directory", SANDBOX,
          "Canai adds a separate folder for public screenshots and video so they stay out"
              + " of the source checkout."));
    }
    rows.add(new Permission("Commands", "Run workspace commands", SANDBOX,
        "The agent can inspect changes and run checks within sandbox limits."));
    rows.add(new Permission("Network", "Restricted by the harness", SANDBOX,
        "Shell network access depends on the active sandbox and runtime configuration."
            + " Connected tools and the model provider use separate connections."));
    rows.add(harness.automaticReview(type.access())
        ? new Permission("Approvals", "Eligible requests go to a separate AI reviewer", REVIEW,
            "The reviewer can allow or deny broader access so work can continue unattended."
                + " Routine commands inside the sandbox do not require this review.")
        : new Permission("Approvals", "Harness policy", SANDBOX,
            "The harness decides whether commands can request wider access to finish the work."));
    return List.copyOf(rows);
  }
}
