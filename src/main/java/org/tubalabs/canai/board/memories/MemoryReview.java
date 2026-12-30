package org.tubalabs.canai.board.memories;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.tubalabs.canai.board.InvalidSetting;

public record MemoryReview(MemorySuggestionDbo suggestion, Optional<MemoryDbo> saved,
                           CategoryAliases aliases) {
  public boolean individual() {
    return suggestion.proposal() instanceof EntryProposal;
  }

  public boolean canSplit() {
    if (!suggestion.pendingProductWrite() || missingTarget()) {
      return false;
    }
    if (suggestion.proposal() instanceof EntryProposal entry) {
      return !entry.confirmed() && entry.revision().equals(revision())
          && saved.map(MemoryDbo::entryId).equals(entry.original().map(item -> item.id()));
    }
    // Legacy submissions identify their target only by filename.
    return suggestion.origin().isEmpty() || saved.isEmpty()
        || saved.orElseThrow().entryId().equals(suggestion.entryId());
  }

  public String revision() {
    return saved.map(MemoryDbo::revision).orElse("");
  }

  public boolean missingTarget() {
    return saved.isEmpty() && suggestion.proposal() instanceof MemoryProposal.Update;
  }

  public boolean categoryMismatch() {
    return saved.isPresent() && suggestion.proposal() instanceof MemoryProposal.Create create
        && !keys(aliases.selection(create.categories()))
            .equals(keys(saved.orElseThrow().category()));
  }

  public Optional<String> categoryRequest() {
    final List<String> requested = categories(true);
    return saved.isPresent() && requested.size() == 1 && !requested.equals(categories(false))
        ? Optional.of(requested.getFirst()) : Optional.empty();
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
      throw new InvalidSetting("mode", "Choose a review action for this entry.");
    }
    final MemoryProposal proposal = suggestion.proposal();
    final String body = switch (edit.mode()) {
      case NEW, MERGE -> edit.body();
      case APPEND -> appendedBody();
      case REPLACE -> proposal.content();
    };
    if (body.isBlank()) {
      throw new InvalidSetting("body", "Enter the resulting entry text.");
    }
    final List<String> categories = edit.category().map(List::of)
        .orElseGet(() -> categories(edit.applyCategories()));
    final String filename = saved.map(MemoryDbo::memoryId).orElse(proposal.filename());
    final UUID id = saved.map(MemoryDbo::entryId).orElse(suggestion.entryId());
    return MemoryDbo.draft(filename, categories, resultSummary().orElse(""), body)
        .toBuilder().entryId(id).forceFact(saved.map(MemoryDbo::forceFact).orElse(false)).build();
  }

  public Optional<String> resultSummary() {
    return suggestion.summary().or(() -> saved
        .filter(item -> !item.memorySummary().equals(MemoryFile.summary(item.memory())))
        .map(MemoryDbo::memorySummary));
  }

  public List<String> categories(boolean applyChanges) {
    if (suggestion.proposal() instanceof EntryProposal entry) {
      return List.of(entry.category());
    }
    if (saved.isEmpty()) {
      return suggestion.proposal() instanceof MemoryProposal.Create create
          ? create.categories().stream().map(aliases::canonical).toList() : List.of();
    }
    final List<String> current = saved.orElseThrow().category();
    if (applyChanges && suggestion.proposal() instanceof MemoryProposal.Update update) {
      final List<String> add = aliases.selection(update.addCategories());
      final List<String> remove = aliases.selection(update.removeCategories()).stream()
          .filter(name -> !add.contains(name)).toList();
      return MemoryCategoryName.apply(current, add, remove);
    }
    return current;
  }

  private static Set<String> keys(List<String> categories) {
    return categories.stream().map(MemoryCategoryName::key).collect(Collectors.toUnmodifiableSet());
  }

  public record Edit(Mode mode, String body, boolean applyCategories, Optional<String> category) {
    public Edit(Mode mode, String body, boolean applyCategories) {
      this(mode, body, applyCategories, Optional.empty());
    }
  }

  public enum Mode {
    NEW, APPEND, REPLACE, MERGE
  }
}
