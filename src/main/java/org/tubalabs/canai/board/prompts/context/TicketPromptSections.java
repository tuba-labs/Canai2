package org.tubalabs.canai.board.prompts.context;

import static org.tubalabs.canai.board.prompts.context.PromptYaml.NODES;
import static org.tubalabs.canai.board.prompts.context.PromptYaml.YAML;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import org.tubalabs.canai.board.knowledge.KnowledgeSnapshot;
import org.tubalabs.canai.board.memories.MemoryService;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.memory.ConnectedMemoryDbo;
import org.tubalabs.canai.board.ticket.memory.TicketMemoryCategoryDbo;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;
import org.tubalabs.canai.board.ticket.testablegoal.TicketTestableGoalDbo;
import org.tubalabs.canai.integration.ai.prompts.PromptInput;
import org.tubalabs.canai.integration.ai.prompts.template.PromptTemplate;

/** Loads the independent records used by one ticket prompt. */
final class TicketPromptSections {
  private final TicketGitRepoStorage store;
  private final Supplier<MemoryService> memories;
  private final Optional<KnowledgeSnapshot> snapshot;
  private final int factLimit;
  private final PromptInput.Draft draft;
  private final TicketId id;
  private final TicketPromptHistory history;
  private final boolean includeTestHistory;
  private List<PromptEntry> entries;
  private ObjectNode knowledge;
  private List<String> selected;
  private List<TicketTestableGoalDbo> goals;

  TicketPromptSections(PromptInput input, TicketGitRepoStorage store,
      Supplier<MemoryService> memories, Instant now, boolean includeTestHistory,
      Optional<KnowledgeSnapshot> snapshot, int factLimit) {
    this.store = store;
    this.memories = memories;
    this.snapshot = snapshot;
    this.factLimit = factLimit;
    this.includeTestHistory = includeTestHistory;
    draft = input instanceof PromptInput.Draft pending ? pending : null;
    id = input instanceof PromptInput.Saved saved ? saved.id()
        : (store == null ? null : draft.ticket().candidateId().orElseThrow());
    history = id == null ? null : new TicketPromptHistory(store, id, now);
  }

  JsonNode section(String name) {
    return switch (name) {
      case "ticket.categories" -> YAML.valueToTree(categories());
      case "categoryInstructions" -> YAML.valueToTree(
          memories.get().categoryInstructions(categories()));
      case "ticket.testableGoals" -> YAML.valueToTree(draft == null
          ? goals().stream().filter(goal -> !goal.archived()).map(TicketTestableGoalDbo::text)
              .toList() : draft.testableGoals());
      case "ticket.attachments" -> YAML.valueToTree(draft == null
          ? store.attachments().repositoryPaths(id) : draft.attachments());
      case "comments" -> history == null ? NODES.arrayNode() : history.comments();
      case "interview" -> history == null ? NODES.arrayNode() : history.interviews();
      case "designDocument" -> store != null
          ? YAML.valueToTree(store.design().getDesignDocument(id)) : NODES.nullNode();
      case "testResults" -> history == null ? NODES.arrayNode() : history.testResults(goals());
      case "productKnowledge", "lessons" -> knowledge().get(name);
      case "maxFactCharacters" -> NODES.numberNode(factLimit);
      case "allCategories" -> YAML.valueToTree(memories.get().listCategories());
      default -> throw new IllegalArgumentException("Unknown ticket prompt section " + name);
    };
  }

  String guidance(boolean includeInstructions, Optional<PromptTemplate> rules) {
    final JsonNode instructions = includeInstructions
        ? section("categoryInstructions") : NODES.arrayNode();
    return CategoryGuidance.render(categories(), instructions, entries(), rules);
  }

  private List<PromptEntry> entries() {
    if (entries == null) {
      final KnowledgeSnapshot source = snapshot.orElseGet(() ->
          KnowledgeSnapshot.of(memories.get(), List.of()));
      entries = PromptMemories.select(source, categories(), connected(), Set.of(), factLimit);
    }
    return entries;
  }

  private ObjectNode knowledge() {
    if (knowledge == null) {
      knowledge = PromptMemories.fields(entries());
    }
    return knowledge;
  }

  private List<String> categories() {
    if (selected == null) {
      final List<String> names = draft == null ? store.categories().list(id).stream()
          .map(TicketMemoryCategoryDbo::categoryId).sorted().toList()
          : draft.categories();
      selected = memories.get().aliases().selection(names).stream().sorted().toList();
    }
    return selected;
  }

  private List<TicketTestableGoalDbo> goals() {
    if (goals == null) {
      goals = store.goals().list(id, includeTestHistory);
    }
    return goals;
  }

  private Set<String> connected() {
    return store != null ? store.memories().list(id).stream().map(ConnectedMemoryDbo::memoryId)
        .collect(Collectors.toSet()) : Set.of();
  }
}
