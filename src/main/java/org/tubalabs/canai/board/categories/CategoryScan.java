package org.tubalabs.canai.board.categories;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/** Pinned input for one read-only discovery run. */
public record CategoryScan(List<CategoryEvidence> categories) {
  public CategoryScan {
    categories = List.copyOf(categories);
  }

  public String promptEvidence() throws IOException {
    final int limit = Math.clamp(180 / Math.max(1, categories.size()), 1, 10);
    return new ObjectMapper().writeValueAsString(categories.stream()
        .map(category -> category.sample(limit)).toList());
  }

  public CategoryReview propose(String recommended, String other, String reason)
      throws IOException {
    if (recommended.equals(other) || reason.isBlank()) {
      throw new IllegalArgumentException("Expected different categories and an explanation.");
    }
    return CategoryReview.propose(require(recommended), require(other), reason);
  }

  private CategoryEvidence require(String name) {
    return categories.stream().filter(item -> item.name().equals(name)).findFirst()
        .orElseThrow(() -> new IllegalArgumentException("Unknown category in discovery reply."));
  }

  public List<CategoryReview> pending(List<CategoryProposalDbo> proposals) throws IOException {
    final Map<String, CategoryEvidence> index = categories.stream()
        .collect(Collectors.toMap(CategoryEvidence::name, Function.identity()));
    final List<CategoryReview> result = new ArrayList<>();
    for (final CategoryProposalDbo item : proposals) {
      final CategoryEvidence first = index.get(item.recommended());
      final CategoryEvidence second = index.get(item.other());
      if (!item.rejected() && first != null && second != null && !first.equals(second)
          && CategoryReview.current(item, first, second)) {
        result.add(new CategoryReview(item, first, second));
      }
    }
    return List.copyOf(result);
  }
}
