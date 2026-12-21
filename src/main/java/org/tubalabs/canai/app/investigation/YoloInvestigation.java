package org.tubalabs.canai.app.investigation;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.app.ai.HarnessRunManager;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.investigation.InvestigationRunner.Updates;
import org.tubalabs.canai.app.settings.BoardSettingsManager;
import org.tubalabs.canai.app.settings.YoloSettingsDbo;
import org.tubalabs.canai.board.investigation.Conversation;
import org.tubalabs.canai.board.investigation.InvestigationConflict;
import org.tubalabs.canai.board.investigation.InvestigationStore;
import org.tubalabs.canai.board.investigation.TurnDbo;
import org.tubalabs.canai.board.investigation.TurnDbo.Kind;
import org.tubalabs.canai.board.ticket.evidence.EvidenceText;
import org.tubalabs.canai.integration.ai.EngineChoice;
import org.tubalabs.canai.integration.ai.Harness;
import org.tubalabs.canai.integration.ai.HarnessProgress;
import org.tubalabs.canai.integration.ai.HarnessRegistry;
import org.tubalabs.canai.integration.ai.HarnessRequest;
import org.tubalabs.canai.integration.ai.HarnessRequest.Access;
import org.tubalabs.canai.integration.ai.HarnessRequest.Operation;
import org.tubalabs.canai.integration.ai.HarnessResult;
import org.tubalabs.canai.integration.ai.HarnessRun;
import org.tubalabs.canai.integration.ai.prompts.contract.PromptContracts;
import org.tubalabs.canai.integration.ai.prompts.contract.PromptReply.Answer;
import org.tubalabs.canai.integration.ai.prompts.contract.ReplyKind;
import org.tubalabs.canai.integration.ai.prompts.contract.ResponseContract;

@Component
@RequiredArgsConstructor
class YoloInvestigation {
  private final BoardSettingsManager settings;
  private final HarnessRegistry harnesses;
  private final InvestigationLogs logs;
  private final HarnessRunManager runs;
  private final PromptContracts contracts;

  EngineChoice engine(BoardBaseDbo board, Optional<EngineChoice> choice) throws IOException {
    final EngineChoice selected = choice.isPresent() ? choice.get()
        : settings.loadTicketDefaults(board).suggestedInvestigationEngine().orElseThrow(
            () -> new IllegalArgumentException("Choose Codex as the investigation engine."));
    codex(selected);
    return selected;
  }

  private Harness codex(EngineChoice choice) {
    return harnesses.find(choice.harness()).filter(Harness::enabled)
        .filter(harness -> "codex".equals(harness.id()) && "codex".equals(choice.harness()))
        .orElseThrow(() -> new IllegalArgumentException("YOLO investigations require Codex."));
  }

  void check(BoardBaseDbo board, boolean planning) throws IOException {
    final YoloSettingsDbo policy = settings.yolo(board);
    if (!policy.enabled() || planning != policy.planningRequired()) {
      throw new InvestigationConflict("YOLO settings changed. Reload before submitting.");
    }
  }

  // Created only by an authorized send or review. Never reconstructed from stored messages.
  @RequiredArgsConstructor
  static final class Attempt {
    private final UUID exchange;
    private final Optional<String> approved;
    private final BooleanSupplier authorized;
    private final AtomicBoolean consumed = new AtomicBoolean();

    private void checkAccess() {
      if (!authorized.getAsBoolean()) {
        throw new InvestigationConflict("YOLO authorization expired.");
      }
    }
  }

  void run(BoardBaseDbo board, InvestigationStore store, Conversation chat, Attempt permit,
      Updates updates) throws IOException {
    final Conversation.Turn latest = chat.turns().getLast();
    final TurnDbo turn = latest.message();
    final boolean plan = turn.kind() == Kind.PLAN;
    if (!store.local() || !chat.header().yolo() || !permit.exchange.equals(latest.attempt().id())
        || !permit.consumed.compareAndSet(false, true) || !plan && turn.kind() != Kind.EXECUTE) {
      throw new InvestigationConflict("Invalid YOLO attempt.");
    }
    final EngineChoice choice = chat.turns().getFirst().message().initialEngine().orElseThrow();
    final Harness harness = codex(choice);
    final ResponseContract contract = contracts.forRequest(ReplyKind.INVESTIGATION, List.of(),
        List.of());
    final String prompt = YoloPrompt.render(chat, store.references(chat, true), permit.approved,
        contract);
    final Path directory = logs.directory(board, turn.investigationId())
        .resolve(permit.exchange.toString());
    final HarnessRequest request = new HarnessRequest(choice, prompt,
        store.workspace(turn.investigationId()), directory, plan ? Access.READ_ONLY : Access.YOLO,
        report -> updates.progress().accept(new HarnessProgress(report.percent(),
            EvidenceText.safe(report.message()))), Optional.empty(), Optional.empty(),
        Optional.empty(),
        plan ? Operation.YOLO_PLAN : Operation.PROMPT);
    store.exchanges().prepare(turn, Optional.empty(), Optional.empty(), choice, prompt);
    final HarnessRun run;
    if (plan) {
      check(board, true);
      permit.checkAccess();
      run = runs.privateInvestigation(board, request, () -> harness.start(request));
    } else {
      synchronized (settings) {
        check(board, permit.approved.isPresent());
        permit.checkAccess();
        if (Thread.currentThread().isInterrupted()) {
          throw new InvestigationConflict("YOLO attempt stopped.");
        }
        run = runs.privateInvestigation(board, request, () -> harness.start(request));
      }
    }
    final HarnessResult result = runs.awaitConversation(harness, run, updates.discard(), r -> {});
    final Answer answer = (Answer) contract.validate(result.response());
    if (!answer.answer().equals(EvidenceText.withoutCredentials(answer.answer()))) {
      throw new InvestigationConflict("Sensitive answer withheld.");
    }
    store.exchanges().record(turn, result);
  }
}
