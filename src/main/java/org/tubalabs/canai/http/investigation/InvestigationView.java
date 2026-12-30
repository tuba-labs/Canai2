package org.tubalabs.canai.http.investigation;

import java.io.IOException;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import lombok.Builder;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.app.board.data.BoardMemoryManager;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.investigation.InvestigationRoom.Preview;
import org.tubalabs.canai.app.investigation.InvestigationRoom.Signal;
import org.tubalabs.canai.app.investigation.InvestigationRunner;
import org.tubalabs.canai.app.settings.ModelPricingService;
import org.tubalabs.canai.app.ticket.execution.MaintenanceApproval;
import org.tubalabs.canai.board.categories.CategoryChange;
import org.tubalabs.canai.board.investigation.BacklogPlan;
import org.tubalabs.canai.board.investigation.Conversation;
import org.tubalabs.canai.board.investigation.ExchangeDbo;
import org.tubalabs.canai.board.investigation.ExchangeDbo.Status;
import org.tubalabs.canai.board.investigation.InvestigationFileDbo;
import org.tubalabs.canai.board.investigation.InvestigationPromotion.Selection;
import org.tubalabs.canai.board.investigation.PromotionDbo;
import org.tubalabs.canai.board.investigation.TicketOrder;
import org.tubalabs.canai.board.knowledge.KnowledgeRequest;
import org.tubalabs.canai.board.memories.EntryProposal;
import org.tubalabs.canai.board.ticket.input.InputQuestion;
import org.tubalabs.canai.board.ticket.template.TicketTemplate;
import org.tubalabs.canai.board.ticket.template.TicketTemplateDbo;
import org.tubalabs.canai.http.InvestigationMetrics;
import org.tubalabs.canai.http.TicketCost;
import org.tubalabs.canai.http.markdown.MarkdownRenderer;
import org.tubalabs.canai.http.preparation.PreparationView;
import org.tubalabs.canai.integration.ai.ContextUsage;
import org.tubalabs.canai.integration.ai.EngineChoice;
import org.tubalabs.canai.integration.ai.HarnessProgress;
import org.tubalabs.canai.integration.ai.TokenUsage;
import org.tubalabs.canai.integration.ai.ToolApproval;
import org.tubalabs.canai.integration.ai.prompts.contract.PromptReply.CreationPlan;
import org.tubalabs.canai.integration.ai.prompts.contract.PromptReply.Proposal;
import org.tubalabs.canai.integration.ai.prompts.contract.PromptReply.Split;

@Component
@RequiredArgsConstructor
class InvestigationView {
  private final MarkdownRenderer markdown;
  private final ModelPricingService pricing;
  private final InvestigationRunner runner;
  private final BoardMemoryManager memories;

  PreviewView preview(Preview preview) {
    return new PreviewView(preview.attempt().orElse(null), preview.revision(),
        markdown.render(preview.answer()));
  }

  Progress progress(HarnessProgress report, Preview preview) {
    return new Progress(preview.attempt().orElse(null), report.message(),
        report.percent().isPresent() ? report.percent().getAsInt() : null);
  }

  Snapshot snapshot(BoardBaseDbo board, Signal update) {
    // Older tabs only understand MCP prompts. Never offer a command without its details.
    final List<ToolApproval> pending = update.approvals();
    final ToolApproval first = pending.isEmpty() ? null : pending.getFirst();
    return snapshot(board, update.chat().orElseThrow(), update.progress(), update.preview())
        .toBuilder().approvals(pending.stream().takeWhile(item -> item.command() == null).toList())
        .commandApproval(first != null && first.command() != null ? first : null).build();
  }

  Snapshot snapshot(BoardBaseDbo board, Conversation chat, HarnessProgress report,
      Preview preview) {
    final List<Message> history = chat.turns().stream().map(turn -> {
      final ExchangeDbo exchange = turn.attempt();
      final ChatLinks links = new ChatLinks(board, chat, exchange.commit());
      return new Message(turn.message().id(), turn.message().kind().name(),
          markdown.render(links.labelFiles(turn.text()), links::resolve), turn.text(),
          turn.attachments(), turn.live().stream().map(entry -> new LiveEntry(entry.item().id(),
              entry.item().attemptId(), entry.item().kind().name(), entry.item().percent(),
              entry.text(), markdown.render(links.labelFiles(entry.text()), links::resolve),
              entry.attachments())).toList(),
          exchange.status().name(), exchange.branch().orElse(""), exchange.commit().orElse(""),
          exchange.error().orElse(""), markdown.render(links.labelFiles(turn.answer()),
              links::resolve),
          turn.answer(), turn.answerFiles(), turn.assignments(), turn.proposals(),
          turn.promotions().stream()
              .filter(PromotionDbo::published).toList(), turn.rejected(), turn.pending(),
          metrics(exchange),
          turn.attempts().stream().map(attempt -> new Attempt(attempt.number(),
              attempt.preparation().map(PreparationView::from).orElse(null))).toList(),
          exchange.status() == Status.COMPLETED ? exchange.context().orElse(null) : null,
          exchange.beforeContext().orElse(null), turn.message().interview().isPresent(),
          turn.message().order().orElse(null), turn.message().order().map(TicketOrder::template)
              .map(TicketTemplate::fields).orElse(null), exchange.id(),
          chat.header().privateChat() ? null : turn.saveRequest().orElse(null),
          chat.header().privateChat() || !turn.knowledgeProposals() ? List.of()
              : proposals(board, exchange.id()),
          chat.header().privateChat() ? null : turn.split().orElse(null),
          chat.header().privateChat() ? null : turn.backlogPlan().orElse(null),
          chat.header().sourceCategory().isPresent() ? turn.categoryChange().orElse(null) : null);
    }).toList();
    return new Snapshot(chat.header().title(), chat.header().archived(), chat.revision(),
        chat.header().yolo(), chat.plan().map(t -> MaintenanceApproval.digest(t.answer()))
            .orElse(""), !chat.header().privateChat() && chat.lastAnswer().isPresent()
            && chat.interview().isEmpty(),
        runner.canCompact(chat), history,
        progress(report, preview),
        preview(preview), chat.header().yolo() ? List.of()
            : memories.aliases(board).selection(chat.categories()),
        chat.interview().map(item -> {
          final ChatLinks links = new ChatLinks(board, chat,
              chat.lastAnswer().flatMap(ExchangeDbo::commit));
          return new Interview(item.mode().name(), item.instructions(), item.ready(),
              item.order().orElse(null), item.round(), item.questions().stream()
                  .map(q -> markdown.render(links.labelFiles(q.question()), links::resolve))
                  .toList(), item.questions().stream()
                      .map(AnswerField::new).toList(),
              new InvestigationMetrics(pricing).interview(item.usage()));
        }).orElse(null), List.of(), null);
  }

