package org.tubalabs.canai.board.prompts.context;

import static org.tubalabs.canai.board.prompts.context.PromptYaml.NODES;

import com.fasterxml.jackson.databind.JsonNode;
import java.time.Instant;
import org.tubalabs.canai.board.ticket.TicketBranchName;
import org.tubalabs.canai.board.ticket.TicketDraft;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketMetadata;
import org.tubalabs.canai.board.ticket.TicketType;
import org.tubalabs.canai.board.ticket.boardstate.TicketSubState;
import org.tubalabs.canai.board.ticket.health.CodeHealthDbo.Phase;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;
import org.tubalabs.canai.integration.ai.EngineChoice;
import org.tubalabs.canai.integration.ai.prompts.PromptInput;
import org.tubalabs.canai.integration.ai.prompts.contract.PromptEngineChoice;

/** Scalar facts can be selected without loading the description or related records. */
final class TicketPromptFacts {
  private final TicketId id;
  private final TicketDraft draft;
  private final TicketGitRepoStorage store;
  private final Instant now;
  private TicketMetadata metadata;

  TicketPromptFacts(PromptInput input, TicketGitRepoStorage store, Instant now) {
    this.store = store;
    this.now = now;
    draft = input instanceof PromptInput.Draft pending ? pending.ticket() : null;
    id = draft == null ? ((PromptInput.Saved) input).id() : draft.candidateId().orElseThrow();
  }

  JsonNode field(String field) {
    return switch (field) {
      case "id" -> NODES.textNode(id.value());
      case "title" -> NODES.textNode(draft == null ? header().title() : draft.title());
      case "description" -> NODES.textNode(description());
      case "type" -> NODES.textNode(type().name());
      case "releaseCandidate" -> PromptYaml.YAML.valueToTree(
          draft == null ? header().releaseCandidate() : draft.releaseCandidate());
      case "branchName" -> !type().implementation()
          ? NODES.nullNode() : NODES.textNode(branchName());
      case "createdAgo" -> store != null
          ? NODES.textNode(PromptYaml.age(header().created(), now)) : NODES.nullNode();
      case "lastEditedAgo" -> store != null
          ? NODES.textNode(PromptYaml.age(store.lastActivity(id), now)) : NODES.nullNode();
      case "priority" -> NODES.textNode((draft == null ? header().priority() : draft.priority())
          .name());
      case "status" -> store != null ? NODES.textNode(header().status().name()) : NODES.nullNode();
      case "ticketSubState" -> store != null
          ? PromptYaml.YAML.valueToTree(header().ticketSubState().map(TicketSubState::name))
          : NODES.nullNode();
      case "designEngine" -> PromptYaml.YAML.valueToTree(PromptEngineChoice.from(designEngine()));
      case "implementationEngine" -> PromptYaml.YAML.valueToTree(
          PromptEngineChoice.from(implementationEngine()));
      default -> throw new IllegalArgumentException("Unknown ticket field " + field);
    };
  }

  private String description() {
    if (draft != null) {
      return draft.text();
    }
    if (header().health().filter(state -> state.phase() == Phase.IMPLEMENT).isPresent()) {
      return store.design().getDesignDocument(id).orElseThrow(() ->
          new IllegalStateException("Missing human-selected Code health scope."));
    }
    return store.description(id);
  }

  EngineChoice designEngine() {
    return draft == null ? header().suggestedDesignEngine() : draft.designEngine();
  }

  EngineChoice implementationEngine() {
    return draft == null ? header().suggestedImplementationEngine() : draft.implementationEngine();
  }

  TicketType type() {
    return draft == null ? header().type() : draft.type();
  }

  private TicketMetadata header() {
    if (metadata == null) {
      metadata = store.metadata(id);
    }
    return metadata;
  }

  private String branchName() {
    final boolean savedBranch = draft == null || (store != null
        && TicketBranchName.suffix(header()).equals(draft.branchSuffix()));
    final String branch = savedBranch ? header().branchName()
        : TicketBranchName.fromSuffix(id, draft.branchSuffix());
    return branch.isEmpty() ? TicketBranchName.NAMESPACE + id.value() : branch;
  }
}
