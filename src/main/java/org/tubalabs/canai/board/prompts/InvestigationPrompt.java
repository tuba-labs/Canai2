package org.tubalabs.canai.board.prompts;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.tubalabs.canai.board.investigation.Conversation;
import org.tubalabs.canai.board.investigation.Conversation.Turn;
import org.tubalabs.canai.board.investigation.ExchangeDbo;
import org.tubalabs.canai.board.investigation.ExchangeDbo.Status;
import org.tubalabs.canai.board.investigation.TurnDbo.Kind;
import org.tubalabs.canai.board.knowledge.KnowledgeVersion;
import org.tubalabs.canai.board.memories.MemoryReview;
import org.tubalabs.canai.board.prompts.BoardPromptService.ChatTools;
import org.tubalabs.canai.board.prompts.context.InvestigationGuidance;
import org.tubalabs.canai.integration.ai.prompts.PromptInput.Investigation;
import org.tubalabs.canai.integration.ai.prompts.PromptType;
import org.tubalabs.canai.integration.ai.prompts.RenderedPrompt;
import org.tubalabs.canai.integration.ai.prompts.template.PromptFragments;

/** Expertise is independent of editable first-message templates and ticket conversion. */
public record InvestigationPrompt(RenderedPrompt rendered, Optional<UUID> guidance) {

  public static InvestigationPrompt render(BoardPromptService service, Investigation input,
      Conversation chat, Optional<ExchangeDbo> previous, boolean tools) throws IOException {
    return render(service, input, chat, previous, tools, List.of(), Optional.empty(), List.of());
  }

  public static InvestigationPrompt render(BoardPromptService service, Investigation input,
      Conversation chat, Optional<ExchangeDbo> previous, boolean tools, List<String> included,
      Optional<KnowledgeVersion> pinned, List<MemoryReview> targets) throws IOException {
    final Turn current = chat.turns().getLast();
    if (current.message().automatic()) {
      return new InvestigationPrompt(service.creationPlan(input), Optional.empty());
    }
    if (current.message().kind() != Kind.CHAT || chat.discovering()) {
      final RenderedPrompt draft = service.render(PromptType.INVESTIGATION_TO_TICKETS, input);
      final String note = chat.categories().isEmpty() ? ""
          : service.fragments().lines(PromptType.PROPOSAL_CATEGORIES);
      return new InvestigationPrompt(withContext(draft, note, Optional.empty()), Optional.empty());
    }
    final boolean resume = previous.flatMap(ExchangeDbo::thread).isPresent();
    final RenderedPrompt base = discussion(service, input, chat, resume, tools, targets);
    final List<String> expertise = chat.categories().stream()
        .filter(name -> !included.contains(name)).toList();
    if (expertise.isEmpty()) {
      final String reset = resume && previouslySelected(chat)
          ? service.fragments().lines(PromptType.CLEAR_EXPERTISE) : "";
      return new InvestigationPrompt(withContext(base, reset, Optional.empty()), Optional.empty());
    }
    final InvestigationGuidance context = service.guidance(expertise,
        tools && !chat.header().privateChat(), pinned);
    final boolean reuse = resume && previous.equals(chat.lastAnswer())
        && current.attempt().number() == 1
        && reusable(chat).filter(context.fingerprint()::equals).isPresent();
    return new InvestigationPrompt(withContext(base, reuse ? "" : context.text(),
        Optional.of(context.revision()).filter(value -> !value.isEmpty())),
        Optional.of(context.fingerprint()));
  }

  public RenderedPrompt withSource(PromptFragments fragments, String source, String text)
      throws IOException {
    if (text.isEmpty()) {
      return rendered;
    }
    final String evidence = fragments.lookup().get(PromptType.REFERENCE_GUIDANCE)
        .render(Map.of("source", source)).strip() + "\n" + """
        --- Begin %1$s ---
        %2$s
        --- End %1$s ---
        """.formatted(source, text);
    return withContext(rendered, evidence, rendered.contextRevision());
  }

  public RenderedPrompt withSelection(PromptFragments fragments, String text,
      boolean references, Optional<String> revision, boolean tools) throws IOException {
    final String instructions = references
        ? fragments.lines(PromptType.SELECTED_INVESTIGATIONS) : "";
    final String knowledge = revision.isPresent() && rendered.contextRevision().isEmpty()
        ? fragments.lines(PromptType.DISCUSSION_LESSONS)
            + (tools ? fragments.lines(PromptType.INVESTIGATION_LOOKUP) : "") : "";
    return withContext(withSource(fragments, "board context", text), instructions + knowledge,
        revision.or(rendered::contextRevision));
  }

  private static RenderedPrompt discussion(BoardPromptService service, Investigation input,
      Conversation chat, boolean resume, boolean tools, List<MemoryReview> targets)
      throws IOException {
    if (chat.turns().getLast().message().interview().isPresent()) {
      return service.render(PromptType.INVESTIGATION_INTERVIEW, input);
    }
    final ChatTools access = !tools ? ChatTools.NONE
        : chat.header().privateChat() ? ChatTools.DOWNLOADS_ONLY : ChatTools.BOARD;
    // A proposal fork doesn't reset the interview contract on the original thread.
    final boolean afterInterview = resume && chat.turns().reversed().stream().skip(1)
        .filter(turn -> turn.message().kind() == Kind.CHAT)
        .takeWhile(turn -> turn.message().interview().isPresent()
            || turn.attempt().status() != Status.COMPLETED)
        .anyMatch(turn -> turn.message().interview().isPresent());
    return service.discussion(input, access, resume, afterInterview,
        chat.header().sourceCategory(), targets);
  }

  // Proposal forks leave the original thread untouched. Compaction or uncertain delivery
  // may have changed its context, so only reuse a confirmed answer on that thread.
  private static Optional<UUID> reusable(Conversation chat) {
    return chat.turns().reversed().stream().skip(1)
        .filter(turn -> turn.message().kind() == Kind.CHAT || turn.message().kind() == Kind.COMPACT)
        .findFirst().filter(turn -> turn.message().kind() == Kind.CHAT)
        .map(Turn::attempt).filter(attempt -> attempt.status() == Status.COMPLETED)
        .flatMap(ExchangeDbo::guidance);
  }

  private static boolean previouslySelected(Conversation chat) {
    for (final Turn turn : chat.turns().reversed().subList(1, chat.turns().size())) {
      if (turn.message().kind() == Kind.CHAT) {
        if (!turn.categories().isEmpty()) {
          return true;
        }
        if (turn.attempt().status() == Status.COMPLETED) {
          return false;
        }
      }
    }
    return false;
  }

  private static RenderedPrompt withContext(RenderedPrompt base, String guidance,
      Optional<String> revision) {
    final String text = guidance.isEmpty() ? base.text() : guidance + "\n" + base.text();
    return new RenderedPrompt(base.type(), text, base.contract(), base.knowledgeRevisions(),
        revision);
  }
}
