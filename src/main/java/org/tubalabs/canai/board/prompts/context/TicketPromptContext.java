package org.tubalabs.canai.board.prompts.context;

import com.fasterxml.jackson.databind.JsonNode;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;
import org.tubalabs.canai.board.BoardBranches;
import org.tubalabs.canai.board.knowledge.KnowledgeSnapshot;
import org.tubalabs.canai.board.memories.MemoryDbo;
import org.tubalabs.canai.board.memories.MemoryService;
import org.tubalabs.canai.board.ticket.TicketType;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;
import org.tubalabs.canai.integration.ai.EngineChoice;
import org.tubalabs.canai.integration.ai.prompts.PromptInput;
import org.tubalabs.canai.integration.ai.prompts.PromptWork;
import org.tubalabs.canai.integration.ai.prompts.template.PromptTemplate;

/** A single render resolves only selected fields, sharing reads between overlapping blocks. */
public final class TicketPromptContext {
  private final TicketPromptFacts facts;
  private final TicketPromptSections sections;
  private final PromptWork operation;
  private final BoardBranches branches;
  private final PromptContextValues context = new PromptContextValues(this::field);

  public TicketPromptContext(PromptInput input, TicketGitRepoStorage store,
      Supplier<MemoryService> memories, Instant now, List<String> variables, BoardBranches branches) {
    this(input, store, memories, now, variables, branches, Optional.empty(),
        MemoryDbo.DEFAULT_MAX_FACT_CHARACTERS);
  }

  public TicketPromptContext(PromptInput input, TicketGitRepoStorage store,
      Supplier<MemoryService> memories, Instant now, List<String> variables, BoardBranches branches,
      Optional<KnowledgeSnapshot> snapshot, int factLimit) {
    facts = new TicketPromptFacts(input, store, now);
    sections = new TicketPromptSections(input, store, memories, now,
        variables.contains("testResults"), snapshot, factLimit);
    operation = input instanceof PromptInput.Saved saved ? saved.operation() : PromptWork.empty();
    this.branches = branches;
  }

  public List<EngineChoice> engines() {
    return List.of(facts.designEngine(), facts.implementationEngine());
  }

  public TicketType type() {
    return facts.type();
  }

  public Map<String, String> values(List<String> names) {
    return values(names, false, false, Optional.empty());
  }

  public Map<String, String> values(List<String> names, boolean goalsInContract,
      boolean groupKnowledge, Optional<PromptTemplate> rules) {
    if (goalsInContract) {
      context.goalsInContract();
    }
    final Map<String, String> rendered = new HashMap<>();
    if (groupKnowledge && names.contains("fullTicket")) {
      final boolean guided = names.contains("categoryInstructions");
      final String guidance = sections.guidance(guided, rules);
      final String ticket = context.ticketWithoutKnowledge();
      if (guided) {
        rendered.put("fullTicket", ticket);
        rendered.put("categoryInstructions", guidance);
      } else {
        rendered.put("fullTicket", guidance.isEmpty() ? ticket : ticket + "\n" + guidance + "\n");
      }
    }
    names.forEach(name -> rendered.computeIfAbsent(name, key -> context.render(key, rules)));
    return rendered;
  }

  public Set<UUID> supplied(List<String> names) {
    return context.supplied(names);
  }

  public static String allCategories(List<String> categories) {
    return PromptYaml.render("allCategories", PromptYaml.YAML.valueToTree(categories));
  }

  private JsonNode field(String name) {
    return switch (name) {
      case "ticket.categories", "ticket.testableGoals", "ticket.attachments" ->
          sections.section(name);
      case "operation" -> PromptYaml.YAML.valueToTree(operation);
      case "testingBranch" -> PromptYaml.YAML.valueToTree(branches.testingBranch());
      case "deploymentBranch" -> PromptYaml.YAML.valueToTree(Optional.empty());
      default -> name.startsWith("ticket.")
          ? facts.field(name.substring("ticket.".length())) : sections.section(name);
    };
  }
}
