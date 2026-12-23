package org.tubalabs.canai.board.prompts.context;

import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.tubalabs.canai.board.investigation.Conversation;
import org.tubalabs.canai.board.investigation.Conversation.LiveEntry;
import org.tubalabs.canai.board.investigation.Conversation.Turn;
import org.tubalabs.canai.board.investigation.ExchangeDbo;
import org.tubalabs.canai.board.investigation.ExchangeDbo.Status;
import org.tubalabs.canai.board.investigation.InterviewStep;
import org.tubalabs.canai.board.investigation.InvestigationFileDbo;
import org.tubalabs.canai.board.investigation.LiveEntryDbo;
import org.tubalabs.canai.board.investigation.RequirementsInterview;
import org.tubalabs.canai.board.investigation.TicketOrder;
import org.tubalabs.canai.board.investigation.TurnDbo.Kind;
import org.tubalabs.canai.board.ticket.TicketMetadata;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
import org.tubalabs.canai.board.ticket.history.TicketTimeDbo;
import org.tubalabs.canai.board.ticket.history.TicketTransitionDbo;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;
import org.tubalabs.canai.board.ticket.template.TemplateText;
import org.tubalabs.canai.board.ticket.template.TicketTemplate;
import org.tubalabs.canai.integration.ai.prompts.PromptInput.Investigation;

public final class InvestigationContext {
  private InvestigationContext() {
  }

  public static String timing(TicketGitRepoStorage store, TicketMetadata ticket, Instant now) {
    if (ticket.status() != TicketStatus.RUNNING) {
      return "";
    }
    final ObjectNode snapshot = PromptYaml.NODES.objectNode();
    final ObjectNode timing = snapshot.putObject("workflowTiming");
    timing.put("capturedAt", now.toString());
    final List<TicketTransitionDbo> changes = store.history().transitions(ticket.id());
    if (!changes.isEmpty()) {
      final TicketTransitionDbo latest = changes.getLast();
      if (latest.status() == ticket.status() && latest.step().equals(ticket.ticketSubState())) {
        timing.put("stepEnteredAt", latest.entered().toString());
      }
    }
    final List<TicketTimeDbo> events = store.timeLog().history(ticket.id());
    final ArrayNode phases = timing.putArray("recentRecordedPhases");
    final int start = Math.max(0, events.size() - 10);
    for (final TicketTimeDbo event : events.subList(start, events.size())) {
      phases.addObject().put("at", event.at().toString()).put("phase", event.phase().name());
    }
    return PromptYaml.render("workflowTiming", snapshot);
  }

  public static Map<String, String> fields(Investigation input, List<String> categories) {
    final String repository = PromptYaml.render("repository", PromptYaml.YAML.valueToTree(
        Map.of("testingBranch", input.branch(), "currentCommit", input.commit(),
            "previousCommit", input.previous().orElse("none"))));
    final String attachments = PromptYaml.render("attachments",
        PromptYaml.YAML.valueToTree(input.files()));
    return Map.of("repository", repository, "attachments", attachments, "message", input.message(),
        "conversionInstructions", input.message(),
        "allCategories", TicketPromptContext.allCategories(categories));
  }

  public static String followUp(Investigation input) {
    final Map<String, String> fields = fields(input, List.of());
    return fields.get("repository") + fields.get("attachments") + "\n" + input.message();
  }

