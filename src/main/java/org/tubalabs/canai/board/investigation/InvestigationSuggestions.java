package org.tubalabs.canai.board.investigation;

import com.fasterxml.jackson.databind.json.JsonMapper;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.tubalabs.canai.board.investigation.Conversation.Turn;
import org.tubalabs.canai.board.knowledge.KnowledgeRequest;
import org.tubalabs.canai.integration.ai.prompts.contract.PromptReply.CreationPlan.Assignment;
import org.tubalabs.canai.integration.ai.prompts.contract.PromptReply.Proposal;
import org.tubalabs.canai.integration.ai.prompts.contract.PromptReply.Proposals;

/** Attempts publish their staged suggestions only when the exchange completes. */
@RequiredArgsConstructor
final class InvestigationSuggestions {
  private static final JsonMapper JSON = new JsonMapper();
  private final InvestigationFiles files;

  void save(Turn turn, Optional<Proposals> drafts, Optional<KnowledgeRequest> knowledge,
      Optional<BacklogPlan> plan) throws IOException {
    final UUID exchange = turn.attempt().id();
    final Path path = files.attempt(turn.message(), turn.attempt());
    if (drafts.isPresent()) {
      saveDrafts(turn, "drafts", drafts.get());
    }
    if (knowledge.isPresent()) {
      files.save(path.resolve("suggestion.yml"), knowledge.get());
    }
    if (plan.isPresent()) {
      final BacklogPlan value = plan.get();
      for (final PlanTargetDbo target : value.candidates()) {
        files.save(path.resolve("targets").resolve(target.id() + ".yml"), target);
      }
      int index = 0;
      for (final Assignment item : value.assignments()) {
        files.save(path.resolve("assignments").resolve(++index + ".yml"),
            new AssignmentDbo(exchange, index, item));
      }
      files.save(path.resolve("plan.yml"), new PlanDbo(exchange, value.board(), value.scope(),
          value.order(), value.revision()));
    }
  }

  void saveDrafts(Turn turn, String folder, Proposals drafts) throws IOException {
    final Path path = files.attempt(turn.message(), turn.attempt()).resolve(folder);
    int number = 0;
    for (final Proposal draft : drafts.tickets()) {
      files.save(path.resolve(++number + ".yml"),
          new DraftDbo(turn.attempt().id(), number, draft));
    }
  }

  List<Proposal> drafts(Path path, ExchangeDbo exchange) throws IOException {
    final List<Proposal> result = new ArrayList<>();
    final boolean reviewed = exchange.draftReview()
        .equals(Optional.of(ExchangeDbo.DraftReview.REVIEWED));
    final Path directory = path.resolve(reviewed ? "reviewed" : "drafts");
    final int count = records(directory).size();
    if (reviewed && count != count(path)) {
      throw new IOException("Incomplete reviewed ticket suggestions.");
    }
    for (int i = 1; i <= count; i++) {
      final DraftDbo item = files.read(directory.resolve(i + ".yml"), DraftDbo.class);
      if (item.number() != i || !exchange.id().equals(item.exchange())) {
        throw new IOException("Invalid draft identity.");
      }
      result.add(item.draft());
    }
    return List.copyOf(result);
  }

  int waiting(Path path, List<PromotionDbo> promotions, List<Integer> rejected) throws IOException {
    final long registered = promotions.stream().filter(PromotionDbo::published).count();
    return Math.max(0, count(path) - rejected.size() - (int) registered);
  }

  private int count(Path path) throws IOException {
    final Path directory = path.resolve("drafts");
    if (files.directory(directory)) {
      return records(directory).size();
    }
    // Legacy breakdowns kept their only copy of the proposals in the response.
    final Path response = path.resolve("response.txt");
    return files.regular(response) ? JSON.readTree(files.text(response)).path("tickets").size() : 0;
  }

  private List<Path> records(Path directory) throws IOException {
    return files.entries(directory).stream()
        .filter(path -> !path.getFileName().toString().startsWith(".")).toList();
  }

  Optional<BacklogPlan> plan(Path path, TurnDbo message, UUID exchange) throws IOException {
    return snapshot(path, message, exchange).map(Snapshot::plan);
  }

  Optional<Snapshot> snapshot(Path path, TurnDbo message, UUID exchange) throws IOException {
    final Path header = path.resolve("plan.yml");
    if (!files.regular(header)) {
      return Optional.empty();
    }
    final PlanDbo saved = files.read(header, PlanDbo.class);
    final List<PlanTargetDbo> targets = new ArrayList<>();
    for (final Path file : records(path.resolve("targets"))) {
      final PlanTargetDbo item = files.read(file, PlanTargetDbo.class);
      if (!file.getFileName().toString().equals(item.id() + ".yml")) {
        throw new IOException("Invalid plan target.");
      }
      targets.add(item);
    }
    final List<Assignment> assignments = new ArrayList<>();
    final Path directory = path.resolve("assignments");
    final int count = records(directory).size();
    for (int index = 1; index <= count; index++) {
      final AssignmentDbo item = files.read(directory.resolve(index + ".yml"), AssignmentDbo.class);
      if (item.index() != index || !exchange.equals(item.exchange())) {
        throw new IOException("Invalid assignment identity.");
      }
      assignments.add(item.assignment());
    }
    final BacklogPlan result = new BacklogPlan(exchange, message.investigationId(), message.id(),
        saved.board(), saved.scope(),
        message.kind() == TurnDbo.Kind.CHAT ? saved.order() : message.order().orElseThrow(),
        targets, assignments);
    if (!exchange.equals(saved.exchange()) || !SavedPlanRevision.matches(files, message,
        header, result, saved.revision())) {
      throw new IOException("The saved plan changed.");
    }
    return Optional.of(new Snapshot(result, saved.revision()));
  }

  record Snapshot(BacklogPlan plan, UUID revision) {
  }

  private record PlanDbo(UUID exchange, String board, PlanScope scope, TicketOrder order,
                         UUID revision) {
  }

  private record AssignmentDbo(UUID exchange, int index, Assignment assignment) {
  }

  private record DraftDbo(UUID exchange, int number, Proposal draft) {
  }
}
