package org.tubalabs.canai.board.prompts.context;

import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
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
import org.tubalabs.canai.integration.ai.prompts.PromptType;
import org.tubalabs.canai.integration.ai.prompts.template.PromptFragments;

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

  public static String ticketInstructions(Conversation chat, boolean yolo,
      PromptFragments fragments) throws IOException {
    final Turn current = chat.turns().getLast();
    final Optional<RequirementsInterview> interview = chat.interview();
    final Optional<TicketOrder> order = current.message().order()
        .or(() -> interview.flatMap(RequirementsInterview::order));
    final Kind output = interview.map(RequirementsInterview::mode).orElse(current.message().kind());
    final String rules = output == Kind.SEQUENTIAL
        ? "Output: one SEQUENTIAL ticket with shared instructions and ordered subtasks.\n"
        : fragments.lines(PromptType.TICKET_TYPES)
        + fragments.lines(yolo ? PromptType.YOLO_AVAILABLE : PromptType.YOLO_UNAVAILABLE);
    final Optional<TicketTemplate> template = order.map(TicketOrder::template);
    if (template.isEmpty()) {
      return rules;
    }
    final String fill = TemplateText.from(template.get()).names().isEmpty() ? ""
        : fragments.lines(PromptType.TEMPLATE_VALUES);
    return rules + fill + fragments.lines(PromptType.TEMPLATE_GUIDANCE)
        + PromptYaml.render("template", PromptYaml.YAML.valueToTree(template.get()));
  }

  public static String message(Conversation chat, Optional<ExchangeDbo> previous,
      PromptFragments fragments) throws IOException {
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
    return (updates.isEmpty() ? "" : fragments.lines(PromptType.HISTORY_GUIDANCE)
        + PromptYaml.render("updates", updates) + "\n")
        + currentMessage(chat, fragments);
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

  private static String currentMessage(Conversation chat, PromptFragments fragments)
      throws IOException {
    final Turn current = chat.turns().getLast();
    if (current.message().automatic()) {
      return fragments.lines(PromptType.BACKLOG_PLAN) + """
          Output: %s. Maximum tickets: %d.
          """.formatted(current.message().kind(), current.message().order().orElseThrow().maximum())
          + fragments.lines(PromptType.EXISTING_DEPENDENCIES) + draft(chat, fragments);
    }
    return switch (current.message().kind()) {
      case CHAT -> chat.interview().map(interview -> assess(interview, chat))
          .orElse(current.text());
      case COMPACT, PLAN, EXECUTE, REJECT ->
          throw new IllegalArgumentException("Expected a read-only investigation message.");
      case SINGLE, SEQUENTIAL, BREAKDOWN -> fragments.lines(current.message().kind().singleTicket()
          ? PromptType.SINGLE_DRAFT : PromptType.BREAKDOWN_DRAFT)
          + fragments.lines(PromptType.EXISTING_DEPENDENCIES) + draft(chat, fragments);
    };
  }

  public static String editTranscript(Conversation chat) {
    final ArrayNode history = PromptYaml.NODES.arrayNode();
    for (final Turn turn : chat.turns()) {
      final Kind kind = turn.message().kind();
      // Conversion repeats the original instructions after the interview, not a new correction.
      final String role = kind.drafting() ? "originalDraftInstructions" : "user";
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
    final String mode = switch (interview.mode()) {
      case SINGLE -> "One ticket";
      case SEQUENTIAL -> "One sequential ticket. Resolve material gaps in the shared task, "
          + "which items to include and their execution order.";
      case BREAKDOWN -> "A breakdown";
      default -> throw new IllegalArgumentException("Expected an interview output.");
    };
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
  private static String draft(Conversation chat, PromptFragments fragments)
      throws IOException {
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
    return fragments.lines(PromptType.INTERVIEW_DECISIONS)
        + "Discussion expertise only: " + String.join(", ", chat.categories())
        + "\nOriginal instructions\n" + instructions
        + "\nLater user corrections below supersede earlier choices.\n"
        + PromptYaml.render("interview", history);
  }
}