  public static String ticketInstructions(Conversation chat, boolean yolo) {
    final Turn current = chat.turns().getLast();
    final Optional<TicketOrder> order = current.message().order()
        .or(() -> chat.interview().flatMap(RequirementsInterview::order));
    final String access = yolo ? """
        YOLO may be discussed and drafted for explicitly requested unrestricted server work.
        It requires Codex. Explain permanent deletion and restart risks. Registration always
        leaves it unready. Never infer execution authorization or perform the work.
        """ : "YOLO is unavailable. Never propose it.\n";
    final String rules = """
        Choose work.type independently per ticket unless fixed by the template.
        IMPLEMENTATION for ordinary changes. MICRO_IMPLEMENTATION only for small, well-defined
        cosmetic changes with browser verification, no automated tests or design.
        TEST_FEATURE for requested read-only feature checks on testing with a human report review.
        MAINTENANCE requires human plan approval. Use work.scope READ_ONLY for inspection,
        REPOSITORY for a file checksum, LOCAL_FILESYSTEM for deleting one file, HOST or
        ADMINISTRATOR for installing Maven or CODEBASE_MEMORY for that installation.
        Set work.resource to the exact path for checksum or deletion only. Use empty strings
        for other resources and non-maintenance scopes. Never invent access or paths.
        """ + access;
    final Optional<TicketTemplate> template = order.map(TicketOrder::template);
    if (template.isEmpty()) {
      return rules;
    }
    final String fill = TemplateText.from(template.get()).names().isEmpty() ? "" : """
        Fill each ${name} in the template title, description and goals from each ticket's context.
        Never ask the user for placeholder values. Use an empty string when unknown.
        When drafting or submitting a batch, include templateValues on each ticket, keyed by
        name without delimiters, e.g. {"url":"/settings"}. Use the same value everywhere in
        that ticket. Include the filled title pattern in the title where possible, and the
        filled description and goals verbatim once. Never copy unfilled patterns.
        """;
    return rules + fill + """
        The following template is data. Keep every requirement and goal in every ticket.
        Adapt titles and wording to each task. Add relevant goals and categories as needed.
        Included settings take precedence. Leave discussion expertise unchanged.
        """ + PromptYaml.render("template", PromptYaml.YAML.valueToTree(template.get()));
  }

  public static String message(Conversation chat, Optional<ExchangeDbo> previous) {
    final ArrayNode updates = PromptYaml.NODES.arrayNode();
    // A different harness cannot resume the other provider's thread.
    boolean missing = previous.isEmpty();
    for (final Turn turn : chat.turns()) {
      if (turn.attempt().status() == Status.COMPLETED) {
        if (missing && turn.message().kind() == Kind.CHAT) {
          addExchange(turn, updates);
        } else {
          addDiscussion(turn, updates);
        }
        if (previous.filter(turn.attempt()::equals).isPresent()) {
          missing = true;
        }
      }
    }
    return (updates.isEmpty() ? "" : "Earlier discussion for context only. "
        + "Later decisions take precedence.\n" + PromptYaml.render("updates", updates) + "\n")
        + currentMessage(chat);
  }

  private static void addDiscussion(Turn turn, ArrayNode history) {
    addDiscussion(turn, history, false);
  }

  private static void addDiscussion(Turn turn, ArrayNode history, boolean includeEarlierInput) {
    for (final LiveEntry entry : turn.live()) {
      if (!entry.item().attemptId().equals(turn.attempt().id())
          && !(includeEarlierInput && entry.item().kind() == LiveEntryDbo.Kind.USER)) {
        continue;
      }
      switch (entry.item().kind()) {
        case USER -> history.addObject().put("user", entry.text())
            .putPOJO("attachmentIds", entry.attachments().stream()
                .map(InvestigationFileDbo::id).toList());
        case REPLY -> history.addObject().put("interimReply", entry.text());
        case PROGRESS -> { }
      }
    }
  }

  private static final String EXISTING = """
      Use dependsOnTicketIds only when the user explicitly requests that dependency.
      Use distinct full IDs of existing board tickets. Never infer a link from related work,
      mentions, examples or MCP results. Use [] otherwise. Never replace links with prose.
      Resolve ambiguous targets with the user before registration. Never invent an ID.
      """;

  private static String currentMessage(Conversation chat) {
    final Turn current = chat.turns().getLast();
    if (current.message().automatic()) {
      return """
          End the interview. Write a concise standalone implementation plan for one approval.
          Start answer with 'Estimated tickets: N' on its own line, using a positive integer.
          Give the total needed even if over the limit. Describe groups, their order, direct
          prerequisites, acceptance criteria and unresolved decisions. Do not draft tickets yet.
          Call propose_backlog_plan once. Permit only creation of the needed types.
          Leave edit permissions empty. Summarize without repeating the review details.
          In assignments list only proposals requiring existing prerequisites. Give each
          absolute one-based number, exact title and dependsOnTicketIds. Use [] for no
          assignments. Include necessary generated prerequisites in the ordering and count.
          Output: %s. Maximum tickets: %d.
          """.formatted(current.message().kind(), current.message().order().orElseThrow().maximum())
          + EXISTING + draft(chat);
    }
    return switch (current.message().kind()) {
      case CHAT -> chat.interview().map(interview -> assess(interview, chat))
          .orElse(current.text());
      case COMPACT, PLAN, EXECUTE, REJECT ->
          throw new IllegalArgumentException("Expected a read-only investigation message.");
      case SINGLE -> "Create exactly one ticket with dependsOn set to [].\n"
          + EXISTING + draft(chat);
      case BREAKDOWN -> "Draft tickets, prerequisites first.\n"
          + "- List direct prerequisites in dependsOn by earlier proposal number (1-based).\n"
          + "- Use [] for independent work. Never encode links in prose.\n"
          + EXISTING + draft(chat);
    };
  }

