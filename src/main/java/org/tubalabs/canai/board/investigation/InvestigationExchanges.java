package org.tubalabs.canai.board.investigation;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;
import lombok.RequiredArgsConstructor;
import org.tubalabs.canai.board.investigation.ExchangeDbo.DraftReview;
import org.tubalabs.canai.board.investigation.ExchangeDbo.Status;
import org.tubalabs.canai.board.investigation.TurnDbo.Kind;
import org.tubalabs.canai.board.knowledge.KnowledgeRequest;
import org.tubalabs.canai.integration.ai.EngineChoice;
import org.tubalabs.canai.integration.ai.HarnessResult;
import org.tubalabs.canai.integration.ai.preparation.Preparation;
import org.tubalabs.canai.integration.ai.prompts.contract.PromptReply.Proposals;

@RequiredArgsConstructor
public final class InvestigationExchanges {
  public static final String REVIEW_WARNING =
      "Automatic AI review did not finish. The original AI draft is unchanged.";
  private final InvestigationFiles files;
  private Consumer<TurnDbo> answerListener = ignored -> {};

  public void onAnswer(Consumer<TurnDbo> listener) {
    answerListener = listener;
  }

  ExchangeDbo latest(TurnDbo turn) throws IOException {
    return history(turn).getLast();
  }

  List<ExchangeDbo> history(TurnDbo turn) throws IOException {
    final List<ExchangeDbo> attempts = new ArrayList<>();
    for (final Path dir : files.children(files.turn(turn).resolve("attempts"))) {
      if (!files.regular(dir.resolve("metadata.yml"))) {
        continue;
      }
      final ExchangeDbo entry = files.read(dir.resolve("metadata.yml"), ExchangeDbo.class);
      if (!entry.turnId().equals(turn.id()) || !entry.id().toString().equals(
          dir.getFileName().toString())) {
        throw new IOException("Invalid exchange identity.");
      }
      attempts.add(entry);
    }
    if (attempts.isEmpty()) {
      throw new IOException("Missing investigation exchange.");
    }
    return attempts.stream().sorted(Comparator.comparingInt(ExchangeDbo::number)).toList();
  }

  public void measured(TurnDbo turn, UUID id, Preparation preparation) throws IOException {
    final ExchangeDbo current = latest(turn);
    if (current.id().equals(id) && current.status() == Status.RUNNING) {
      save(turn, current.toBuilder().preparation(Optional.of(preparation)).build());
    }
  }

  void begin(TurnDbo turn, int number) throws IOException {
    save(turn, ExchangeDbo.begin(turn.id(), number));
  }

  private void save(TurnDbo turn, ExchangeDbo exchange) throws IOException {
    files.save(files.attempt(turn, exchange).resolve("metadata.yml"), exchange);
  }

  public void prepare(TurnDbo turn, String branch, String commit, EngineChoice engine,
      String prompt, Optional<UUID> guidance) throws IOException {
    prepare(turn, Optional.of(branch), Optional.of(commit), engine, prompt, guidance);
  }

  public void prepare(TurnDbo turn, Optional<String> branch, Optional<String> commit,
      EngineChoice engine, String prompt) throws IOException {
    prepare(turn, branch, commit, engine, prompt, Optional.empty());
  }

  private void prepare(TurnDbo turn, Optional<String> branch, Optional<String> commit,
      EngineChoice engine, String prompt, Optional<UUID> guidance) throws IOException {
    final ExchangeDbo current = latest(turn);
    files.writeText(files.attempt(turn, current).resolve("prompt.md"), prompt);
    save(turn, current.toBuilder().branch(branch).commit(commit)
        .engine(Optional.of(engine)).guidance(guidance).build());
  }

  public void suggestions(Conversation.Turn turn, Optional<Proposals> drafts,
      Optional<KnowledgeRequest> knowledge, Optional<BacklogPlan> plan) throws IOException {
    running(turn);
    new InvestigationSuggestions(files).save(turn, drafts, knowledge, plan);
  }

  private ExchangeDbo running(Conversation.Turn turn) throws IOException {
    final ExchangeDbo current = latest(turn.message());
    if (!current.id().equals(turn.attempt().id()) || current.status() != Status.RUNNING) {
      throw new InvestigationConflict("This message already ended.");
    }
    return current;
  }

  public String prompt(Conversation.Turn turn) throws IOException {
    return files.text(files.attempt(turn.message(), running(turn)).resolve("prompt.md"));
  }

  /** The validated answer and original suggestions are durable before the first edit call. */
  public void beginReview(Conversation.Turn turn, UUID thread) throws IOException {
    save(turn.message(), running(turn).toBuilder().thread(Optional.of(thread))
        .draftReview(Optional.of(DraftReview.PENDING)).build());
  }

  public void reviewed(Conversation.Turn turn, Proposals drafts) throws IOException {
    final ExchangeDbo current = running(turn);
    if (current.draftReview().orElseThrow() != DraftReview.PENDING) {
      throw new InvestigationConflict("This review already ended.");
    }
    new InvestigationSuggestions(files).saveDrafts(turn, "reviewed", drafts);
    save(turn.message(), current.toBuilder()
        .draftReview(Optional.of(DraftReview.REVIEWED)).build());
  }

  public void record(TurnDbo turn, HarnessResult result) throws IOException {
    final ExchangeDbo current = latest(turn);
    files.writeText(files.attempt(turn, current).resolve("response.txt"), result.response());
    recordUsage(turn, current, result);
  }

  public void recordUsage(TurnDbo turn, HarnessResult result) throws IOException {
    recordUsage(turn, latest(turn), result);
  }

  private void recordUsage(TurnDbo turn, ExchangeDbo current, HarnessResult result)
      throws IOException {
    save(turn, current.toBuilder().engine(result.usedEngine().or(current::engine))
        .usage(result.usage()).context(result.context()).build());
  }

  public void finish(TurnDbo turn, Status status, Optional<UUID> thread, Optional<String> error)
      throws IOException {
    final ExchangeDbo current = latest(turn);
    if (current.status() != Status.RUNNING) {
      throw new IllegalStateException("The exchange already finished.");
    }
    final ExchangeDbo finished = current.draftReview().isPresent() ? finishReview(current)
        : current.toBuilder().status(status).thread(thread).error(error.or(current::error)).build();
    if (finished.status() != Status.COMPLETED) {
      // A stop or a restart may have interrupted collection after a validated reply.
      final Path attachments = files.attempt(turn, current).resolve("attachments");
      if (files.directory(attachments)) {
        files.discard(attachments);
      }
    }
    save(turn, finished.toBuilder().completed(Optional.of(Instant.now())).build());
    if (finished.status() == Status.COMPLETED && turn.kind() == Kind.CHAT) {
      answerListener.accept(turn);
    }
  }

  private static ExchangeDbo finishReview(ExchangeDbo current) {
    // A stop or restart during independent review leaves a valid original answer.
    final boolean pending = current.draftReview().orElseThrow() == DraftReview.PENDING;
    return current.toBuilder().status(Status.COMPLETED)
        .draftReview(Optional.of(pending ? DraftReview.INCOMPLETE : DraftReview.REVIEWED))
        .error(pending ? Optional.of(REVIEW_WARNING) : Optional.empty()).build();
  }
}
