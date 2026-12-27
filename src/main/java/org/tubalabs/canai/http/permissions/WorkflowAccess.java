package org.tubalabs.canai.http.permissions;

import static org.tubalabs.canai.http.permissions.Permission.Enforcement.CANAI;
import static org.tubalabs.canai.http.permissions.Permission.Enforcement.INSTRUCTION;

import java.util.ArrayList;
import java.util.List;
import org.tubalabs.canai.integration.ai.prompts.PromptType;

record WorkflowAccess(PromptType type, boolean boardTools) {
  boolean leases() {
    return boardTools && type.allowsResourceLeases(type.access());
  }

  boolean testing() {
    return type.integratesTesting();
  }

  List<Permission> describe() {
    final List<Permission> rows = new ArrayList<>();
    if (boardTools) {
      rows.add(new Permission("Board knowledge", "Read Product knowledge and Lessons", CANAI,
          "Board tools supply approved decisions and advisory guidance. A pinned knowledge"
              + " revision keeps the evidence consistent for the run."));
      rows.add(new Permission("Ticket history", "Read this board’s tickets", CANAI,
          "The agent can search active and archived tickets and read live details, comments,"
              + " designs, tests and history to check earlier decisions."));
    } else {
      rows.add(new Permission("Board tools", "No managed board connection", CANAI,
          "Canai provides no tools to query knowledge or ticket history for this run."
              + " The prompt can still contain supplied context."));
    }
    if (leases()) {
      rows.add(new Permission("Resource leases", "Canai limits simultaneous grants", CANAI,
          "Canai queues requests across boards and binds each lease to the active run"
              + " to share CPU and memory capacity."));
    }
    if (type.usesResourceLeases()) {
      if (boardTools) {
        rows.add(new Permission("Test timings", "Report measured cases", CANAI,
            "The active run can submit case timings or import fresh Surefire reports from its"
                + " workspace. Canai stores measurements locally for this board’s Dashboard."));
      }
      rows.add(new Permission("Intensive operations", "Request a lease first", INSTRUCTION,
          "The agent must wait for a grant before builds, test suites or app launches and"
              + " release it afterwards. Canai does not intercept commands to enforce this."));
      publication(rows);
    }
    if (type.maintenance()) {
      rows.add(new Permission("Maintenance", "Canai performs the approved operation", CANAI,
          "The read-only agent plans, confirms or verifies. Canai checks the plan and target"
              + " against a single-use human approval before making changes."));
    }
    switch (type) {
      case DREAM_UPDATE -> rows.add(new Permission("Product knowledge", "Direct update", CANAI,
          "Choosing Update knowledge authorizes Canai to save the generated wording for"
              + " the reviewed entry if its revision still matches."));
      case ADVICE -> rows.add(new Permission("Decisions", "Advice only", CANAI,
          "Only people can change requirements, submit decisions, approve tests or resume work."));
      case REPAIR -> rows.add(new Permission("Repair", "Canai validates and applies the repair",
          CANAI, "The agent may propose the offered operation or stop. Canai checks the scope"
              + " and performs and verifies an accepted repair."));
      case TICKET_CLASSIFICATION -> rows.add(new Permission("Ticket categories",
          "Match existing names", CANAI, "Canai validates the suggested names against the"
              + " current catalog before recording matches on the ticket."));
      case INSTRUCTION_DRAFT -> rows.add(new Permission("Instructions", "Draft only", CANAI,
          "Only selected Lessons accompany the editor text and request. Accepting a suggestion"
              + " updates the draft. Saving requires a separate action."));
      case SUMMARY_REWRITE -> rows.add(new Permission("Knowledge summaries", "Suggestions only",
          CANAI, "The design engine receives a saved summary and entry text. Only accepted"
              + " changes are saved when you apply the review."));
      case PRODUCT_DISCOVERY -> rows.add(new Permission("Product knowledge",
          "Suggestions require human approval", CANAI,
          "Canai queues new entries for the selected category for individual review."));
      case CATEGORY_DISCOVERY -> rows.add(new Permission("Category merges",
          "Suggestions require human approval", CANAI,
          "Canai queues proposals so a reviewer can decide which category survives."));
      case YOLO_EXECUTE -> rows.add(new Permission("Task scope", "Follow the authorized task",
          INSTRUCTION, "The plan cannot technically constrain a running process. Disabling"
              + " YOLO pauses queued work but leaves running processes active."));
      default -> { }
    }
    return List.copyOf(rows);
  }

  private void publication(List<Permission> rows) {
    if (testing()) {
      rows.add(new Permission("Git publication", "Agent pushes to testing", INSTRUCTION,
          "Canai prepares the ticket branch. The agent integrates and verifies the changes,"
              + " pushes to the configured testing branch and reports the commit in its reply."
              + " Human acceptance remains separate."));
      return;
    }
    rows.add(new Permission("Git publication", "Canai verifies and publishes", CANAI,
        "The agent prepares the local result. Canai checks the commits and target before"
            + " updating the remote branch."));
    rows.add(new Permission("Direct Git actions", "No direct push or tag", INSTRUCTION,
        "The prompt tells the agent to leave remote changes to Canai so verification runs first."
            + " This instruction alone cannot block a shell command."));
  }
}
