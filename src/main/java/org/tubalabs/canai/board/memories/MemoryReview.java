package org.tubalabs.canai.board.memories;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

public record MemoryReview(MemorySuggestionDbo suggestion, Optional<MemoryDbo> saved) {
  public String revision() {
    return saved.map(MemoryDbo::revision).orElse("");
  }

  public boolean missingTarget() {
    return saved.isEmpty() && suggestion.proposal() instanceof MemoryProposal.Update;
  }

  public boolean categoryMismatch() {
    return saved.isPresent() && suggestion.proposal() instanceof MemoryProposal.Create create
        && !keys(create.categories()).equals(keys(saved.orElseThrow().category()));
  }

  public Optional<MemoryProposal.Update> categoryRequest() {
    if (suggestion.proposal() instanceof MemoryProposal.Update update
        && (!update.addCategories().isEmpty() || !update.removeCategories().isEmpty())) {
      return Optional.of(update);
    }
    return Optional.empty();
  }

  public String appendedBody() {
    final String body = saved.orElseThrow().memory();
    final String addition = suggestion.proposal().content();
    if (body.isEmpty() || addition.isEmpty()) {
      return body + addition;
    }
    final String separator = body.endsWith("\n\n") ? "" : body.endsWith("\n") ? "\n" : "\n\n";
    return body + separator + addition;
  }

  MemoryDbo result(Edit edit) {
    if (missingTarget() || (edit.mode() == Mode.NEW) != saved.isEmpty()) {
      throw new IllegalArgumentException("Choose a review action for this memory.");
    }
    final MemoryProposal proposal = suggestion.proposal();
    final String body = switch (edit.mode()) {
      case NEW, MERGE -> edit.body();
      case APPEND -> appendedBody();
      case REPLACE -> proposal.content();
    };
    if (body.isBlank()) {
      throw new IllegalArgumentException("Enter some memory text.");
    }
    final List<String> categories = categories(edit.applyCategories());
    final String filename = saved.map(MemoryDbo::memoryId).orElse(proposal.filename());
    return MemoryDbo.draft(filename, categories, body);
  }

  public List<String> categories(boolean applyChanges) {
    if (saved.isEmpty()) {
      return suggestion.proposal() instanceof MemoryProposal.Create create
          ? create.categories() : List.of();
    }
    final List<String> current = saved.orElseThrow().category();
    return applyChanges ? categoryRequest().map(change -> withChanges(current, change))
        .orElse(current) : current;
  }

  private static List<String> withChanges(List<String> current, MemoryProposal.Update change) {
    final Set<String> removed = keys(change.removeCategories());
    final Set<String> existing = keys(current);
    final Stream<String> retained = current.stream()
        .filter(category -> !removed.contains(MemoryCategoryName.key(category)));
    final Stream<String> added = change.addCategories().stream()
        .filter(category -> !existing.contains(MemoryCategoryName.key(category)));
    return Stream.concat(retained, added).toList();
  }

  private static Set<String> keys(List<String> categories) {
    return categories.stream().map(MemoryCategoryName::key).collect(Collectors.toUnmodifiableSet());
  }

  public record Edit(Mode mode, String body, boolean applyCategories) {
  }

  public enum Mode {
    NEW, APPEND, REPLACE, MERGE
  }
}