  private List<Review> proposals(BoardBaseDbo board, UUID exchange) {
    try {
      if (!memories.disabled(board)) {
        return memories.suggestionsForBoard(board).pendingChat(exchange).stream()
            .map(item -> new Review(item.id(), item.lesson(), (EntryProposal) item.proposal(),
                item.publication().map(saved -> saved.result().memory()).orElse(null)))
            .toList();
      }
    } catch (final IOException unavailable) {
      // Keep the transcript readable while the board catalog is unavailable.
    }
    return List.of();
  }

  record Review(UUID id, boolean lesson, EntryProposal proposal, String lessonDraft) {
  }

  private String metrics(ExchangeDbo exchange) {
    if (exchange.completed().isEmpty()) {
      return "";
    }
    final long seconds = Duration.between(exchange.started(), exchange.completed().get())
        .toSeconds();
    final Optional<EngineChoice> engine = exchange.engine();
    final String model = engine.map(EngineChoice::mode).map(mode -> mode.modelName())
        .orElse("Tool default");
    final String label = model + " · " + seconds + "s";
    if (exchange.usage().isEmpty()) {
      return label;
    }
    final TokenUsage usage = exchange.usage().get();
    final String tokens = label + " · " + (usage.inputTokens() + usage.outputTokens()) + " tokens";
    if (engine.isPresent() && engine.get().mode() != null) {
      try {
        return pricing.cost(engine.get().harness(), model)
            .map(cost -> tokens + " · ~" + TicketCost.total(cost.estimate(usage)))
            .orElse(tokens);
      } catch (final IOException | IllegalArgumentException unavailable) {
        return tokens;
      }
    }
    return tokens;
  }

  record PreviewView(UUID attempt, long revision, String html) {
  }

  record Progress(UUID attempt, String message, Integer percent) {
  }

  @Builder(toBuilder = true)
  record Snapshot(String title, boolean archived, String revision, boolean yolo,
                  String planDigest, boolean canSuggest,
                  boolean canCompact, List<Message> history, Progress progress,
                  PreviewView preview, List<String> categories, Interview interview,
                  List<ToolApproval> approvals, ToolApproval commandApproval) {
  }

  record Interview(String mode, String instructions, boolean ready, TicketOrder order, UUID round,
                   List<String> questionsHtml, List<AnswerField> fields, String usage) {
  }

  record AnswerField(InputQuestion.Type type, List<String> options, String other,
                     String recommendation) {
    AnswerField(InputQuestion question) {
      this(question.type(), question.options(), question.otherAnswer().orElse(null),
          question.recommendation());
    }
  }

  record Attempt(int number, PreparationView preparation) {
  }

  record LiveEntry(UUID id, UUID attempt, String kind, Integer percent, String text, String html,
                   List<InvestigationFileDbo> attachments) {
  }

  record Message(UUID id, String kind, String inputHtml, String input,
                 List<InvestigationFileDbo> attachments, List<LiveEntry> live, String status,
                 String branch,
                 String commit, String error, String html, String answer,
                 List<InvestigationFileDbo> answerFiles,
                 List<CreationPlan.Assignment> assignments, List<Proposal> proposals,
                 List<PromotionDbo> promotions, List<Integer> rejected, List<Selection> pending,
                 String metrics,
                 List<Attempt> attempts, ContextUsage context, ContextUsage beforeContext,
                 boolean interview, TicketOrder order, TicketTemplateDbo preset, UUID exchange,
                 KnowledgeRequest saveRequest, List<Review> knowledgeReviews, Split split,
                 BacklogPlan backlogPlan, CategoryChange categoryChange) {
  }
}