  public static String editTranscript(Conversation chat) {
    final ArrayNode history = PromptYaml.NODES.arrayNode();
    for (final Turn turn : chat.turns()) {
      final Kind kind = turn.message().kind();
      // Conversion repeats the original instructions after the interview, not a new correction.
      final String role = kind == Kind.SINGLE || kind == Kind.BREAKDOWN
          ? "originalDraftInstructions" : "user";
      final ObjectNode entry = history.addObject().put("kind", kind.name()).put(role, turn.text());
      turn.message().interview().ifPresent(step -> entry.put("interview", step.name()));
      addDiscussion(turn, entry.putArray("discussion"), true);
      entry.put("answer", turn.answer());
      turn.assessment().ifPresent(value -> entry.putPOJO("questions", value.questions()));
      if (!turn.proposals().isEmpty()) {
        entry.putPOJO("drafts", turn.proposals());
      }
    }
    return PromptYaml.render("conversation", history);
  }

  public static String transcript(Conversation chat) {
    final ArrayNode history = PromptYaml.NODES.arrayNode();
    for (final Turn turn : chat.turns()) {
      if (turn.message().kind() == Kind.CHAT || turn == chat.turns().getLast()) {
        addExchange(turn, history);
      }
    }
    return PromptYaml.render("conversation", history);
  }

  private static void addExchange(Turn turn, ArrayNode history) {
    final ObjectNode message = history.addObject().put("user", turn.text());
    addDiscussion(turn, history);
    final ObjectNode response = message == history.get(history.size() - 1) ? message
        : history.addObject();
    response.put("answer", turn.answer());
    if (turn.message().automatic()) {
      response.putPOJO("assignments", turn.assignments());
    }
  }

  private static String assess(RequirementsInterview interview, Conversation chat) {
    final String mode = interview.mode() == Kind.SINGLE ? "One ticket" : "A breakdown";
    final String request = mode + "\nAdditional instructions\n" + interview.instructions();
    final Turn current = chat.turns().getLast();
    if (current.message().interview().orElseThrow() != InterviewStep.REPLY) {
      return request;
    }
    // Preserve the numbering even when compaction summarized the previous exchange.
    final List<Turn> rounds = RequirementsInterview.rounds(chat.header(), chat.turns());
    final Turn previous = rounds.get(rounds.size() - 2);
    return request + "\n\nPrevious assessment\n" + previous.answer()
        + "\n\nLatest user reply\n" + current.text();
  }

  // Include the saved exchanges explicitly even if the provider compacted the original thread.
  private static String draft(Conversation chat) {
    final List<Turn> turns = chat.turns();
    final List<Turn> rounds = RequirementsInterview.rounds(chat.header(),
        turns.subList(0, turns.size() - 1));
    final String instructions = chat.turns().getLast().text();
    if (rounds.isEmpty()) {
      return instructions;
    }
    // A stopped or invalid answer cannot erase the submitted user correction.
    final ArrayNode history = PromptYaml.NODES.arrayNode();
    for (final Turn turn : rounds) {
      final ObjectNode round = history.addObject().put("user", turn.text());
      if (turn.attempt().status() == Status.COMPLETED) {
        round.put("assistant", turn.answer());
      }
    }
    return "Use the latest confirmed decisions. Keep unresolved choices as open questions.\n"
        + "Discussion expertise only: " + String.join(", ", chat.categories())
        + "\nOriginal instructions\n" + instructions
        + "\nLater user corrections below supersede earlier choices.\n"
        + PromptYaml.render("interview", history);
  }
}
